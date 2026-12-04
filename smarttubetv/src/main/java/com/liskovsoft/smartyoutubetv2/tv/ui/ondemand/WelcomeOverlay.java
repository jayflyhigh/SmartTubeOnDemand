package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import static com.liskovsoft.smartyoutubetv2.tv.ui.ondemand.DemandStyle.*;

final class WelcomeOverlay extends FrameLayout {
    private final View backdrop;
    private final TextView greeting;
    private final LinearLayout logo;
    private final int inset;
    private boolean started;
    private boolean pinned;
    private Runnable onReady;
    private final Runnable slide = this::slideLogo;
    private final Runnable finish = this::pinLogo;

    WelcomeOverlay(Context context) {
        super(context);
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
        logo.addView(youtube);
        TextView onDemand = text(context, "ON DEMAND", 12, YELLOW);
        onDemand.setLetterSpacing(0.15f);
        logo.addView(onDemand);
        addView(logo, centered());
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (started || getWidth() == 0 || getHeight() == 0) return;
        started = true;
        logo.setAlpha(0f);
        logo.setScaleX(0.85f);
        logo.setScaleY(0.85f);
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(400).start();
        postDelayed(slide, 1_250);
    }

    private void slideLogo() {
        if (!isAttachedToWindow()) return;
        // Scale towards the bottom-right pivot, then move the pivot into the corner.
        logo.setPivotX(logo.getWidth());
        logo.setPivotY(logo.getHeight());
        greeting.animate().alpha(0f).setDuration(350).start();
        backdrop.animate().alpha(0f).setDuration(700).start();
        logo.animate().translationX(getWidth() - inset - logo.getRight())
                .translationY(getHeight() - inset - logo.getBottom()).scaleX(0.58f).scaleY(0.58f)
                .setDuration(700).setInterpolator(new DecelerateInterpolator())
                .withEndAction(finish).start();
        postDelayed(finish, 850);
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

    void whenReady(Runnable callback) {
        onReady = callback;
    }

    private LayoutParams centered() {
        return new LayoutParams(-2, -2, Gravity.CENTER);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(slide);
        removeCallbacks(finish);
        logo.animate().cancel();
        greeting.animate().cancel();
        backdrop.animate().cancel();
        onReady = null;
        super.onDetachedFromWindow();
    }
}
