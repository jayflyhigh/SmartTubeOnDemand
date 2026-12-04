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

import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrBackoffError;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrReloadPlayerError;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrPoTokenError;
import com.google.android.exoplayer2.upstream.HttpDataSource.InvalidResponseCodeException;
import com.google.android.exoplayer2.trackselection.AdaptiveTrackSelection;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.ui.PlayerView;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.PlaybackStreams;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.ExoPlayerInitializer;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorManager;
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
    private static final int MAX_RECOVERY_ATTEMPTS = 2;
    private static final long BUFFERING_TIMEOUT_MS = 20_000;
    private final Activity activity;
    private final PlayerView picture;
    private final LinearLayout controls;
    private final TextView title;
    private final TextView status;
    private final TextView times;
    private final TextView play;
    private final TextView previous;
    private final TextView next;
    private final TextView retry;
    private final SeekBar timeline;
    private final ExoPlayerInitializer initializer;
    private final ExoPlayerController engine;
    private final DefaultTrackSelector selector;
    private final SimpleExoPlayer player;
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
    private boolean lowerQualityOnRecovery;
    private boolean retryForStall;
    private boolean switchStreamClient;
    private boolean decoderFallbackUsed;
    private int recoveryAttempts;
    private long retryAfter;
    private long bufferingSince;
    private long readySince;
    private long readyPosition;
    private long lastPosition;
    private int loadGeneration;
    private String reloadToken;
    private final TextView previewStatus;
    private boolean hiddenByBack;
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

    DemandPlayer(Activity activity) {
        super(activity);
        this.activity = activity;
        setBackgroundColor(Color.BLACK);
        setFocusable(true);
        picture = new PlayerView(activity);
        picture.setUseController(false);
        picture.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER);
        picture.setFocusable(false);
        picture.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        addView(picture, new LayoutParams(-1, -1));
        previewStatus = text(activity, "", 14, WHITE);
        previewStatus.setBackgroundColor(PANEL);
        previewStatus.setGravity(Gravity.CENTER);
        previewStatus.setPadding(dp(activity, 8), dp(activity, 5), dp(activity, 8), dp(activity, 5));
        previewStatus.setVisibility(GONE);
        addView(previewStatus, new LayoutParams(-1, -2, Gravity.BOTTOM));

        controls = column(activity);
        controls.setBackground(surface(activity, 0xf0102951, BORDER));
        int pad = dp(activity, 12);
        controls.setPadding(pad, pad, pad, pad);
        LayoutParams overlay = new LayoutParams(-1, -2, Gravity.BOTTOM);
        overlay.setMargins(dp(activity, 32), 0, dp(activity, 32), dp(activity, 22));
        addView(controls, overlay);

        title = text(activity, "", 23, WHITE);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        controls.addView(title);
        status = text(activity, "", 16, MUTED);
        controls.addView(status);

        LinearLayout progress = new LinearLayout(activity);
        progress.setGravity(Gravity.CENTER_VERTICAL);
        controls.addView(progress);
        times = text(activity, "", 16, WHITE);
        times.setMinWidth(dp(activity, 120));
        progress.addView(times);
        timeline = new SeekBar(activity);
        timeline.setMax(1000);
        timeline.setFocusable(true);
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
        progress.addView(timeline, new LinearLayout.LayoutParams(0, dp(activity, 36), 1));

        LinearLayout transport = new LinearLayout(activity);
        controls.addView(transport);
        previous = button(transport, "Previous", () -> step(-1));
        button(transport, "−10 sec", () -> seek(-10_000));
        play = button(transport, "Pause", this::toggle);
        button(transport, "+10 sec", () -> seek(10_000));
        next = button(transport, "Next", () -> step(1));

        LinearLayout settings = new LinearLayout(activity);
        settings.setPadding(0, dp(activity, 4), 0, 0);
        controls.addView(settings);
        button(settings, "Captions", () -> tracks(true));
        button(settings, "Speed", this::speed);
        button(settings, "Quality", () -> tracks(false));
        retry = button(settings, "Retry", this::retryManually);
        retry.setVisibility(GONE);

        selector = new RestoreTrackSelector(new AdaptiveTrackSelection.Factory());
        initializer = new ExoPlayerInitializer(activity);
        engine = new ExoPlayerController(activity, new BasePlayerController() {
            @Override public void onEngineError(int type, int rendererIndex, Throwable error) {
                // Defer until ExoPlayer finishes dispatching the state change.
                int generation = loadGeneration;
                activity.getWindow().getDecorView().post(() -> {
                    if (!released && generation == loadGeneration && engineErrorIsCurrent()) {
                        boolean decoderError = type == ExoPlaybackException.TYPE_RENDERER
                                && rendererIndex == TrackSelectorManager.RENDERER_INDEX_VIDEO;
                        if (type == ExoPlaybackException.TYPE_SOURCE || decoderError) {
                            recover(error, decoderError);
                        } else {
                            Log.w(TAG, "Playback engine failed", error);
                            fail("This video stopped playing.");
                        }
                    }
                });
            }

            @Override public void onPlayEnd() {
                if (fullscreen) showControls();
            }
        });
        engine.setTrackSelector(selector);
        player = initializer.createPlayer(activity, new CustomOverridesRenderersFactory(activity), selector);
        engine.setPlayer(player);
        picture.setPlayer(player);
    }

    private boolean engineErrorIsCurrent() {
        return player.getPlaybackError() != null;
    }

    private TextView button(LinearLayout row, String label, Runnable action) {
        TextView button = action(activity, label, action);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(dp(activity, 2), 0, dp(activity, 2), 0);
        row.addView(button, params);
        return button;
    }

    String videoId() {
        return video == null ? null : video.videoId;
    }

    void open(List<Video> videos, int start) {
        queue = videos;
        load(start, 0);
    }

    void setFullscreen(boolean expanded) {
        fullscreen = expanded;
        setFocusable(expanded);
        setDescendantFocusability(expanded ? FOCUS_AFTER_DESCENDANTS : FOCUS_BLOCK_DESCENDANTS);
        if (expanded) {
            hiddenByBack = false;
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
        engine.selectFormat(FormatItem.VIDEO_AUTO);
        selector.setParameters(selector.buildUponParameters()
                .setMaxVideoSize(1920, 1080)
                .setMaxVideoFrameRate(60)
                .setExceedVideoConstraintsIfNecessary(false));
    }

    private void load(int position, long start) {
        recoveryAttempts = 0;
        decoderFallbackUsed = false;
        reloadToken = null;
        lowerQualityOnRecovery = false;
        load(position, start, false);
    }

    private void retryManually() {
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
        bufferingSince = 0;
        readySince = 0;
        loading = true;
        failed = false;
        boolean shouldPlay = !suspended && (!recovering || player.getPlayWhenReady());
        player.stop(true);
        if (!recovering) autoQuality();
        if (recovering && lowerQualityOnRecovery) {
            engine.selectFormat(FormatItem.VIDEO_AUTO);
            selector.setParameters(selector.buildUponParameters()
                    .setMaxVideoSize(1280, 720)
                    .setMaxVideoFrameRate(30));
        }
        lowerQualityOnRecovery = false;
        engine.setVideo(video);
        player.setPlayWhenReady(shouldPlay);
        if (!recovering) {
            title.setText(video.getTitle());
            if (fullscreen) showControls();
        }
        refresh();

        try {
            ServiceManager service = YouTubeServiceManager.instance();
            service.allowRestrictedVideos(!GeneralData.instance(activity).isChildModeEnabled());
            request = service.getMediaItemService().getFormatInfoObserve(video.videoId)
                    .timeout(25, TimeUnit.SECONDS)
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe(format -> {
                        try {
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

    private void loadFailed(Throwable error) {
        recover(error, false);
    }

    private void recover(Throwable error, boolean decoderError) {
        if (retryAfter != 0 || failed || released) return;
        long delay = 1_000L * (recoveryAttempts + 1);
        reloadToken = null;
        switchStreamClient = false;
        int responseCode = 0;
        boolean rejectedSession = false;
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SabrReloadPlayerError) {
                reloadToken = ((SabrReloadPlayerError) cause).reloadPlaybackToken;
            } else if (cause instanceof SabrBackoffError) {
                delay = Math.max(delay, ((SabrBackoffError) cause).backoffMs);
            } else if (cause instanceof SabrPoTokenError) {
                rejectedSession = true;
            } else if (cause instanceof InvalidResponseCodeException) {
                responseCode = ((InvalidResponseCodeException) cause).responseCode;
            }
            if (cause == cause.getCause()) break;
        }
        if (recoveryAttempts >= MAX_RECOVERY_ATTEMPTS || (decoderError && decoderFallbackUsed)) {
            Log.w(TAG, "Automatic playback recovery exhausted", error);
            if (decoderError) {
                fail("The device couldn’t decode this video.");
            } else if (responseCode != 0) {
                fail("The video stream failed (HTTP " + responseCode + ").");
            } else if (rejectedSession) {
                fail("YouTube rejected the playback session.");
            } else if (error == null) {
                fail("The video stream stopped responding.");
            } else if (error instanceof java.io.IOException || error instanceof java.util.concurrent.TimeoutException) {
                fail("The video stream could not be loaded.");
            } else {
                fail("Couldn’t continue playing this video. Error: " + error.getClass().getSimpleName());
            }
            return;
        }
        // A rejected session can keep failing after a URL refresh with the same client.
        switchStreamClient = !decoderError && reloadToken == null && (rejectedSession || responseCode == 403);
        if (decoderError) decoderFallbackUsed = true;
        lowerQualityOnRecovery = decoderError;
        retryForStall = error == null;
        loading = false;
        retryAt = Math.max(lastPosition, engine.getPositionMs());
        retryAfter = SystemClock.uptimeMillis() + delay;
        Log.w(TAG, "Recovering interrupted playback at " + retryAt + " ms", error);
        refresh();
    }

    private void checkPlayback() {
        if (video == null || loading || failed || suspended || !player.getPlayWhenReady()) {
            bufferingSince = 0;
            readySince = 0;
            return;
        }
        long now = SystemClock.uptimeMillis();
        int state = player.getPlaybackState();
        if (retryAfter != 0 && retryForStall && state == Player.STATE_READY) {
            retryAfter = 0;
        }
        if (retryAfter != 0) {
            if (now < retryAfter) return;
            recoveryAttempts++;
            try {
                ServiceManager service = YouTubeServiceManager.instance();
                if (reloadToken != null) {
                    service.reloadPlayerResponse(video.videoId, reloadToken);
                } else if (switchStreamClient) {
                    service.switchNextClientNow();
                } else {
                    service.invalidateFormatCache();
                }
                load(index, retryAt, true);
            } catch (RuntimeException | LinkageError error) {
                retryAfter = 0;
                loadFailed(error);
            }
            return;
        }
        if (state == Player.STATE_READY) {
            lastPosition = Math.max(0, engine.getPositionMs());
            bufferingSince = 0;
            if (readySince == 0) {
                readySince = now;
                readyPosition = lastPosition;
            } else if (now - readySince >= 30_000 && lastPosition - readyPosition >= 5_000) {
                recoveryAttempts = 0;
            }
            return;
        }
        readySince = 0;
        if (state != Player.STATE_BUFFERING) {
            bufferingSince = 0;
            return;
        }
        if (bufferingSince == 0) bufferingSince = now;
        Throwable streamError = engine.getUnthrownError();
        if (streamError instanceof SabrReloadPlayerError || streamError instanceof SabrBackoffError
                || streamError instanceof SabrPoTokenError || now - bufferingSince >= BUFFERING_TIMEOUT_MS) {
            recover(streamError, false);
        }
    }

    private void fail(String message) {
        retryAt = Math.max(lastPosition, engine.getPositionMs());
        retryAfter = 0;
        reloadToken = null;
        loading = false;
        failed = true;
        if (menu != null) menu.dismiss();
        player.setPlayWhenReady(false);
        status.setText(message);
        if (fullscreen) showControls();
        refresh();
        if (fullscreen) retry.requestFocus();
    }

    private void step(int offset) {
        int target = index + offset;
        if (queue != null && target >= 0 && target < queue.size()) load(target, 0);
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
        if (player.getPlaybackState() == Player.STATE_ENDED) {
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
            previewStatus.setVisibility(failed || reconnecting ? VISIBLE : GONE);
            if (failed || reconnecting) previewStatus.setText(failed ? status.getText() : "Reconnecting…");
            return;
        }
        previewStatus.setVisibility(GONE);
        boolean playing = player.getPlayWhenReady() && state != Player.STATE_ENDED;
        long duration = engine.getDurationMs();
        long elapsed = engine.getPositionMs();
        times.setText(time(elapsed) + " / " + (duration > 0 ? time(duration) : "—"));
        timeline.setProgress(duration > 0 ? (int) Math.max(0, Math.min(1000, (double) elapsed * 1000 / duration)) : 0);
        play.setText(playing ? "Pause" : "Play");
        previous.setVisibility(index > 0 ? VISIBLE : GONE);
        next.setVisibility(index + 1 < queue.size() ? VISIBLE : GONE);
        retry.setVisibility(failed ? VISIBLE : GONE);
        status.setVisibility(failed || loading || reconnecting || state == Player.STATE_BUFFERING ? VISIBLE : GONE);
        if (!failed) status.setText(reconnecting ? "Reconnecting…" : loading ? "Loading video…" : "Buffering…");
        if (!playing && !hiddenByBack && controls.getVisibility() != VISIBLE) showControls();
        if (playing && state == Player.STATE_READY && menu == null
                && SystemClock.uptimeMillis() - interactionAt >= 4500) hideControls();
    }

    private void showControls() {
        if (!fullscreen) return;
        interactionAt = SystemClock.uptimeMillis();
        hiddenByBack = false;
        if (controls.getVisibility() != VISIBLE || !controls.hasFocus()) {
            controls.setVisibility(VISIBLE);
            play.requestFocus();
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
        hiddenByBack = true;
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
                        if (player.getPlaybackState() == Player.STATE_ENDED) player.seekTo(0);
                        player.setPlayWhenReady(true);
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
        for (int i = 0; i < formats.size(); i++) {
            FormatItem format = formats.get(i);
            names[i] = !captions && format.isDefault() ? "Auto · up to 1080p60" : format.getTitle();
            if (format.isSelected()) selected = i;
        }
        openMenu(heading, names, selected, index -> {
            FormatItem format = formats.get(index);
            if (!captions && format.isDefault()) autoQuality();
            else engine.selectFormat(format);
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
    }

    void release() {
        released = true;
        removeCallbacks(ticker);
        if (request != null) request.dispose();
        if (menu != null) {
            menu.setOnDismissListener(null);
            menu.dismiss();
        }
        picture.setPlayer(null);
        initializer.release();
        engine.release();
    }
}
