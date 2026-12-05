package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.util.MimeTypes;
import com.google.android.exoplayer2.trackselection.TrackSelection;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.trackselection.AdaptiveTrackSelection;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.ui.PlayerView;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.PlaybackStreams;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.ErrorFixerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlaybackRecoveryState;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.ExoPlayerInitializer;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer.CustomOverridesRenderersFactory;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.selector.RestoreTrackSelector;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.List;
import java.util.concurrent.TimeUnit;

import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.Disposable;

import static com.liskovsoft.smartyoutubetv2.tv.ui.ondemand.DemandStyle.*;

final class DemandPlayer extends FrameLayout {
    private static final String TAG = "DemandPlayer";
    private static final int MAX_RECOVERY_ATTEMPTS = 4;
    interface NextPage {
        boolean request(List<Video> queue);
    }

    private final NextPage nextPage;
    private final TextView autoplayButton;
    private boolean autoplay = true;
    private boolean endless;
    private boolean ambient;
    private boolean discoveryPlayed;
    private boolean verifiedAudio;
    private long audioCheckStarted;
    private int unavailableDiscoveryClips;
    private boolean allowUntaggedAudio;
    private boolean manualAdvance;
    private boolean awaitingNext;
    private final Activity activity;
    private final PlayerView picture;
    private final View audioCheckCover;
    private final LinearLayout controls;
    private final TextView title;
    private final TextView status;
    private final TextView elapsedTime;
    private final TextView durationTime;
    private final TextView play;
    private final TextView previous;
    private final TextView next;
    private final TextView retry;
    private final SeekBar timeline;
    private ExoPlayerInitializer initializer;
    private ExoPlayerController engine;
    private DefaultTrackSelector selector;
    private SimpleExoPlayer player;
    private List<Video> queue;
    private int index;
    private Video video;
    private Disposable request;
    private Dialog menu;
    private boolean fullscreen;
    private boolean loading;
    private boolean failed;
    private boolean released;
    private boolean resumePlaying;
    private boolean suspended;
    private final ErrorFixerController recovery;
    private boolean rebuildOnRecovery;
    private boolean playbackEnded;
    private FormatItem qualityOverride;
    private FormatItem recoveryVideoFormat;
    private String playbackError;
    private int recoveryAttempts;
    private long retryAfter;
    private long readySince;
    private long readyPosition;
    private long lastPosition;
    private int loadGeneration;
    private final TextView previewStatus;
    private boolean overlaySuppressed;
    private long retryAt;
    private long interactionAt;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!released) {
                checkPlayback();
                refresh();
                postDelayed(this, 500);
            }
        }
    };

    DemandPlayer(Activity activity, NextPage nextPage) {
        super(activity);
        this.activity = activity;
        this.nextPage = nextPage;
        setBackgroundColor(Color.BLACK);
        setFocusable(true);
        picture = new PlayerView(activity);
        picture.setUseController(false);
        picture.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER);
        picture.setFocusable(false);
        picture.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        addView(picture, new LayoutParams(-1, -1));
        audioCheckCover = new View(activity);
        audioCheckCover.setBackgroundColor(Color.BLACK);
        audioCheckCover.setVisibility(GONE);
        addView(audioCheckCover, new LayoutParams(-1, -1));
        previewStatus = text(activity, "", 14, WHITE);
        previewStatus.setBackgroundColor(PANEL);
        previewStatus.setGravity(Gravity.CENTER);
        previewStatus.setPadding(dp(activity, 8), dp(activity, 5), dp(activity, 8), dp(activity, 5));
        previewStatus.setVisibility(GONE);
        addView(previewStatus, new LayoutParams(-1, -2, Gravity.BOTTOM));

        controls = column(activity);
        controls.setBackground(surface(activity, 0xfa102951, BORDER));
        int pad = dp(activity, 16);
        controls.setPadding(pad, dp(activity, 12), pad, dp(activity, 12));
        LayoutParams overlay = new LayoutParams(-1, -2, Gravity.BOTTOM);
        overlay.setMargins(dp(activity, 36), 0, dp(activity, 36), dp(activity, 24));
        addView(controls, overlay);

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        controls.addView(header, new LinearLayout.LayoutParams(-1, -2));
        title = text(activity, "", 23, WHITE);
        title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        status = text(activity, "", 15, YELLOW);
        status.setMaxLines(2);
        status.setMaxWidth(dp(activity, 240));
        status.setPadding(dp(activity, 12), 0, 0, 0);
        header.addView(status);

        LinearLayout progress = new LinearLayout(activity);
        progress.setGravity(Gravity.CENTER_VERTICAL);
        progress.setPadding(0, dp(activity, 2), 0, dp(activity, 5));
        controls.addView(progress, new LinearLayout.LayoutParams(-1, -2));
        elapsedTime = text(activity, "", 15, WHITE);
        elapsedTime.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        progress.addView(elapsedTime, new LinearLayout.LayoutParams(dp(activity, 64), -2));
        timeline = new SeekBar(activity);
        timeline.setMax(1000);
        timeline.setFocusable(true);
        timeline.setId(View.generateViewId());
        timeline.setContentDescription("Timeline, use left and right to seek");
        timeline.setProgressTintList(ColorStateList.valueOf(YELLOW));
        timeline.setThumbTintList(ColorStateList.valueOf(YELLOW));
        timeline.setOnFocusChangeListener((view, focused) ->
                view.setBackground(surface(activity, PANEL, focused ? YELLOW : Color.TRANSPARENT)));
        timeline.setOnKeyListener((view, key, event) -> {
            if (key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) seek(key == KeyEvent.KEYCODE_DPAD_LEFT ? -10_000 : 10_000);
            return true;
        });
        timeline.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { showControls(); }
            @Override public void onStopTrackingTouch(SeekBar bar) {}
            @Override public void onProgressChanged(SeekBar bar, int position, boolean user) {
                if (user) scrub(position);
            }
        });
        progress.addView(timeline, new LinearLayout.LayoutParams(0, dp(activity, 38), 1));
        durationTime = text(activity, "", 15, MUTED);
        durationTime.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        progress.addView(durationTime, new LinearLayout.LayoutParams(dp(activity, 64), -2));

        LinearLayout transport = new LinearLayout(activity);
        controls.addView(transport);
        previous = button(transport, "Previous", () -> step(-1));
        button(transport, "Rewind 10s", () -> seek(-10_000));
        play = button(transport, "Pause", this::toggle);
        play.setId(View.generateViewId());
        timeline.setNextFocusDownId(play.getId());
        play.setNextFocusUpId(timeline.getId());
        button(transport, "Forward 10s", () -> seek(10_000));
        next = button(transport, "Next", () -> step(1));

        View separator = new View(activity);
        separator.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams divider = new LinearLayout.LayoutParams(-1, dp(activity, 1));
        divider.topMargin = dp(activity, 9);
        divider.bottomMargin = dp(activity, 8);
        controls.addView(separator, divider);
        LinearLayout settings = new LinearLayout(activity);
        controls.addView(settings);
        button(settings, "Captions", () -> tracks(true));
        button(settings, "Speed", this::speed);
        button(settings, "Quality", () -> tracks(false));
        autoplayButton = button(settings, autoplay ? "Autoplay On" : "Autoplay Off", this::toggleAutoplay);
        retry = button(settings, "Retry", this::retryManually);
        retry.setVisibility(GONE);

        recovery = new ErrorFixerController() {
            @Override public Activity getContext() { return activity; }
            @Override public Video getVideo() { return video; }
            @Override protected PlaybackRecoveryState getRecoveryState() { return engine; }
            @Override protected void reloadVideo() { scheduleRecovery(false, 1000); }
            @Override protected void restartEngine() { scheduleRecovery(true, 1000); }
            @Override protected void reportError(String message, String errorTitle) {
                playbackError = errorTitle;
                Log.w(TAG, message);
            }
            @Override protected void onPlaybackEnded() { finishVideo(); }
        };
        createEngine();
    }

    private void createEngine() {
        selector = new RestoreTrackSelector(new AdaptiveTrackSelection.Factory());
        initializer = new ExoPlayerInitializer(activity);
        engine = new ExoPlayerController(activity, new BasePlayerController() {
            @Override public void onEngineError(int type, int rendererIndex, Throwable error) {
                int generation = loadGeneration;
                post(() -> {
                    if (!released && generation == loadGeneration && retryAfter == 0
                            && player.getPlaybackError() != null) {
                        playbackError = error.getClass().getSimpleName();
                        recovery.onEngineError(type, rendererIndex, error);
                    }
                });
            }

            @Override public void onPlay() { recovery.onPlay(); }
            @Override public void onPause() { recovery.onPause(); }
            @Override public void onBuffering() { recovery.onBuffering(); }
            @Override public void onSeekEnd() { recovery.onSeekEnd(); }
            @Override public void onPlayEnd() { finishVideo(); }
            @Override public void onTrackChanged(FormatItem track) {
                if (endless && track.getType() == FormatItem.TYPE_AUDIO) checkSelectedAudio();
            }
        });
        engine.setTrackSelector(selector);
        player = initializer.createPlayer(activity, new CustomOverridesRenderersFactory(activity), selector);
        engine.setPlayer(player);
        picture.setPlayer(player);
    }

    private void finishVideo() {
        if (playbackEnded || released) return;
        playbackEnded = true;
        player.setPlayWhenReady(false);
        recovery.onFinish();
        if (autoplay) {
            overlaySuppressed = true;
            hideControls();
            int generation = loadGeneration;
            post(() -> {
                if (!released && playbackEnded && loadGeneration == generation && autoplay) playNextAutomatically();
            });
        } else if (fullscreen) {
            showControls();
        }
    }

    private void toggleAutoplay() {
        autoplay = !autoplay;
        autoplayButton.setText(autoplay ? "Autoplay On" : "Autoplay Off");
        if (!autoplay) {
            if (!manualAdvance) awaitingNext = false;
            if (playbackEnded) showControls();
        } else if (playbackEnded) {
            playNextAutomatically();
        }
    }

    private void playNextAutomatically() {
        if (queue == null || suspended || awaitingNext) return;
        if (index + 1 < queue.size()) {
            startVideo(index + 1, 0, false);
        } else {
            awaitingNext = nextPage.request(queue);
            if (!awaitingNext) showControls();
            refresh();
        }
    }

    boolean isWaitingForNext(List<Video> list) {
        return queue == list && awaitingNext && index + 1 >= queue.size();
    }

    void onQueueUpdated(List<Video> list, boolean exhausted) {
        if (list != queue || !awaitingNext) return;
        if ((autoplay || manualAdvance) && index + 1 < queue.size()) {
            if (!suspended) startVideo(index + 1, 0, manualAdvance);
        } else if (exhausted) {
            awaitingNext = false;
            manualAdvance = false;
            if (endless && !ambient && !verifiedAudio && playbackEnded) {
                fail("No more videos with English audio were found.");
            } else {
                showControls();
                refresh();
            }
        }
    }

    boolean hasQueueItem(List<Video> list, int position) {
        return queue == list && index == position;
    }

    private TextView button(LinearLayout row, String label, Runnable action) {
        TextView button = action(activity, label, action);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(dp(activity, 2), 0, dp(activity, 2), 0);
        row.addView(button, params);
        return button;
    }

    void open(List<Video> videos, int start, boolean continuous) {
        queue = videos;
        endless = continuous;
        discoveryPlayed = false;
        unavailableDiscoveryClips = 0;
        autoplay = true;
        autoplayButton.setText("Autoplay On");
        load(start, 0);
    }

    void openAmbient(List<Video> videos) {
        ambient = true;
        setFullscreen(false);
        open(videos, 0, true);
    }

    boolean consumeDiscoveryPlayback() {
        boolean played = discoveryPlayed;
        discoveryPlayed = false;
        return played;
    }

    void trimHistory(List<Video> list) {
        if (list != queue || index <= 64) return;
        int removeCount = index - 32;
        queue.subList(0, removeCount).clear();
        index -= removeCount;
    }

    void setFullscreen(boolean expanded) {
        fullscreen = expanded;
        setFocusable(expanded);
        setDescendantFocusability(expanded ? FOCUS_AFTER_DESCENDANTS : FOCUS_BLOCK_DESCENDANTS);
        if (expanded) {
            overlaySuppressed = false;
            showControls();
        } else {
            hideControls();
        }
        updateCaptionPosition();
        refresh();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(ticker);
        post(ticker);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(ticker);
        super.onDetachedFromWindow();
    }

    private void autoQuality() {
        engine.selectFormat(FormatItem.VIDEO_FHD_AVC_60);
        selector.setParameters(selector.buildUponParameters()
                .setMaxVideoSize(1920, 1080)
                .setMaxVideoFrameRate(60)
                .setExceedVideoConstraintsIfNecessary(false));
    }

    private void load(int position, long start) {
        startVideo(position, start, true);
    }

    private void startVideo(int position, long start, boolean revealControls) {
        recoveryAttempts = 0;
        recoveryVideoFormat = null;
        qualityOverride = null;
        if (!revealControls) {
            overlaySuppressed = true;
            hideControls();
        }
        load(position, start, false);
        if (revealControls && !failed) showControls();
    }

    private void retryManually() {
        unavailableDiscoveryClips = 0;
        YouTubeServiceManager.instance().invalidateFormatCache();
        load(index, retryAt);
    }

    private void load(int position, long start, boolean recovering) {
        if (request != null) request.dispose();
        loadGeneration++;
        index = position;
        video = queue.get(index).copy();
        retryAt = start;
        lastPosition = start;
        retryAfter = 0;
        readySince = 0;
        loading = true;
        failed = false;
        boolean shouldPlay = !suspended && (!recovering || player.getPlayWhenReady());
        playbackEnded = false;
        awaitingNext = false;
        manualAdvance = false;
        verifiedAudio = false;
        audioCheckStarted = 0;
        allowUntaggedAudio = false;
        playbackError = null;
        recovery.onEngineReleased();
        if (!recovering) recovery.onNewVideo(video);
        if (recovering && rebuildOnRecovery) {
            float speed = engine.getSpeed();
            releaseEngine();
            createEngine();
            engine.setSpeed(speed);
        } else {
            player.stop(true);
        }
        rebuildOnRecovery = false;
        autoQuality();
        engine.selectFormat(recoveryVideoFormat != null ? recoveryVideoFormat : qualityOverride);
        PlayerData data = PlayerData.instance(activity);
        engine.selectFormat(data.getFormat(FormatItem.TYPE_AUDIO));
        engine.selectFormat(data.getFormat(FormatItem.TYPE_SUBTITLE));
        engine.setVideo(video);
        player.setVolume(endless ? 0f : 1f);
        audioCheckCover.setVisibility(endless ? VISIBLE : GONE);
        player.setPlayWhenReady(shouldPlay);
        if (!recovering) title.setText(video.getTitle());
        refresh();

        try {
            ServiceManager service = YouTubeServiceManager.instance();
            service.allowRestrictedVideos(!GeneralData.instance(activity).isChildModeEnabled());
            request = service.getMediaItemService().getFormatInfoObserve(video.videoId)
                    .timeout(25, TimeUnit.SECONDS)
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe(format -> {
                        try {
                            if (ambient) {
                                long measured = format.getMediaDurationMs();
                                long duration = measured > 0 ? measured : SearchFilters.durationOf(video);
                                if (duration <= 0 && DiscoveryAudio.isFallback(video.videoId)) duration = 30_000;
                                if (format.isLive() || duration <= 0 || duration >= 60_000) {
                                    loading = false;
                                    finishVideo();
                                    return;
                                }
                            }
                            if (endless) {
                                MediaFormat english = DiscoveryAudio.englishTrack(format.getAdaptiveFormats());
                                allowUntaggedAudio = DiscoveryAudio.isFallback(video.videoId)
                                        || DiscoveryAudio.hasOnlyEnglishAudio(format.getAdaptiveFormats())
                                        || DiscoveryAudio.hasEnglishSpeechCaptions(format);
                                if (english != null) {
                                    String codec = english.getMimeType().startsWith("audio/webm") ? "opus" : "mp4a";
                                    String language = english.getLanguage();
                                    if (DiscoveryAudio.isUntagged(language)) {
                                        language = english.getAudioTrackId().split("\\.", 2)[0];
                                    }
                                    engine.selectFormat(ExoFormatItem.fromAudioSpecs(codec + "," + language));
                                }
                            }
                            video.sync(format);
                            if (!PlaybackStreams.open(activity, engine, format)) {
                                String reason = format.getPlayabilityReason();
                                fail(TextUtils.isEmpty(reason) ? "This video is unavailable." : reason);
                                return;
                            }
                            if (start > 0 && !format.isLive()) player.seekTo(start);
                            loading = false;
                            refresh();
                        } catch (RuntimeException | LinkageError error) {
                            loadFailed(error);
                        }
                    }, this::loadFailed);
        } catch (RuntimeException | LinkageError error) {
            loadFailed(error);
        }
    }

    private void checkSelectedAudio() {
        if (player == null) return;
        for (TrackSelection selection : player.getCurrentTrackSelections().getAll()) {
            if (selection == null) continue;
            Format format = selection.getSelectedFormat();
            if (format == null || !MimeTypes.isAudio(format.sampleMimeType)) continue;
            boolean english = DiscoveryAudio.isEnglish(format.language)
                    || (allowUntaggedAudio && DiscoveryAudio.isUntagged(format.language));
            if (english != verifiedAudio) {
                verifiedAudio = english;
                player.setVolume(english ? 1f : 0f);
                audioCheckCover.setVisibility(english ? GONE : VISIBLE);
            }
            if (english) {
                unavailableDiscoveryClips = 0;
                discoveryPlayed = true;
            }
            return;
        }
    }

    private void skipUnverifiedVideo() {
        loading = false;
        if (autoplay && (ambient || ++unavailableDiscoveryClips < 10)) {
            finishVideo();
        } else {
            fail("No video with verifiable English audio played. Try another Random source.");
        }
    }

    private void loadFailed(Throwable error) {
        playbackError = error.getClass().getSimpleName();
        recovery.runFormatErrorAction(error);
    }

    private void scheduleRecovery(boolean rebuild, long delayMs) {
        if (retryAfter != 0 || failed || released || playbackEnded) return;
        if (recoveryAttempts >= MAX_RECOVERY_ATTEMPTS) {
            fail(TextUtils.isEmpty(playbackError) ? "The video stream stopped responding."
                    : "Couldn’t continue playing this video. " + playbackError);
            return;
        }
        PlayerData data = PlayerData.instance(activity);
        FormatItem fallback = data.getTempVideoFormat();
        if (fallback != null) {
            recoveryVideoFormat = fallback;
            data.setTempVideoFormat(null);
        }
        rebuildOnRecovery = rebuild;
        loading = false;
        retryAt = player.getCurrentTimeline().isEmpty() ? lastPosition : Math.max(0, engine.getPositionMs());
        retryAfter = SystemClock.uptimeMillis() + delayMs;
        refresh();
    }

    private void checkPlayback() {
        if (video == null || loading || failed || suspended || playbackEnded || !player.getPlayWhenReady()) {
            readySince = 0;
            return;
        }
        if (ambient && (engine.getDurationMs() >= 60_000 || engine.getPositionMs() >= 59_500)) {
            finishVideo();
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (retryAfter != 0) {
            if (now >= retryAfter) {
                recoveryAttempts++;
                load(index, retryAt, true);
            }
            return;
        }
        if (player.getPlaybackState() == Player.STATE_READY) {
            if (endless) {
                checkSelectedAudio();
                if (verifiedAudio) {
                    audioCheckStarted = 0;
                } else if (audioCheckStarted == 0) {
                    audioCheckStarted = now;
                } else if (now - audioCheckStarted >= 3_000) {
                    skipUnverifiedVideo();
                    return;
                }
            }
            lastPosition = Math.max(0, engine.getPositionMs());
            if (readySince == 0) {
                readySince = now;
                readyPosition = lastPosition;
            } else if (now - readySince >= 30_000 && lastPosition - readyPosition >= 5_000) {
                recoveryAttempts = 0;
            }
        } else {
            readySince = 0;
            recovery.onTickle();
        }
    }

    private void fail(String message) {
        if (ambient) {
            loading = false;
            retryAfter = 0;
            finishVideo();
            return;
        }
        retryAt = Math.max(lastPosition, engine.getPositionMs());
        retryAfter = 0;
        loading = false;
        failed = true;
        if (menu != null) menu.dismiss();
        player.setPlayWhenReady(false);
        recovery.onFinish();
        status.setText(message);
        if (fullscreen) showControls();
        refresh();
        if (fullscreen) retry.requestFocus();
    }

    private void step(int offset) {
        int target = index + offset;
        if (queue == null) return;
        if (target >= 0 && target < queue.size()) {
            load(target, 0);
        } else if (endless && offset > 0 && !awaitingNext) {
            awaitingNext = nextPage.request(queue);
            manualAdvance = awaitingNext;
            refresh();
        } else if (endless && offset < 0 && canSeek()) {
            engine.setPositionMs(0);
        }
    }

    private boolean canSeek() {
        return !loading && !failed && player.isCurrentWindowSeekable() && !engine.isSeekBlocked()
                && engine.getDurationMs() > 0;
    }

    private void scrub(int progress) {
        if (canSeek()) engine.setPositionMs(engine.getDurationMs() * progress / 1000);
    }

    private void seek(long delta) {
        if (canSeek()) {
            long position = Math.max(0, Math.min(engine.getDurationMs(), engine.getPositionMs() + delta));
            engine.setPositionMs(position);
            refresh();
        }
    }

    private void toggle() {
        if (failed) return;
        if (playbackEnded || player.getPlaybackState() == Player.STATE_ENDED) {
            playbackEnded = false;
            awaitingNext = false;
            manualAdvance = false;
            player.seekTo(0);
            player.setPlayWhenReady(true);
        } else {
            player.setPlayWhenReady(!player.getPlayWhenReady());
        }
        refresh();
    }

    private void refresh() {
        if (released || queue == null) return;
        int state = player.getPlaybackState();
        boolean reconnecting = retryAfter != 0 || (loading && recoveryAttempts > 0);
        if (!fullscreen) {
            if (ambient) return;
            previewStatus.setVisibility(failed || reconnecting || awaitingNext ? VISIBLE : GONE);
            if (failed || reconnecting || awaitingNext) previewStatus.setText(
                    failed ? status.getText() : awaitingNext ? "Loading next video…" : "Reconnecting…");
            return;
        }
        previewStatus.setVisibility(GONE);
        boolean playing = player.getPlayWhenReady() && state != Player.STATE_ENDED;
        long duration = engine.getDurationMs();
        long elapsed = engine.getPositionMs();
        elapsedTime.setText(time(elapsed));
        durationTime.setText(duration > 0 ? time(duration) : "—");
        timeline.setProgress(duration > 0 ? (int) Math.max(0, Math.min(1000, (double) elapsed * 1000 / duration)) : 0);
        play.setText(playing ? "Pause" : "Play");
        previous.setVisibility(endless || index > 0 ? VISIBLE : INVISIBLE);
        next.setVisibility(endless || index + 1 < queue.size() ? VISIBLE : INVISIBLE);
        retry.setVisibility(failed ? VISIBLE : GONE);
        status.setVisibility(failed || loading || reconnecting || awaitingNext || state == Player.STATE_BUFFERING ? VISIBLE : GONE);
        if (!failed) status.setText(awaitingNext ? "Loading next video…" : reconnecting ? "Reconnecting…"
                : loading ? "Loading video…" : "Buffering…");
        if (!playing && !overlaySuppressed && controls.getVisibility() != VISIBLE) showControls();
        if (playing && state == Player.STATE_READY && menu == null
                && SystemClock.uptimeMillis() - interactionAt >= 4500) hideControls();
    }

    private void showControls() {
        if (!fullscreen) return;
        interactionAt = SystemClock.uptimeMillis();
        overlaySuppressed = false;
        if (controls.getVisibility() != VISIBLE || !controls.hasFocus()) {
            controls.setVisibility(VISIBLE);
            timeline.requestFocus();
        }
        updateCaptionPosition();
    }

    private void hideControls() {
        if (fullscreen && controls.hasFocus()) {
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            requestFocus();
            setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        }
        controls.setVisibility(GONE);
        updateCaptionPosition();
    }

    private void updateCaptionPosition() {
        if (picture.getSubtitleView() != null) {
            picture.getSubtitleView().setBottomPaddingFraction(
                    fullscreen && controls.getVisibility() == VISIBLE ? 0.31f : 0.08f);
        }
    }

    boolean dismissOverlay() {
        if (menu != null) {
            menu.dismiss();
            return true;
        }
        if (controls.getVisibility() != VISIBLE) return false;
        overlaySuppressed = true;
        hideControls();
        return true;
    }

    boolean handleKey(KeyEvent event) {
        int key = event.getKeyCode();
        boolean wake = fullscreen && (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT
                || key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN);
        if (wake && event.getAction() == KeyEvent.ACTION_DOWN) {
            boolean hidden = controls.getVisibility() != VISIBLE;
            showControls();
            return hidden;
        }
        switch (key) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (fullscreen) showControls();
                    if (key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) toggle();
                    else if (key == KeyEvent.KEYCODE_MEDIA_PLAY && !loading && !failed) {
                        if (playbackEnded || player.getPlaybackState() == Player.STATE_ENDED) toggle();
                        else player.setPlayWhenReady(true);
                    } else if (key == KeyEvent.KEYCODE_MEDIA_PAUSE) player.setPlayWhenReady(false);
                    else if (key == KeyEvent.KEYCODE_MEDIA_REWIND) seek(-10_000);
                    else if (key == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) seek(10_000);
                    else if (key == KeyEvent.KEYCODE_MEDIA_NEXT) step(1);
                    else if (key == KeyEvent.KEYCODE_MEDIA_PREVIOUS) step(-1);
                }
                return true;
            default:
                return false;
        }
    }

    private void speed() {
        float[] speeds = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
        CharSequence[] names = new CharSequence[speeds.length];
        int selected = -1;
        for (int i = 0; i < speeds.length; i++) {
            names[i] = speeds[i] + "×";
            if (engine.getSpeed() == speeds[i]) selected = i;
        }
        openMenu("Playback Speed", names, selected, index -> engine.setSpeed(speeds[index]));
    }

    private void tracks(boolean captions) {
        List<FormatItem> formats = captions ? engine.getSubtitleFormats() : engine.getVideoFormats();
        String heading = captions ? "Captions" : "Video Quality";
        if (formats == null || formats.isEmpty()) {
            openMenu(heading, new CharSequence[]{captions ? "No captions available" : "Quality unavailable"},
                    -1, index -> {});
            return;
        }
        CharSequence[] names = new CharSequence[formats.size()];
        int selected = -1;
        boolean auto = !captions && qualityOverride == null && recoveryVideoFormat == null;
        for (int i = 0; i < formats.size(); i++) {
            FormatItem format = formats.get(i);
            names[i] = !captions && format.isDefault() ? "Auto · up to 1080p60" : format.getTitle();
            if (auto ? format.isDefault() : format.isSelected()) selected = i;
        }
        openMenu(heading, names, selected, index -> {
            FormatItem format = formats.get(index);
            if (captions) {
                PlayerData.instance(activity).setFormat(format);
                engine.selectFormat(format);
            } else {
                recoveryVideoFormat = null;
                qualityOverride = format.isDefault() ? null : format;
                if (qualityOverride == null) autoQuality();
                else engine.selectFormat(qualityOverride);
            }
        });
    }

    private void openMenu(String heading, CharSequence[] labels, int selected, Choice change) {
        View focus = findFocus();
        menu = choices(activity, heading, labels, selected, change, () -> {
            menu = null;
            showControls();
            if (focus != null) focus.requestFocus();
        });
    }

    void suspend() {
        suspended = true;
        resumePlaying = player.getPlayWhenReady();
        player.setPlayWhenReady(false);
    }

    void resume() {
        suspended = false;
        if (resumePlaying && !failed) player.setPlayWhenReady(true);
        if (awaitingNext && queue != null) onQueueUpdated(queue, false);
        else if (autoplay && playbackEnded && overlaySuppressed) playNextAutomatically();
    }

    void release() {
        released = true;
        removeCallbacks(ticker);
        if (request != null) request.dispose();
        if (menu != null) {
            menu.setOnDismissListener(null);
            menu.dismiss();
        }
        recovery.onFinish();
        releaseEngine();
    }

    private void releaseEngine() {
        picture.setPlayer(null);
        initializer.release();
        engine.release();
    }
}
