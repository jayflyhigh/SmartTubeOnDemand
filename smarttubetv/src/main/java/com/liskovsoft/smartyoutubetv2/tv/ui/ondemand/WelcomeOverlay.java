package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.liskovsoft.smartyoutubetv2.tv.R;

import static com.liskovsoft.smartyoutubetv2.tv.ui.ondemand.DemandStyle.*;

final class WelcomeOverlay extends FrameLayout {
    private static final long SLIDE_START_MS = 7_750;
    private static final long SLIDE_DURATION_MS = 950;
    private MediaPlayer sound;
    private boolean audioEnabled = true;
    private final View backdrop;
    private final TextView greeting;
    private final LinearLayout logo;
    private final int inset;
    private final boolean animateIntro;
    private boolean started;
    private boolean scoreStarted;
    private boolean sliding;
    private final Runnable playScore = this::startScore;
    private boolean pinned;
    private Runnable onReady;
    private final Runnable slide = this::slideLogo;
    private final Runnable finish = this::pinLogo;

    WelcomeOverlay(Context context, boolean animateIntro) {
        super(context);
        this.animateIntro = animateIntro;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        inset = dp(context, 8);
        backdrop = new View(context);
        backdrop.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff184777, DARK, 0xff101b40}));
        addView(backdrop, new LayoutParams(-1, -1));

        greeting = text(context, "WELCOME TO", 14, YELLOW);
        greeting.setLetterSpacing(0.22f);
        LayoutParams greetingPlacement = centered();
        greetingPlacement.bottomMargin = dp(context, 43);
        addView(greeting, greetingPlacement);

        logo = column(context);
        logo.setGravity(Gravity.CENTER);
        logo.setPadding(dp(context, 15), dp(context, 6), dp(context, 15), dp(context, 6));
        logo.setBackground(surface(context, 0xea102951, BORDER));
        TextView youtube = text(context, "YouTube", 28, WHITE);
        youtube.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        youtube.setGravity(Gravity.CENTER);
        logo.addView(youtube, new LinearLayout.LayoutParams(-1, -2));
        TextView onDemand = text(context, "ON DEMAND", 12, YELLOW);
        onDemand.setLetterSpacing(0.15f);
        onDemand.setGravity(Gravity.CENTER);
        logo.addView(onDemand, new LinearLayout.LayoutParams(-1, -2));
        addView(logo, centered());
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (started || getWidth() == 0 || getHeight() == 0) return;
        started = true;
        if (!animateIntro) {
            logo.setPivotX(logo.getWidth());
            logo.setPivotY(logo.getHeight());
            post(finish);
            return;
        }
        logo.setAlpha(0f);
        logo.setScaleX(0.85f);
        logo.setScaleY(0.85f);
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(680).start();
        post(playScore);
        postDelayed(slide, SLIDE_START_MS);
    }

    private void slideLogo() {
        if (!isAttachedToWindow()) return;
        sliding = true;
        playSound(R.raw.ondemand_logo_slide);
        // Scale towards the bottom-right pivot, then move the pivot into the corner.
        logo.setPivotX(logo.getWidth());
        logo.setPivotY(logo.getHeight());
        greeting.animate().alpha(0f).setDuration(350).start();
        backdrop.animate().alpha(0f).setDuration(SLIDE_DURATION_MS).start();
        logo.animate().translationX(getWidth() - inset - logo.getRight())
                .translationY(getHeight() - inset - logo.getBottom()).scaleX(0.58f).scaleY(0.58f)
                .setDuration(SLIDE_DURATION_MS).setInterpolator(new DecelerateInterpolator())
                .withEndAction(finish).start();
        postDelayed(finish, SLIDE_DURATION_MS + 150);
    }

    private void pinLogo() {
        if (pinned || !isAttachedToWindow()) return;
        pinned = true;
        removeCallbacks(finish);
        logo.animate().cancel();
        logo.setAlpha(1f);
        logo.setScaleX(0.58f);
        logo.setScaleY(0.58f);
        LayoutParams pinned = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        pinned.setMarginEnd(inset);
        pinned.bottomMargin = inset;
        logo.setLayoutParams(pinned);
        logo.setTranslationX(0f);
        logo.setTranslationY(0f);
        backdrop.setVisibility(GONE);
        greeting.setVisibility(GONE);
        if (onReady != null) onReady.run();
    }

    void setAudioEnabled(boolean enabled) {
        audioEnabled = enabled;
        if (!enabled) releaseSound();
        else startScore();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) startScore();
    }

    private void startScore() {
        if (!animateIntro || !started || scoreStarted || sliding || pinned) return;
        scoreStarted = playSound(R.raw.ondemand_welcome);
    }

    private boolean playSound(int resource) {
        releaseSound();
        if (!audioEnabled || !isAttachedToWindow() || getWindowVisibility() != VISIBLE) return false;
        try {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            sound = MediaPlayer.create(getContext(), resource, attributes, AudioManager.AUDIO_SESSION_ID_GENERATE);
            if (sound != null) {
                sound.setOnCompletionListener(complete -> {
                    if (complete == sound) releaseSound();
                });
                sound.start();
                return true;
            }
        } catch (RuntimeException failure) {
            releaseSound();
        }
        return false;
    }

    private void releaseSound() {
        if (sound == null) return;
        sound.release();
        sound = null;
    }

    void whenReady(Runnable callback) {
        onReady = callback;
    }

    private LayoutParams centered() {
        return new LayoutParams(-2, -2, Gravity.CENTER);
    }

    @Override protected void onDetachedFromWindow() {
        releaseSound();
        removeCallbacks(playScore);
        removeCallbacks(slide);
        removeCallbacks(finish);
        logo.animate().cancel();
        greeting.animate().cancel();
        backdrop.animate().cancel();
        onReady = null;
        super.onDetachedFromWindow();
    }
}
