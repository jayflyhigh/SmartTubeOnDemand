package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.Rect;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.Disposable;

import static com.liskovsoft.smartyoutubetv2.tv.ui.ondemand.DemandStyle.*;

public final class OnDemandActivity extends Activity {
    private static final String TAG = "OnDemandActivity";
    private static final int PAGE_TIMEOUT_SECONDS = 25;

    private final List<String> saved = new ArrayList<>();
    private final Set<String> seenVideos = new HashSet<>();
    private final Set<String> knownPages = new HashSet<>();
    private final ArrayDeque<MediaGroup> pages = new ArrayDeque<>();
    private final SearchFilters filters = new SearchFilters();
    private final List<View> videoRows = new ArrayList<>();
    private List<Video> videos = new ArrayList<>();

    private SharedPreferences preferences;
    private FrameLayout screen;
    private LinearLayout browser;
    private FrameLayout preview;
    private ScrollView scroll;
    private LinearLayout rows;
    private TextView heading;
    private TextView status;
    private TextView pageAction;
    private TextView save;
    private TextView duration;
    private TextView date;
    private TextView priority;
    private TextView remove;
    private Dialog browserDialog;

    private Disposable request;
    private String query;
    private String origin;
    private String homeSelection;
    private View browserSelection;
    private int focusIndex;
    private int restoreIndex;
    private int autoPageBudget;
    private boolean firstPage;
    private boolean loading;
    private boolean failed;

