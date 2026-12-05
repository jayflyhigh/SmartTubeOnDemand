package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.trackselection.AdaptiveTrackSelection;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.ui.PlayerView;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.PlaybackStreams;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.ErrorFixerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlaybackRecoveryState;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.ExoPlayerInitializer;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer.CustomOverridesRenderersFactory;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.selector.RestoreTrackSelector;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.liskovsoft.smartyoutubetv2.tv.R;

import java.text.DateFormat;
import java.text.NumberFormat;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Pattern;
import java.util.concurrent.TimeUnit;

import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.Disposable;
import io.reactivex.schedulers.Schedulers;

import static com.liskovsoft.smartyoutubetv2.tv.ui.ondemand.DemandStyle.*;

final class DemandPlayer extends FrameLayout {
    private static final Pattern ISO_DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}(?=$|[Tt Zz+\\-])");
    private static final String TAG = "DemandPlayer";
    private static final int MAX_RECOVERY_ATTEMPTS = 4;
    private static final long CONTROLS_TIMEOUT_MS = 2_000;
    private static final int TIMELINE_GREEN = 0xff219653;
    interface NextPage {
        boolean request(List<Video> queue);
    }

    private final NextPage nextPage;
    private final TextView autoplayButton;
    private boolean autoplay = true;
    private boolean endless;
    private Runnable channelPicker;
    private boolean selectHeld;
    private final Runnable openChannelPicker = () -> {
        selectHeld = true;
        if (channelPicker != null) channelPicker.run();
    };
    private boolean freshRandomOnAdvance;
    private boolean ambient;
    private boolean manualAdvance;
    private boolean awaitingNext;
    private final Activity activity;
    private final PlayerView picture;
    private final LinearLayout controls;
    private final LinearLayout shortcuts;
    private final TextView speedButton;
    private final TextView commentsButton;
    private final DemandComments comments;
    private final TextView title;
    private final TextView status;
    private final TextView elapsedTime;
    private final TextView durationTime;
    private final TextView releaseDetails;
    private String displayedReleaseDate;
    private String displayedViews;
    private final TextView play;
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
    private Disposable metadataRequest;
    private Dialog menu;
    private boolean fullscreen;
    private boolean loading;
    private boolean changingVideo;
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
    private long retryAt;
    private boolean keepControlsOpen;
    private final Runnable hideInactiveControls = () -> {
        if (!keepControlsOpen && menu == null && !failed && fullscreen) hideControls();
    };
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
        previewStatus = text(activity, "", 14, WHITE);
        previewStatus.setBackgroundColor(PANEL);
        previewStatus.setGravity(Gravity.CENTER);
        previewStatus.setPadding(dp(activity, 8), dp(activity, 5), dp(activity, 8), dp(activity, 5));
        previewStatus.setVisibility(GONE);
        addView(previewStatus, new LayoutParams(-1, -2, Gravity.BOTTOM));

        controls = column(activity);
        controls.setBackground(surface(activity, DARK, BORDER));
        int pad = dp(activity, 10);
        controls.setPadding(pad, dp(activity, 5), pad, dp(activity, 5));
        LayoutParams overlay = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        int sideInset = dp(activity, 32);
        overlay.setMargins(sideInset, 0, sideInset, dp(activity, 18));
        addView(controls, overlay);

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        controls.addView(header, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout videoInfo = column(activity);
        header.addView(videoInfo, new LinearLayout.LayoutParams(0, -2, 1));
        title = text(activity, "", 16, WHITE);
        title.setIncludeFontPadding(false);
        title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        videoInfo.addView(title, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout metadata = new LinearLayout(activity);
        videoInfo.addView(metadata, new LinearLayout.LayoutParams(-1, -2));
        status = text(activity, "", 15, YELLOW);
        status.setMaxLines(2);
        status.setMaxWidth(dp(activity, 165));
        status.setPadding(dp(activity, 12), 0, 0, 0);
        durationTime = text(activity, "", 13, MUTED);
        durationTime.setIncludeFontPadding(false);
        metadata.addView(durationTime);
        releaseDetails = text(activity, "", 13, MUTED);
        releaseDetails.setIncludeFontPadding(false);
        releaseDetails.setPadding(dp(activity, 6), 0, 0, 0);
        releaseDetails.setMaxLines(2);
        releaseDetails.setEllipsize(TextUtils.TruncateAt.END);
        metadata.addView(releaseDetails, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(status);
        elapsedTime = text(activity, "", 13, MUTED);
        elapsedTime.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        elapsedTime.setPadding(dp(activity, 8), 0, 0, 0);
        header.addView(elapsedTime);

        LinearLayout progress = new LinearLayout(activity);
        progress.setGravity(Gravity.CENTER_VERTICAL);
        progress.setPadding(0, dp(activity, 2), 0, dp(activity, 2));
        controls.addView(progress, new LinearLayout.LayoutParams(-1, -2));
        play = action(activity, "", this::toggle);
        play.setMinHeight(dp(activity, 28));
        play.setPadding(dp(activity, 8), 0, 0, 0);
        play.setId(View.generateViewId());
        progress.addView(play, new LinearLayout.LayoutParams(dp(activity, 38), dp(activity, 28)));
        timeline = (SeekBar) activity.getLayoutInflater().inflate(R.layout.ondemand_timeline, progress, false);
        timeline.setMax(1000);
        timeline.setFocusable(true);
        timeline.setId(View.generateViewId());
        timeline.setContentDescription("Timeline, use left and right to seek");
        GradientDrawable track = timelineLayer(TIMELINE_GREEN);
        ClipDrawable position = new ClipDrawable(timelineLayer(YELLOW), Gravity.LEFT, ClipDrawable.HORIZONTAL);
        LayerDrawable timelineLayers = new LayerDrawable(new Drawable[]{track, position});
        timelineLayers.setId(0, android.R.id.background);
        timelineLayers.setId(1, android.R.id.progress);
        timeline.setProgressDrawable(timelineLayers);
        timeline.setThumb(null);
        timeline.setSplitTrack(false);
        timeline.setPadding(dp(activity, 6), 0, dp(activity, 2), 0);
        timeline.setOnFocusChangeListener((view, focused) ->
                view.setBackground(focused ? surface(activity, PANEL, Color.TRANSPARENT) : null));
        timeline.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { showControls(); }
            @Override public void onStopTrackingTouch(SeekBar bar) {}
            @Override public void onProgressChanged(SeekBar bar, int position, boolean user) {
                if (user) scrub(position);
            }
        });
        progress.addView(timeline, new LinearLayout.LayoutParams(0, dp(activity, 28), 1));
        play.setNextFocusRightId(timeline.getId());

        shortcuts = new LinearLayout(activity) {
            @Override protected void onMeasure(int width, int height) {
                int compactWidth = Math.min(MeasureSpec.getSize(width), dp(activity, 620));
                super.onMeasure(MeasureSpec.makeMeasureSpec(compactWidth, MeasureSpec.EXACTLY), height);
            }
        };
        shortcuts.setGravity(Gravity.CENTER);
        shortcuts.setBackground(surface(activity, DARK, BORDER));
        shortcuts.setPadding(dp(activity, 5), dp(activity, 3), dp(activity, 5), dp(activity, 3));
        LayoutParams shortcutPlacement = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        shortcutPlacement.setMargins(sideInset, dp(activity, 18), sideInset, 0);
        addView(shortcuts, shortcutPlacement);
        shortcuts.setVisibility(GONE);
        iconButton(shortcuts, "Previous", R.drawable.ondemand_previous, () -> step(-1));
        next = iconButton(shortcuts, "Next", R.drawable.ondemand_next, () -> step(1));
        commentsButton = iconButton(shortcuts, "Comments", R.drawable.ondemand_comments, this::openComments);
        speedButton = iconButton(shortcuts, "Speed", R.drawable.ondemand_speed, this::speed);
        iconButton(shortcuts, "Quality", R.drawable.ondemand_quality, this::quality);
        iconButton(shortcuts, "Captions", R.drawable.ondemand_captions, this::captions);
        autoplayButton = iconButton(shortcuts, "Autoplay", R.drawable.ondemand_autoplay, this::toggleAutoplay);
        focusSurface(autoplayButton, false);
        autoplayButton.setTextColor(WHITE);
        updateAutoplayButton();
        retry = button(header, "Retry", this::retryManually);
        retry.setVisibility(GONE);

        comments = new DemandComments(activity, this::closeComments);
        int drawerWidth = Math.min(dp(activity, 420), getResources().getDisplayMetrics().widthPixels * 3 / 5);
        addView(comments, new LayoutParams(drawerWidth, LayoutParams.MATCH_PARENT, Gravity.END));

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
            if (!keepControlsOpen) hideControls();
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
        updateAutoplayButton();
        if (!autoplay) {
            if (!manualAdvance) awaitingNext = false;
            if (playbackEnded) showControls();
        } else if (playbackEnded) {
            playNextAutomatically();
        }
    }

    private void playNextAutomatically() {
        if (queue == null || suspended || awaitingNext) return;
        discardRandomFuture();
        if (index + 1 < queue.size()) {
            startVideo(index + 1, 0, false);
        } else {
            awaitingNext = nextPage.request(queue);
            if (!awaitingNext) showControls();
            refresh();
        }
    }

    private void updateAutoplayButton() {
        autoplayButton.getCompoundDrawablesRelative()[0].setTint(autoplay ? YELLOW : WHITE);
        autoplayButton.setContentDescription(autoplay ? "Autoplay, on" : "Autoplay, off");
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
            showControls();
            refresh();
        }
    }

    String currentVideoId() {
        return video == null ? null : video.videoId;
    }

    boolean hasQueueItem(List<Video> list, int position) {
        return queue == list && index == position;
    }

    private GradientDrawable timelineLayer(int color) {
        GradientDrawable layer = new GradientDrawable();
        layer.setColor(color);
        layer.setCornerRadius(dp(activity, 5));
        layer.setSize(dp(activity, 1), dp(activity, 10));
        return layer;
    }

    private TextView iconButton(LinearLayout row, String label, int icon, Runnable action) {
        TextView button = button(row, label, action);
        button.setId(View.generateViewId());
        LinearLayout.LayoutParams slot = (LinearLayout.LayoutParams) button.getLayoutParams();
        slot.width = 0;
        slot.weight = 1;
        button.setLayoutParams(slot);
        button.setEllipsize(TextUtils.TruncateAt.END);
        Drawable glyph = activity.getDrawable(icon).mutate();
        glyph.setBounds(0, 0, dp(activity, 14), dp(activity, 14));
        glyph.setTintList(button.getTextColors());
        button.setCompoundDrawablesRelative(glyph, null, null, null);
        button.setCompoundDrawablePadding(dp(activity, 4));
        return button;
    }

    private TextView button(LinearLayout row, String label, Runnable action) {
        TextView button = action(activity, label, action);
        button.setTextSize(12);
        button.setSingleLine(true);
        button.setMinHeight(dp(activity, 28));
        button.setPadding(dp(activity, 5), 0, dp(activity, 5), 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(activity, 28));
        params.setMargins(dp(activity, 2), 0, dp(activity, 2), 0);
        row.addView(button, params);
        return button;
    }

    void open(List<Video> videos, int start, boolean continuous, boolean freshRandomOnAdvance) {
        queue = videos;
        endless = continuous;
        this.freshRandomOnAdvance = freshRandomOnAdvance;
        changingVideo = false;
        index = start;
        autoplay = true;
        updateAutoplayButton();
        load(start, 0);
    }

    void openAmbient(List<Video> videos) {
        ambient = true;
        setFullscreen(false);
        open(videos, 0, true, false);
    }

    void trimHistory(List<Video> list) {
        if (list != queue || index <= 64) return;
        int removeCount = index - 32;
        queue.subList(0, removeCount).clear();
        index -= removeCount;
    }

    void setChannelPicker(Runnable picker) {
        channelPicker = picker;
    }

    void setFullscreen(boolean expanded) {
        removeCallbacks(openChannelPicker);
        fullscreen = expanded;
        setFocusable(expanded);
        setDescendantFocusability(expanded ? FOCUS_AFTER_DESCENDANTS : FOCUS_BLOCK_DESCENDANTS);
        hideControls();
        hideShortcuts();
        comments.hide();
        if (expanded) {
            requestFocus();
            if (failed) showControls();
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
        if (position != index) {
            changingVideo = true;
            if (comments.isShown()) closeComments();
        }
        recoveryAttempts = 0;
        recoveryVideoFormat = null;
        qualityOverride = null;
        if (!revealControls && !keepControlsOpen) {
            hideControls();
        }
        load(position, start, false);
        if (revealControls && !failed) showControls();
    }

    private void retryManually() {
        YouTubeServiceManager.instance().invalidateFormatCache();
        load(index, retryAt);
    }

    private void load(int position, long start, boolean recovering) {
        if (request != null) request.dispose();
        if (metadataRequest != null) metadataRequest.dispose();
        int generation = ++loadGeneration;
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
        player.setPlayWhenReady(shouldPlay);
        if (!recovering) {
            title.setText(video.getTitle());
            displayedReleaseDate = null;
            displayedViews = null;
            updateReleaseDetails(listingReleaseDate(video.mediaItem), null);
        }
        refresh();

        try {
            ServiceManager service = YouTubeServiceManager.instance();
            service.allowRestrictedVideos(!GeneralData.instance(activity).isChildModeEnabled());
            MediaItemService mediaItems = service.getMediaItemService();
            request = mediaItems.getFormatInfoObserve(video.videoId)
                    .timeout(25, TimeUnit.SECONDS)
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe(format -> {
                        String uploaded;
                        String views;
                        try {
                            if (ambient && format.isLive()) {
                                loading = false;
                                finishVideo();
                                return;
                            }
                            uploaded = format.getUploadDate();
                            views = format.getViewCount();
                            if ("-1".equals(views)) views = null;
                            updateReleaseDetails(uploaded, views);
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
                            return;
                        }
                        if (!ambient && (!hasMetadata(uploaded) || !hasMetadata(views))) {
                            fetchReleaseDetails(mediaItems, video.videoId, generation,
                                    !hasMetadata(uploaded), !hasMetadata(views));
                        }
                    }, this::loadFailed);
        } catch (RuntimeException | LinkageError error) {
            loadFailed(error);
        }
    }

    private String listingReleaseDate(MediaItem item) {
        if (item == null) return null;
        long published = item.getPublishedDate();
        if (published > 0) return DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(published));
        return item.getProductionDate();
    }

    private static boolean hasMetadata(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static String formatReleaseDate(String date) {
        String value = date.trim();
        if (!ISO_DATE.matcher(value).find()) return value;
        TimeZone utc = TimeZone.getTimeZone("UTC");
        SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        parser.setLenient(false);
        parser.setTimeZone(utc);
        Date parsed = parser.parse(value.substring(0, 10), new ParsePosition(0));
        if (parsed == null) return value;
        DateFormat display = DateFormat.getDateInstance(DateFormat.MEDIUM);
        display.setTimeZone(utc);
        return display.format(parsed);
    }

    private static String formatViews(String count) {
        String value = count.trim();
        try {
            long views = Long.parseLong(value);
            if (views < 0) return null;
            return NumberFormat.getIntegerInstance().format(views) + (views == 1 ? " view" : " views");
        } catch (NumberFormatException ignored) {
            return value.matches("[0-9][0-9,.\\s]*") ? value + " views" : value;
        }
    }

    private void updateReleaseDetails(String date, String views) {
        if (hasMetadata(date)) displayedReleaseDate = formatReleaseDate(date);
        if (hasMetadata(views)) displayedViews = formatViews(views);
        String dateText = displayedReleaseDate == null ? "Release date unavailable" : displayedReleaseDate;
        releaseDetails.setText("·  " + dateText + (displayedViews == null ? "" : "  ·  " + displayedViews));
    }

    private void fetchReleaseDetails(MediaItemService service, String videoId, int generation,
                                     boolean needsDate, boolean needsViews) {
        metadataRequest = Observable.defer(() -> service.getMetadataObserve(videoId))
                .subscribeOn(Schedulers.io())
                .timeout(10, TimeUnit.SECONDS)
                .take(1)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(metadata -> {
                    if (released || generation != loadGeneration) return;
                    updateReleaseDetails(needsDate ? metadata.getPublishedDate() : null,
                            needsViews ? metadata.getViewCount() : null);
                }, error -> Log.d(TAG, "Could not load video release details", error));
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
        long now = SystemClock.uptimeMillis();
        if (retryAfter != 0) {
            if (now >= retryAfter) {
                recoveryAttempts++;
                load(index, retryAt, true);
            }
            return;
        }
        if (player.getPlaybackState() == Player.STATE_READY) {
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
        if (fullscreen) {
            hideShortcuts();
            showControls();
        }
        refresh();
        if (fullscreen) retry.requestFocus();
    }

    private void discardRandomFuture() {
        if (freshRandomOnAdvance && index + 1 < queue.size()) {
            queue.subList(index + 1, queue.size()).clear();
        }
    }

    private void step(int offset) {
        if (queue == null) return;
        if (offset > 0 && !awaitingNext) discardRandomFuture();
        int target = index + offset;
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
        if (!loading && state == Player.STATE_READY) changingVideo = false;
        boolean reconnecting = retryAfter != 0 || (loading && recoveryAttempts > 0);
        if (!fullscreen) {
            if (ambient) return;
            boolean showRecovery = reconnecting && !changingVideo && !awaitingNext;
            previewStatus.setVisibility(failed || showRecovery ? VISIBLE : GONE);
            if (failed || showRecovery) previewStatus.setText(failed ? status.getText() : "Reconnecting…");
            return;
        }
        boolean playing = player.getPlayWhenReady() && state != Player.STATE_ENDED;
        long duration = engine.getDurationMs();
        long elapsed = engine.getPositionMs();
        elapsedTime.setText(time(elapsed));
        long displayDuration = duration > 0 ? duration : SearchFilters.durationOf(video);
        durationTime.setText(displayDuration > 0 ? time(displayDuration) : "—");
        timeline.setProgress(duration > 0 ? (int) Math.max(0, Math.min(1000, (double) elapsed * 1000 / duration)) : 0);
        play.setContentDescription(playing ? "Pause" : "Play");
        int playIcon = playing ? R.drawable.ondemand_play : R.drawable.ondemand_pause;
        if (play.getTag() == null || (int) play.getTag() != playIcon) {
            play.setTag(playIcon);
            play.setCompoundDrawablesRelativeWithIntrinsicBounds(playIcon, 0, 0, 0);
            play.getCompoundDrawablesRelative()[0].mutate().setTintList(play.getTextColors());
        }
        next.setVisibility(endless || index + 1 < queue.size() ? VISIBLE : INVISIBLE);
        retry.setVisibility(failed ? VISIBLE : GONE);
        boolean waiting = !failed && !changingVideo && !awaitingNext
                && (loading || reconnecting || state == Player.STATE_BUFFERING);
        status.setVisibility(failed || waiting ? VISIBLE : GONE);
        if (waiting) status.setText(reconnecting ? "Reconnecting…" : loading ? "Loading video…" : "Buffering…");
        previewStatus.setVisibility(waiting && controls.getVisibility() != VISIBLE ? VISIBLE : GONE);
        if (waiting) previewStatus.setText(status.getText());
    }

    private void showControls() {
        if (!fullscreen || shortcuts.getVisibility() == VISIBLE || comments.isShown()) return;
        resetControlsTimeout();
        if (controls.getVisibility() != VISIBLE || !controls.hasFocus()) {
            controls.setVisibility(VISIBLE);
            timeline.requestFocus();
        }
        updateCaptionPosition();
    }

    private void resetControlsTimeout() {
        removeCallbacks(hideInactiveControls);
        if (!keepControlsOpen) postDelayed(hideInactiveControls, CONTROLS_TIMEOUT_MS);
    }

    private void hideControls() {
        keepControlsOpen = false;
        removeCallbacks(hideInactiveControls);
        if (fullscreen && controls.hasFocus()) focusPlayer();
        controls.setVisibility(GONE);
        updateCaptionPosition();
    }

    private void showShortcuts() {
        if (shortcuts.getVisibility() == VISIBLE) return;
        hideControls();
        shortcuts.setVisibility(VISIBLE);
        if (!next.isShown() || !next.requestFocus()) speedButton.requestFocus();
    }

    private void hideShortcuts() {
        if (fullscreen && shortcuts.hasFocus()) focusPlayer();
        shortcuts.setVisibility(GONE);
    }

    private void focusPlayer() {
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        requestFocus();
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
    }

    private void updateCaptionPosition() {
        if (picture.getSubtitleView() != null) {
            picture.getSubtitleView().setBottomPaddingFraction(
                    fullscreen && controls.getVisibility() == VISIBLE ? 0.18f : 0.08f);
        }
    }

    private void openComments() {
        if (video == null || TextUtils.isEmpty(video.videoId)) return;
        hideShortcuts();
        comments.open(video.videoId);
    }

    private void closeComments() {
        comments.hide();
        showShortcuts();
        commentsButton.requestFocus();
    }

    boolean dismissOverlay() {
        removeCallbacks(openChannelPicker);
        selectHeld = true;
        if (comments.isShown()) {
            closeComments();
            return true;
        }
        if (menu != null) {
            menu.dismiss();
            return true;
        }
        if (shortcuts.getVisibility() == VISIBLE) {
            hideShortcuts();
            return true;
        }
        if (controls.getVisibility() != VISIBLE) return false;
        hideControls();
        return true;
    }

    boolean handleKey(KeyEvent event) {
        int key = event.getKeyCode();
        if (comments.isShown()) {
            if (key != KeyEvent.KEYCODE_DPAD_LEFT) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) closeComments();
            return true;
        }
        if (fullscreen) {
            boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
            boolean timelineVisible = controls.getVisibility() == VISIBLE;
            boolean shortcutsVisible = shortcuts.getVisibility() == VISIBLE;
            View focused = findFocus();
            if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down && event.getRepeatCount() == 0) {
                    removeCallbacks(openChannelPicker);
                    selectHeld = true;
                    if (shortcutsVisible) hideShortcuts();
                    else if (timelineVisible) hideControls();
                    else if (key == KeyEvent.KEYCODE_DPAD_UP) showShortcuts();
                    else {
                        keepControlsOpen = true;
                        showControls();
                    }
                }
                return true;
            }
            if (!shortcutsVisible && (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT)
                    && (!timelineVisible || focused == timeline)) {
                if (down) {
                    showControls();
                    seek(key == KeyEvent.KEYCODE_DPAD_LEFT ? -10_000 : 10_000);
                }
                return true;
            }
            boolean select = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                    || key == KeyEvent.KEYCODE_NUMPAD_ENTER;
            boolean controlsClick = focused != null && (shortcutsVisible || focused == retry);
            if (select && endless && channelPicker != null) {
                if (down && event.getRepeatCount() == 0) {
                    selectHeld = false;
                    removeCallbacks(openChannelPicker);
                    postDelayed(openChannelPicker, ViewConfiguration.getLongPressTimeout());
                } else if (event.getAction() == KeyEvent.ACTION_UP) {
                    removeCallbacks(openChannelPicker);
                    if (!selectHeld && !event.isCanceled()) {
                        if (controlsClick) focused.performClick();
                        else toggle();
                    }
                }
                return true;
            }
            if (select && !controlsClick && (!timelineVisible || focused == timeline || focused == play)) {
                if (down && event.getRepeatCount() == 0) toggle();
                return true;
            }
            if (timelineVisible && down) resetControlsTimeout();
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
                    if (fullscreen && (key == KeyEvent.KEYCODE_MEDIA_REWIND
                            || key == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)) showControls();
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

    private void captions() {
        List<FormatItem> formats = engine.getSubtitleFormats();
        FormatItem off = FormatItem.SUBTITLE_NONE;
        FormatItem[] options = {off, null, null};
        int selected = 0;
        if (formats != null) {
            for (FormatItem format : formats) {
                String language = format.getLanguage();
                if (TextUtils.isEmpty(language)) continue;
                String base = language.toLowerCase(Locale.ROOT).split("[-_]", 2)[0];
                int index = "en".equals(base) ? 1 : "es".equals(base) ? 2 : 0;
                if (index == 0) continue;
                if (options[index] == null || format.isSelected()) options[index] = format;
                if (format.isSelected()) selected = index;
            }
        }
        openMenu("Captions", new CharSequence[]{"Off", "English", "Spanish"}, selected, index -> {
            FormatItem caption = options[index];
            if (caption == null) {
                post(() -> openMenu(index == 1 ? "English captions are unavailable" : "Spanish captions are unavailable",
                        new CharSequence[]{"Close"}, 0, ignored -> {}));
                return;
            }
            PlayerData.instance(activity).setFormat(caption);
            engine.selectFormat(caption);
        });
    }

    private void quality() {
        List<FormatItem> formats = engine.getVideoFormats();
        if (formats == null || formats.isEmpty()) {
            openMenu("Video Quality", new CharSequence[]{"Quality unavailable"}, -1, index -> {});
            return;
        }
        CharSequence[] names = new CharSequence[formats.size()];
        int selected = -1;
        boolean auto = qualityOverride == null && recoveryVideoFormat == null;
        for (int i = 0; i < formats.size(); i++) {
            FormatItem format = formats.get(i);
            names[i] = format.isDefault() ? "Auto · up to 1080p60" : format.getTitle();
            if (auto ? format.isDefault() : format.isSelected()) selected = i;
        }
        openMenu("Video Quality", names, selected, index -> {
            FormatItem format = formats.get(index);
            recoveryVideoFormat = null;
            qualityOverride = format.isDefault() ? null : format;
            if (qualityOverride == null) autoQuality();
            else engine.selectFormat(qualityOverride);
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
        removeCallbacks(openChannelPicker);
        selectHeld = true;
        suspended = true;
        resumePlaying = player.getPlayWhenReady();
        player.setPlayWhenReady(false);
    }

    void resume() {
        suspended = false;
        if (resumePlaying && !failed) player.setPlayWhenReady(true);
        if (awaitingNext && queue != null) onQueueUpdated(queue, false);
        else if (autoplay && playbackEnded && !failed) playNextAutomatically();
    }

    void release() {
        removeCallbacks(openChannelPicker);
        removeCallbacks(hideInactiveControls);
        released = true;
        comments.hide();
        removeCallbacks(ticker);
        if (request != null) request.dispose();
        if (metadataRequest != null) metadataRequest.dispose();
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
