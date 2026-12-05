package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

final class DemandStyle {
    static final int DARK = 0xff081733;
    static final int PANEL = 0xff102951;
    static final int ROW = 0xff173764;
    static final int BORDER = 0xff315585;
    static final int YELLOW = 0xffffdb52;
    static final int WHITE = 0xfff4f7ff;
    static final int MUTED = 0xffb4c8e8;

    private DemandStyle() {}

    interface Choice {
        void select(int index);
    }

    static int dp(Context context, float size) {
        return Math.round(size * context.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable surface(Context context, int color, int edge) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(context, 5));
        if (edge != Color.TRANSPARENT) background.setStroke(dp(context, 1), edge);
        return background;
    }

    static void focusSurface(View view, boolean fill) {
        Context context = view.getContext();
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused},
                surface(context, fill ? YELLOW : DARK, YELLOW));
        background.addState(new int[]{}, surface(context, ROW, BORDER));
        view.setBackground(background);
        view.setFocusable(true);
    }

    static LinearLayout column(Context context) {
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        return panel;
    }

    static TextView text(Context context, CharSequence label, int size, int color) {
        TextView view = new TextView(context);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    static TextView action(Context context, CharSequence label, Runnable command) {
        TextView button = text(context, label, 16, WHITE);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(context, 42));
        int padding = dp(context, 8);
        button.setPadding(padding, dp(context, 4), padding, dp(context, 4));
        button.setMaxLines(2);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setTextColor(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_focused}, new int[]{}}, new int[]{DARK, WHITE}));
        focusSurface(button, true);
        button.setOnClickListener(view -> command.run());
        return button;
    }

    static Dialog dialog(Activity activity) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        return dialog;
    }

    static LinearLayout dialogPanel(Activity activity, String title) {
        LinearLayout panel = column(activity);
        panel.setBackground(surface(activity, PANEL, BORDER));
        int pad = dp(activity, 16);
        panel.setPadding(pad, pad, pad, pad);
        TextView heading = text(activity, title, 23, WHITE);
        heading.setPadding(0, 0, 0, dp(activity, 8));
        panel.addView(heading);
        return panel;
    }

    static Dialog choices(Activity activity, String heading, CharSequence[] labels, int selected,
                          Choice choose, Runnable dismissed) {
        return choices(activity, heading, labels, selected, choose, dismissed, 4);
    }

    static Dialog choices(Activity activity, String heading, CharSequence[] labels, int selected,
                          Choice choose, Runnable dismissed, int rowSpacing) {
        Dialog dialog = dialog(activity);
        LinearLayout options = dialogPanel(activity, heading);
        View focus = null;
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView button = action(activity, i == selected ? "✓  " + labels[i] : labels[i], () -> {
                choose.select(index);
                dialog.dismiss();
            });
            button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = dp(activity, rowSpacing);
            options.addView(button, params);
            if (focus == null || i == selected) focus = button;
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.setFocusable(false);
        scroll.addView(options);
        dialog.setContentView(scroll);
        if (dismissed != null) dialog.setOnDismissListener(ignored -> dismissed.run());
        dialog.show();
        int width = dp(activity, 370);
        options.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), 0);
        int maxHeight = activity.getWindow().getDecorView().getHeight() - dp(activity, 48);
        dialog.getWindow().setLayout(width, Math.min(options.getMeasuredHeight(), maxHeight));
        if (focus != null) focus.requestFocus();
        return dialog;
    }

    static String time(long milliseconds) {
        long seconds = Math.max(0, milliseconds / 1000);
        if (seconds >= 3600) {
            return String.format(Locale.getDefault(), "%d:%02d:%02d",
                    seconds / 3600, seconds / 60 % 60, seconds % 60);
        }
        return String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60);
    }
}