    private DemandPlayer player;
    private boolean fullscreen;
    private View playbackReturnFocus;
    private int playbackScrollY;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        preferences = getSharedPreferences("on_demand", MODE_PRIVATE);
        try {
            JSONArray entries = new JSONArray(preferences.getString("searches", "[]"));
            for (int i = 0; i < entries.length(); i++) saved.add(entries.getString(i));
        } catch (JSONException error) {
            Log.w(TAG, "Could not read saved searches", error);
        }
        buildBrowser();
        showHome(null);
        if (state != null && state.getString("query") != null) {
            filters.duration = state.getInt("duration");
            filters.date = state.getInt("date");
            filters.priority = state.getInt("priority");
            search(state.getString("query"), state.getString("origin"), state.getInt("row"));
        }
    }

    private void buildBrowser() {
        screen = new FrameLayout(this);
        screen.setBackgroundColor(DARK);
        browser = column(this);
        browser.setPadding(dp(this, 40), dp(this, 22), dp(this, 40), dp(this, 24));
        screen.addView(browser, new FrameLayout.LayoutParams(-1, -1));
        setContentView(screen);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = text(this, "YouTube", 34, WHITE);
        brand.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        header.addView(brand);
        TextView product = text(this, "ON DEMAND", 15, YELLOW);
        product.setPadding(dp(this, 14), 0, 0, 0);
        product.setLetterSpacing(0.15f);
        header.addView(product, new LinearLayout.LayoutParams(0, -2, 1));
        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm a");
        clock.setFormat24Hour("HH:mm");
        clock.setTextSize(22);
        clock.setTextColor(WHITE);
        header.addView(clock);
        browser.addView(header, new LinearLayout.LayoutParams(-1, dp(this, 51)));
        View line = new View(this);
        line.setBackgroundColor(BORDER);
        browser.addView(line, new LinearLayout.LayoutParams(-1, dp(this, 2)));

        LinearLayout columns = new LinearLayout(this);
        columns.setPadding(0, dp(this, 14), 0, 0);
        browser.addView(columns, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout left = column(this);
        left.setPadding(0, 0, dp(this, 20), 0);
        columns.addView(left, new LinearLayout.LayoutParams(0, -1, 58));
        heading = text(this, "", 24, WHITE);
        heading.setSingleLine(true);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setPadding(0, 0, 0, dp(this, 8));
        left.addView(heading);

        scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        left.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        rows = column(this);
        scroll.addView(rows);
        pageAction = action(this, "Load more videos", this::loadMore);
        pageAction.setVisibility(View.GONE);
        left.addView(pageAction);
        status = text(this, "", 16, MUTED);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        left.addView(status);

        LinearLayout right = column(this);
        columns.addView(right, new LinearLayout.LayoutParams(0, -1, 42));
        preview = new FrameLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(width) * 9 / 16,
                        MeasureSpec.EXACTLY));
            }
        };
        int inset = dp(this, 3);
        preview.setPadding(inset, inset, inset, inset);
        preview.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        focusSurface(preview, false);
        preview.setOnClickListener(view -> {
            if (player != null) expandPlayer();
        });
        preview.setContentDescription("Open playing video full screen");
        setPreviewAvailable(false);
        preview.addOnLayoutChangeListener((view, leftEdge, topEdge, rightEdge, bottomEdge,
                oldLeft, oldTop, oldRight, oldBottom) -> positionDock());
        right.addView(preview, new LinearLayout.LayoutParams(-1, -2));

        duration = addSideAction(right, this::chooseDuration);
        date = addSideAction(right, this::chooseDate);
        priority = addSideAction(right, this::choosePriority);
        save = addSideAction(right, this::saveSearch);
        remove = addSideAction(right, () -> {
            if (homeSelection != null) confirmRemoval(homeSelection);
        });
        remove.setText("Remove Saved Search");
    }


    private TextView addSideAction(LinearLayout panel, Runnable click) {
        TextView button = action(this, "", click);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(this, 5);
        panel.addView(button, params);
        return button;
    }

    private void setPreviewAvailable(boolean available) {
        preview.setEnabled(available);
        preview.setFocusable(available);
        preview.setImportantForAccessibility(available ? View.IMPORTANT_FOR_ACCESSIBILITY_YES
                : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    private void updateFilters() {
        duration.setText("Duration  ·  " + SearchFilters.DURATIONS[filters.duration]);
        date.setText("Upload Date  ·  " + SearchFilters.DATES[filters.date]);
        priority.setText("Prioritize  ·  " + SearchFilters.PRIORITIES[filters.priority]);
        save.setText(isSaved(query) ? "Search Saved" : "Save Search");
    }

    private void chooseDuration() {
        chooseFilter("Duration", SearchFilters.DURATIONS, filters.duration,
                value -> filters.duration = value, duration);
    }

    private void chooseDate() {
        chooseFilter("Upload Date", SearchFilters.DATES, filters.date, value -> filters.date = value, date);
    }

    private void choosePriority() {
        chooseFilter("Prioritize", SearchFilters.PRIORITIES, filters.priority,
                value -> filters.priority = value, priority);
    }

    private void chooseFilter(String title, String[] labels, int selected, Choice update, View button) {
        browserDialog = choices(this, title, labels, selected, value -> {
            if (value != selected) {
                update.select(value);
                search(query, origin, -1);
            }
        }, () -> {
            browserDialog = null;
            button.requestFocus();
        });
    }

    private void showHome(String selected) {
        stopPlayer();
        cancelRequest();
        query = null;
        homeSelection = selected;
        heading.setText("Home");
        status.setText("");
        pageAction.setVisibility(View.GONE);
        duration.setVisibility(View.GONE);
        date.setVisibility(View.GONE);
        priority.setVisibility(View.GONE);
        save.setVisibility(View.GONE);
        remove.setVisibility(View.GONE);
        clearRows();
        videoRows.clear();
        videos = new ArrayList<>();
        pages.clear();
        View target = homeRow("Search", null);
        for (String term : saved) {
            View row = homeRow(term, term);
            if (term.equals(selected)) target = row;
        }
        target.requestFocus();
    }

    private View homeRow(String label, String term) {
        TextView row = action(this, label, () -> {
            if (term == null) openSearch();
            else newSearch(term, term);
        });
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setTextSize(20);
        row.setOnFocusChangeListener((view, focused) -> {
            if (focused) {
                browserSelection = row;
                homeSelection = term;
                remove.setVisibility(term == null ? View.GONE : View.VISIBLE);
            }
        });
        if (term != null) row.setOnLongClickListener(view -> {
            confirmRemoval(term);
            return true;
        });
        appendRow(row);
        return row;
    }

    private void openSearch() {
        Dialog dialog = dialog(this);
        LinearLayout panel = dialogPanel(this, "Search YouTube");
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setTextSize(22);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setHint("Enter a search term");
        panel.addView(input, new LinearLayout.LayoutParams(-1, -2));
        Runnable submit = () -> {
            String term = input.getText().toString().trim();
            if (!term.isEmpty()) {
                dialog.dismiss();
                newSearch(term, null);
            }
        };
        input.setOnEditorActionListener((view, id, event) -> {
            if (id == EditorInfo.IME_ACTION_SEARCH) {
                submit.run();
                return true;
            }
            if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER) {
                if (event.getAction() == KeyEvent.ACTION_UP) submit.run();
                return true;
            }
            return false;
        });
        panel.addView(action(this, "Search", submit));
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        showDialog(dialog, panel);
        input.requestFocus();
    }

    private void confirmRemoval(String term) {
        Dialog dialog = dialog(this);
        LinearLayout panel = dialogPanel(this, "Remove “" + term + "”?");
        TextView cancel = action(this, "Cancel", dialog::dismiss);
        panel.addView(cancel);
        panel.addView(action(this, "Remove Saved Search", () -> {
            saved.remove(term);
            persistSaved();
            dialog.dismiss();
            showHome(null);
        }));
        showDialog(dialog, panel);
        cancel.requestFocus();
    }

    private void showDialog(Dialog dialog, LinearLayout panel) {
        browserDialog = dialog;
        dialog.setOnDismissListener(ignored -> browserDialog = null);
        dialog.setContentView(panel);
        dialog.show();
        dialog.getWindow().setLayout(dp(this, 440), -2);
    }

    private boolean isSaved(String term) {
        if (term == null) return false;
        String normalized = term.replaceAll("\\s+", " ");
        for (String entry : saved) {
            if (entry.replaceAll("\\s+", " ").equalsIgnoreCase(normalized)) return true;
        }
        return false;
    }

    private void saveSearch() {
        if (query != null && !isSaved(query)) {
            saved.add(query);
            persistSaved();
            updateFilters();
        }
    }

    private void persistSaved() {
        preferences.edit().putString("searches", new JSONArray(saved).toString()).apply();
    }

    private void newSearch(String term, String source) {
        filters.duration = filters.date = filters.priority = 0;
        search(term, source, 0);
    }

    private void search(String term, String source, int initialSelection) {
        cancelRequest();
        query = term;
        origin = source;
        focusIndex = 0;
        restoreIndex = initialSelection;
        firstPage = true;
        failed = false;
        autoPageBudget = 3;
        videos = new ArrayList<>();
        videoRows.clear();
        seenVideos.clear();
        knownPages.clear();
        pages.clear();
        clearRows();
        scroll.scrollTo(0, 0);
        heading.setText(term);
        duration.setVisibility(View.VISIBLE);
        date.setVisibility(View.VISIBLE);
        priority.setVisibility(View.VISIBLE);
        save.setVisibility(View.VISIBLE);
        remove.setVisibility(View.GONE);
        updateFilters();
        if (initialSelection >= 0) duration.requestFocus();
        loadPage();
    }

    private void cancelRequest() {
        if (request != null) request.dispose();
        request = null;
        loading = false;
    }

    private <T> Observable<T> onScreen(Observable<T> source) {
        return source.timeout(PAGE_TIMEOUT_SECONDS, TimeUnit.SECONDS).observeOn(AndroidSchedulers.mainThread());
    }

    private void loadMore() {
        autoPageBudget = 3;
        if (videos.isEmpty()) restoreIndex = 0;
        loadPage();
    }

    private void loadPage() {
        if (loading || query == null || (!firstPage && pages.isEmpty())) return;
        loading = true;
        failed = false;
        if (pageAction.hasFocus()) {
            if (!videoRows.isEmpty()) videoRows.get(Math.min(focusIndex, videoRows.size() - 1)).requestFocus();
            else duration.requestFocus();
        }
        pageAction.setVisibility(View.GONE);
        status.setText(firstPage ? "Searching YouTube…" : "Loading more videos…");
        try {
            ContentService service = YouTubeServiceManager.instance().getContentService();
            if (firstPage) {
                request = onScreen(service.getSearchObserve(query, filters.searchOptions()))
                        .subscribe(groups -> {
                            for (MediaGroup group : groups) appendGroup(group);
                        }, this::searchFailed, () -> {
                            firstPage = false;
                            pageComplete();
                        });
            } else {
                MediaGroup previous = pages.getFirst();
                request = onScreen(service.continueGroupObserve(previous)).subscribe(this::appendGroup,
                        this::searchFailed, () -> {
                            pages.removeFirst();
                            pageComplete();
                        });
            }
        } catch (RuntimeException error) {
            searchFailed(error);
        }
    }

    private void appendGroup(MediaGroup group) {
        if (group == null) return;
        String next = group.getNextPageKey();
        if (!TextUtils.isEmpty(next) && knownPages.add(next)) pages.addLast(group);
        List<MediaItem> items = group.getMediaItems();
        if (items == null) return;
        for (MediaItem item : items) {
            if (item == null || TextUtils.isEmpty(item.getVideoId())) continue;
            Video video = Video.from(item);
            if (!filters.includes(video) || !seenVideos.add(video.videoId)) continue;
            int index = videos.size();
            videos.add(video);
            addVideoRow(video, index);
        }
    }

    private void searchFailed(Throwable error) {
        Log.w(TAG, "Video search failed", error);
        loading = false;
        failed = true;
        status.setText("Couldn’t load videos. Try again.");
        pageAction.setText("Retry");
        pageAction.setVisibility(View.VISIBLE);
        if (videos.isEmpty() && !fullscreen && browserDialog == null) pageAction.requestFocus();
    }

    private void pageComplete() {
        boolean more = !pages.isEmpty();
        if (restoreIndex >= 0 && !videoRows.isEmpty() && (restoreIndex < videoRows.size() || !more || autoPageBudget == 0)) {
            View selected = videoRows.get(Math.min(restoreIndex, videoRows.size() - 1));
            browserSelection = selected;
            restoreIndex = -1;
            if (!fullscreen && browserDialog == null && !preview.hasFocus()) selected.requestFocus();
        }
        loading = false;
        if (more && (videos.isEmpty() || restoreIndex >= videos.size()) && autoPageBudget > 0) {
            autoPageBudget--;
            rows.post(() -> {
                if (query != null && !failed) loadPage();
            });
            return;
        }
        status.setText(videos.isEmpty() ? (more ? "No matches in the pages loaded." : "No videos found.") : "");
        pageAction.setText("Load more videos");
        pageAction.setVisibility(more ? View.VISIBLE : View.GONE);
    }

    private void addVideoRow(Video video, int index) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int padding = dp(this, 9);
        row.setPadding(padding, dp(this, 5), padding, dp(this, 5));
        focusSurface(row, true);
        row.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        row.setOnClickListener(view -> openVideo(index));

        LinearLayout labels = column(this);
        TextView title = text(this, video.getTitle(), 20, WHITE);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(title);
        long length = SearchFilters.durationOf(video);
        String details = length > 0 ? time(length) : video.badge;
        String author = video.getAuthor();
        if (!TextUtils.isEmpty(author)) details = TextUtils.isEmpty(details) ? author : author + "  ·  " + details;
        TextView subtitle = text(this, details, 15, MUTED);
        subtitle.setSingleLine();
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(subtitle);
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));

        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackground(surface(this, DARK, BORDER));
        LinearLayout.LayoutParams imageLayout = new LinearLayout.LayoutParams(dp(this, 112), dp(this, 63));
        imageLayout.setMarginStart(dp(this, 10));
        row.addView(image, imageLayout);
        Glide.with(this).load(video.getCardImageUrl()).fitCenter().dontAnimate()
                .placeholder(R.drawable.ondemand_banner).error(R.drawable.ondemand_banner).into(image);
        row.setTag(image);
        row.setOnFocusChangeListener((view, selected) -> {
            title.setTextColor(selected ? DARK : WHITE);
            subtitle.setTextColor(selected ? DARK : MUTED);
            if (selected) {
                focusIndex = index;
                browserSelection = row;
                if (!failed && index >= videos.size() - 3) loadMore();
            }
        });
        videoRows.add(row);
        appendRow(row);
    }

    private void appendRow(View row) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(this, 4);
        rows.addView(row, params);
    }

    private void clearRows() {
        for (int i = 0; i < rows.getChildCount(); i++) {
            Object tag = rows.getChildAt(i).getTag();
            if (tag instanceof ImageView) Glide.with(this).clear((ImageView) tag);
        }
        rows.removeAllViews();
        browserSelection = null;
    }

    private void openVideo(int index) {
        Video selected = videos.get(index);
        boolean sameVideo = player != null && selected.videoId.equals(player.videoId());
        try {
            if (player == null) {
                player = new DemandPlayer(this);
                screen.addView(player, new FrameLayout.LayoutParams(-1, -1));
            }
            expandPlayer();
            if (!sameVideo) player.open(videos, index);
        } catch (RuntimeException | LinkageError error) {
            Log.e(TAG, "Could not start playback", error);
            stopPlayer();
            browser.setVisibility(View.VISIBLE);
            if (browserSelection != null) browserSelection.requestFocus();
            browserDialog = choices(this, "Couldn’t start playback", new CharSequence[]{"Retry", "Close"}, 1,
                    choice -> {
                        if (choice == 0) screen.post(() -> openVideo(index));
                    }, () -> browserDialog = null);
        }
    }

    private void expandPlayer() {
        if (fullscreen) return;
        playbackReturnFocus = rows.hasFocus() ? getCurrentFocus() : browserSelection;
        playbackScrollY = scroll.getScrollY();
        fullscreen = true;
        browser.setVisibility(View.INVISIBLE);
        player.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        player.setFullscreen(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void dockPlayer() {
        fullscreen = false;
        player.setFullscreen(false);
        positionDock();
        setPreviewAvailable(true);
        browser.setVisibility(View.VISIBLE);
        if (playbackReturnFocus != null && playbackReturnFocus.getParent() == rows) {
            playbackReturnFocus.requestFocus();
            scroll.scrollTo(0, playbackScrollY);
        } else if (browserSelection != null) {
            browserSelection.requestFocus();
        } else {
            duration.requestFocus();
        }
        playbackReturnFocus = null;
    }

    private void positionDock() {
        if (player == null || fullscreen || preview.getWidth() == 0) return;
        Rect frame = new Rect(preview.getPaddingLeft(), preview.getPaddingTop(),
                preview.getWidth() - preview.getPaddingRight(), preview.getHeight() - preview.getPaddingBottom());
        screen.offsetDescendantRectToMyCoords(preview, frame);
        FrameLayout.LayoutParams dock = new FrameLayout.LayoutParams(frame.width(), frame.height(),
                Gravity.TOP | Gravity.LEFT);
        dock.leftMargin = frame.left;
        dock.topMargin = frame.top;
        player.setLayoutParams(dock);
    }

    private void stopPlayer() {
        if (player == null) return;
        player.release();
        if (player.getParent() instanceof ViewGroup) ((ViewGroup) player.getParent()).removeView(player);
        player = null;
        fullscreen = false;
        setPreviewAvailable(false);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (player != null && player.handleKey(event)) return true;
        if (!fullscreen && event.getAction() == KeyEvent.ACTION_DOWN) {
            boolean fromRows = rows.hasFocus() || pageAction.hasFocus();
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT && fromRows) {
                if (query == null && remove.isShown()) return remove.requestFocus();
                if (query != null) return (preview.isEnabled() ? preview : duration).requestFocus();
            }
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT && !fromRows && browserSelection != null) {
                return browserSelection.requestFocus();
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public void onBackPressed() {
        if (fullscreen) {
            if (!player.dismissOverlay()) dockPlayer();
        } else if (query != null) {
            showHome(origin);
        } else {
            super.onBackPressed();
        }
    }

    @Override protected void onStart() {
        super.onStart();
        if (player != null) player.resume();
    }

    @Override protected void onStop() {
        if (player != null) player.suspend();
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("query", query);
        state.putString("origin", origin);
        state.putInt("row", focusIndex);
        state.putInt("duration", filters.duration);
        state.putInt("date", filters.date);
        state.putInt("priority", filters.priority);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        query = null;
        cancelRequest();
        if (browserDialog != null) browserDialog.dismiss();
        stopPlayer();
        super.onDestroy();
    }
}
