package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.Drawable;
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
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.SignInService;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TimeZone;
import java.util.Set;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.Disposable;
import io.reactivex.schedulers.Schedulers;

import static com.liskovsoft.smartyoutubetv2.tv.ui.ondemand.DemandStyle.*;

public final class OnDemandActivity extends Activity {
    private static final String TAG = "OnDemandActivity";
    private static final int PAGE_TIMEOUT_SECONDS = 25;
    private static final Pattern CHANNEL_WORD_START = Pattern.compile("(?<![\\p{L}\\p{N}'’])\\p{N}*\\p{L}");
    private static final String[] TRAILER_SEARCHES = {
            "official movie trailer", "new movie trailers", "classic movie trailer", "international movie trailer"
    };
    private final Random random = new Random();
    private final Set<String> recentDiscoveryIds = new LinkedHashSet<>();
    private List<Video> randomQueue;
    private TvSource tvSource;
    private final Map<String, LibraryItem> localLibrary = new LinkedHashMap<>();
    private final Map<String, LibraryItem> tvLibrary = new LinkedHashMap<>();
    private final Set<String> hiddenLibrary = new HashSet<>();
    private final Map<String, LibraryItem> accountChannels = new LinkedHashMap<>();
    private boolean accountChannelsLoaded;
    private String collectionSearch;
    private View collectionSearchRow;
    private TextView addToTv;

    private static final class LibraryItem {
        final boolean channel;
        final MediaItem item;
        final String tvName;

        LibraryItem(boolean channel, MediaItem item) {
            this(channel, item, null);
        }

        LibraryItem(boolean channel, MediaItem item, String tvName) {
            this.channel = channel;
            this.item = item;
            this.tvName = tvName;
        }

        String key() {
            String id = channel ? item.getChannelId() : item.getPlaylistId();
            if (TextUtils.isEmpty(id)) id = item.getReloadPageKey();
            if (TextUtils.isEmpty(id) && !channel) id = item.getChannelId();
            return TextUtils.isEmpty(id) ? null : (channel ? "channel:" : "playlist:") + id;
        }
    }

    private static final class TvSource {
        final String term;
        final LibraryItem collection;
        final ArrayDeque<MediaGroup> pages = new ArrayDeque<>();
        final Set<String> pageKeys = new HashSet<>();
        boolean started;

        TvSource(String term, LibraryItem collection) {
            this.term = term;
            this.collection = collection;
        }
    }
    private Disposable randomPageRequest;
    private final List<Video> welcomeQueue = new ArrayList<>();
    private Disposable welcomeRequest;
    private View previewLogo;
    private DemandPlayer welcomePlayer;
    private boolean welcomeEnabled;
    private boolean active;
    private final Runnable retryWelcome = () -> {
        if (!welcomeEnabled || !active) return;
        loadWelcomePage();
    };
    private boolean choosingRandom;

    private enum Section { HOME, RANDOM, SEARCH, RECOMMENDED, CHANNELS, PLAYLISTS, CHANNEL, PLAYLIST }

    private Section section = Section.HOME;
    private BrowseSnapshot parentPage;
    private MediaItem collectionItem;
    private String channelId;
    private String channelVideoId;
    private boolean oldestFirst;
    private final List<MediaItem> collections = new ArrayList<>();
    private final Collator channelNames = Collator.getInstance();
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
    private TextView channelChip;
    private TextView status;
    private TextView retryAction;
    private LinearLayout searchHeader;
    private TextView searchTerm;
    private ImageView filterButton;
    private TextView sort;
    private ImageView profile;
    private View homeSearch;
    private View homeRecommended;
    private View homeChannels;
    private View homePlaylists;
    private View homeRandom;
    private Disposable signInRequest;
    private Dialog browserDialog;

    private Disposable request;
    private String query;
    private String origin;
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
        channelNames.setStrength(Collator.PRIMARY);
        try {
            JSONArray entries = new JSONArray(preferences.getString("searches", "[]"));
            for (int i = 0; i < entries.length(); i++) saved.add(entries.getString(i));
        } catch (JSONException error) {
            Log.w(TAG, "Could not read saved searches", error);
        }
        readLibrary("local_library", localLibrary);
        readLibrary("tv_library", tvLibrary);
        hiddenLibrary.addAll(preferences.getStringSet("hidden_library", Collections.emptySet()));
        buildBrowser();
        showHome();
        updateProfile();
        showHomePreview();
        if (state != null && state.getString("query") != null) {
            filters.duration = state.getInt("duration");
            filters.date = state.getInt("date");
            filters.priority = state.getInt("priority");
            filters.year = state.getInt("year");
            search(state.getString("query"), state.getString("origin"), state.getInt("row"));
        }
    }

    private void readLibrary(String preference, Map<String, LibraryItem> library) {
        try {
            JSONArray entries = new JSONArray(preferences.getString(preference, "[]"));
            for (int i = 0; i < entries.length(); i++) {
                JSONObject entry = entries.getJSONObject(i);
                boolean channel = entry.getBoolean("channel");
                Video video = new Video();
                video.itemType = channel ? MediaItem.TYPE_CHANNEL : MediaItem.TYPE_PLAYLIST;
                video.title = entry.getString("title");
                video.channelId = entry.optString("channelId", null);
                video.playlistId = entry.optString("playlistId", null);
                video.cardImageUrl = entry.optString("image", null);
                video.reloadPageKey = entry.optString("reload", null);
                video.playlistParams = entry.optString("params", null);
                LibraryItem item = new LibraryItem(channel, video.toMediaItem(), entry.optString("tvName", null));
                if (item.key() != null) library.put(item.key(), item);
            }
        } catch (JSONException error) {
            Log.w(TAG, "Could not read saved library items", error);
        }
    }

    private void saveLibrary(String preference, Map<String, LibraryItem> library) {
        JSONArray entries = new JSONArray();
        try {
            for (LibraryItem entry : library.values()) {
                MediaItem item = entry.item;
                entries.put(new JSONObject().put("channel", entry.channel).put("title", item.getTitle())
                        .put("channelId", item.getChannelId()).put("playlistId", item.getPlaylistId())
                        .put("image", item.getCardImageUrl()).put("reload", item.getReloadPageKey())
                        .put("params", item.getParams()).put("tvName", entry.tvName));
            }
            preferences.edit().putString(preference, entries.toString())
                    .putStringSet("hidden_library", new HashSet<>(hiddenLibrary)).apply();
        } catch (JSONException error) {
            Log.w(TAG, "Could not save library items", error);
        }
    }

    private void buildBrowser() {
        screen = new FrameLayout(this);
        screen.setBackgroundColor(DARK);
        browser = column(this);
        browser.setPadding(dp(this, 22), dp(this, 22), dp(this, 22), dp(this, 24));
        screen.addView(browser, new FrameLayout.LayoutParams(-1, -1));
        setContentView(screen);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = text(this, "YouTube", 34, WHITE);
        brand.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        LinearLayout branding = new LinearLayout(this);
        branding.setGravity(Gravity.CENTER_VERTICAL);
        brand.setIncludeFontPadding(false);
        branding.addView(brand);
        TextView product = text(this, "ON DEMAND", 15, YELLOW);
        product.setIncludeFontPadding(false);
        product.setLetterSpacing(0.15f);
        LinearLayout.LayoutParams productPlacement = new LinearLayout.LayoutParams(-2, -2);
        productPlacement.setMarginStart(dp(this, 10));
        branding.addView(product, productPlacement);
        profile = new ImageView(this);
        profile.setScaleType(ImageView.ScaleType.CENTER_CROP);
        profile.setClipToOutline(true);
        int profileInset = dp(this, 7);
        profile.setPadding(profileInset, profileInset, profileInset, profileInset);
        focusSurface(profile, true);
        profile.setOnClickListener(view -> openProfile());
        LinearLayout.LayoutParams profileSize = new LinearLayout.LayoutParams(dp(this, 45), dp(this, 45));
        profileSize.setMarginEnd(dp(this, 12));
        header.addView(profile, profileSize);
        header.addView(branding);
        header.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm a");
        clock.setFormat24Hour("HH:mm");
        clock.setTextSize(22);
        clock.setTextColor(WHITE);
        header.addView(clock);
        browser.addView(header, new LinearLayout.LayoutParams(-1, dp(this, 58)));
        View line = new View(this);
        line.setBackgroundColor(BORDER);
        browser.addView(line, new LinearLayout.LayoutParams(-1, dp(this, 2)));

        int columnGap = dp(this, 14);
        int resultsTop = dp(this, 8);
        LinearLayout left = column(this);
        LinearLayout right = column(this);
        LinearLayout columns = new LinearLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                int previewWidth = Math.max(0, MeasureSpec.getSize(width) - columnGap) / 2;
                int centeredTop = (MeasureSpec.getSize(height) - previewWidth * 9 / 16) / 2;
                int top = Math.max(columnGap, centeredTop);
                int leftTop = section == Section.HOME ? top : resultsTop;
                if (left.getPaddingTop() != leftTop) left.setPadding(0, leftTop, 0, 0);
                if (right.getPaddingTop() != top) right.setPadding(0, top, 0, 0);
                super.onMeasure(width, height);
            }
        };
        browser.addView(columns, new LinearLayout.LayoutParams(-1, 0, 1));
        columns.addView(left, new LinearLayout.LayoutParams(0, -1, 1));
        columns.addView(new View(this), new LinearLayout.LayoutParams(columnGap, 0));
        heading = text(this, "", 24, WHITE);
        heading.setSingleLine(true);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setPadding(0, 0, 0, dp(this, 8));
        left.addView(heading);

        channelChip = action(this, "", () -> {});
        channelChip.setSingleLine(true);
        channelChip.setEllipsize(TextUtils.TruncateAt.END);
        channelChip.setOnClickListener(null);
        channelChip.setClickable(false);
        channelChip.setOnLongClickListener(view -> {
            toggleCurrentChannel();
            return true;
        });
        LinearLayout.LayoutParams chipSlot = new LinearLayout.LayoutParams(-2, -2);
        chipSlot.bottomMargin = dp(this, 8);
        left.addView(channelChip, chipSlot);
        channelChip.setVisibility(View.GONE);

        searchHeader = new LinearLayout(this);
        searchHeader.setGravity(Gravity.CENTER_VERTICAL);
        searchHeader.setPadding(0, 0, 0, dp(this, 8));
        left.addView(searchHeader, new LinearLayout.LayoutParams(-1, -2));
        searchTerm = action(this, "", () -> openSearch(query));
        searchTerm.setOnLongClickListener(view -> {
            toggleSavedSearch();
            return true;
        });
        searchTerm.setSingleLine(true);
        searchTerm.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout termSlot = new FrameLayout(this);
        searchHeader.addView(termSlot, new LinearLayout.LayoutParams(0, -2, 1));
        termSlot.addView(searchTerm, new FrameLayout.LayoutParams(-2, -2));
        searchTerm.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        filterButton = new ImageView(this);
        filterButton.setImageResource(R.drawable.ondemand_filter);
        filterButton.setContentDescription("Search filters");
        int filterInset = dp(this, 10);
        filterButton.setPadding(filterInset, filterInset, filterInset, filterInset);
        filterButton.setScaleType(ImageView.ScaleType.FIT_CENTER);
        focusSurface(filterButton, false);
        filterButton.setOnClickListener(view -> showSearchFilters());
        LinearLayout.LayoutParams filterSize = new LinearLayout.LayoutParams(dp(this, 42), dp(this, 42));
        filterSize.setMarginStart(dp(this, 8));
        searchHeader.addView(filterButton, filterSize);
        searchHeader.setVisibility(View.GONE);

        scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        left.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        rows = column(this);
        scroll.addView(rows);
        retryAction = action(this, "Retry", this::loadMore);
        retryAction.setVisibility(View.GONE);
        left.addView(retryAction);
        status = text(this, "", 16, MUTED);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        left.addView(status);

        columns.addView(right, new LinearLayout.LayoutParams(0, -1, 1));
        preview = new FrameLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                int previewHeight = MeasureSpec.getSize(width) * 9 / 16;
                if (MeasureSpec.getMode(height) == MeasureSpec.AT_MOST) {
                    previewHeight = Math.min(previewHeight, MeasureSpec.getSize(height));
                }
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(previewHeight, MeasureSpec.EXACTLY));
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
                oldLeft, oldTop, oldRight, oldBottom) -> {
            positionDock();
            sizeHomeOptions();
        });
        scroll.addOnLayoutChangeListener((view, leftEdge, topEdge, rightEdge, bottomEdge,
                oldLeft, oldTop, oldRight, oldBottom) -> sizeHomeOptions());
        right.addView(preview, new LinearLayout.LayoutParams(-1, -2));
        ScrollView sideScroll = new ScrollView(this);
        sideScroll.setFocusable(false);
        sideScroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        right.addView(sideScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout sideActions = column(this);
        sideScroll.addView(sideActions);

        addToTv = addSideAction(sideActions, this::addCurrentCollectionToTv);
        sort = addSideAction(sideActions, this::chooseSort);
    }

    private void sizeHomeOptions() {
        if (section != Section.HOME || homeRandom == null || preview.getHeight() == 0) return;
        int optionCount = rows.getChildCount();
        if (optionCount == 0) return;
        int availableHeight = Math.min(scroll.getHeight(), preview.getBottom() - scroll.getTop());
        int optionHeight = Math.max(dp(this, 42), availableHeight / optionCount - dp(this, 4));
        for (int i = 0; i < optionCount; i++) {
            View row = rows.getChildAt(i);
            if (row.getMinimumHeight() != optionHeight) row.setMinimumHeight(optionHeight);
        }
    }


    private TextView addSideAction(LinearLayout panel, Runnable click) {
        TextView button = action(this, "", click);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(this, 5);
        panel.addView(button, params);
        button.setVisibility(View.GONE);
        return button;
    }

    private void setPreviewAvailable(boolean available) {
        preview.setEnabled(available);
        preview.setFocusable(available);
        preview.setImportantForAccessibility(available ? View.IMPORTANT_FOR_ACCESSIBILITY_YES
                : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    private void showSearchFilters() {
        Dialog dialog = dialog(this);
        LinearLayout panel = dialogPanel(this, "Search Filters");
        int currentYear = SearchFilters.currentYear();
        String[] years = new String[currentYear - SearchFilters.FIRST_YEAR + 2];
        years[0] = "Any year";
        for (int i = 1; i < years.length; i++) years[i] = String.valueOf(currentYear - i + 1);

        String[] titles = {"Duration", "Upload Date", "Year", "Prioritize"};
        String[][] values = {SearchFilters.DURATIONS, SearchFilters.DATES, years, SearchFilters.PRIORITIES};
        int[] selected = {filters.duration, filters.date,
                filters.year == 0 ? 0 : currentYear - filters.year + 1, filters.priority};
        Choice[] updates = {value -> filters.duration = value, value -> {
            filters.date = value;
            if (value != 0) filters.year = 0;
        }, value -> {
            filters.year = value == 0 ? 0 : currentYear - value + 1;
            if (value != 0) filters.date = 0;
        }, value -> filters.priority = value};
        for (int i = 0; i < titles.length; i++) {
            final int category = i;
            TextView option = action(this, titles[i] + "  ·  " + values[i][selected[i]], () -> {
                dialog.dismiss();
                browserDialog = choices(this, titles[category], values[category], selected[category], value -> {
                    if (value != selected[category]) {
                        updates[category].select(value);
                        search(query, origin, -1);
                    }
                }, () -> {
                    browserDialog = null;
                    filterButton.requestFocus();
                }, 9);
            });
            option.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(-1, -2);
            slot.topMargin = dp(this, 9);
            panel.addView(option, slot);
        }
        showDialog(dialog, panel);
        panel.getChildAt(1).requestFocus();
    }

    private void showHome() {
        stopPlayer();
        cancelRequest();
        section = Section.HOME;
        collectionSearch = null;
        collectionSearchRow = null;
        parentPage = null;
        query = null;
        collections.clear();
        heading.setText("Home");
        status.setText("");
        retryAction.setVisibility(View.GONE);
        updateActions();
        clearRows();
        videoRows.clear();
        videos = new ArrayList<>();
        pages.clear();
        homeSearch = homeRow("Search", null, () -> openSearch(""));
        homeRecommended = homeRow("Recommended", null, this::showRecommended);
        homeChannels = homeRow("Streaming", null, () -> openLibrary(Section.CHANNELS));
        homePlaylists = homeRow("Playlists", null, () -> openLibrary(Section.PLAYLISTS));
        homeRandom = homeRow("YouTube TV", null, () -> showRandomMenu(null));
        homeSearch.requestFocus();
        scroll.post(this::sizeHomeOptions);
        if (active && !welcomeEnabled) showHomePreview();
    }

    private void showRecommended() {
        cancelRandom();
        stopPlayer();
        section = Section.RECOMMENDED;
        query = null;
        resetListing("Recommended", 0);
    }

    private void showRandomMenu(String selected) {
        cancelRequest();
        section = Section.RANDOM;
        query = null;
        heading.setText("YouTube TV");
        status.setText("");
        retryAction.setVisibility(View.GONE);
        updateActions();
        clearRows();
        scroll.scrollTo(0, 0);
        View target = null;
        List<String> stations = tvChannels();
        for (int number = 0; number < stations.size(); number++) {
            String term = stations.get(number);
            View row = homeRow(tvChannelLabel(number, term), term, () -> openTvChannel(term));
            if (Objects.equals(term, selected)) target = row;
        }
        if (target == null) target = rows.getChildAt(0);
        target.requestFocus();
    }

    private List<String> tvChannels() {
        List<String> stations = new ArrayList<>(saved);
        stations.addAll(tvLibrary.keySet());
        Collections.sort(stations, (first, second) -> channelNames.compare(tvChannelName(first), tvChannelName(second)));
        stations.add(0, null);
        return stations;
    }

    private String tvChannelLabel(int number, String term) {
        return number + " - " + tvChannelName(term);
    }

    private String tvChannelName(String term) {
        if (term == null) return "24/7 TV Channel";
        LibraryItem collection = tvLibrary.get(term);
        if (collection != null) return collection.tvName == null ? collection.item.getTitle() : collection.tvName;
        Matcher match = CHANNEL_WORD_START.matcher(term);
        StringBuffer title = new StringBuffer();
        while (match.find()) {
            match.appendReplacement(title, Matcher.quoteReplacement(match.group().toUpperCase(Locale.getDefault())));
        }
        return match.appendTail(title).toString();
    }

    private void showTvChannelPicker() {
        if (!fullscreen || tvSource == null || choosingRandom || browserDialog != null) return;
        final int background = 0xff06100b;
        final int phosphor = 0xff9affb0;
        final int muted = 0xff77b98b;
        final int line = 0xff39754b;
        List<String> stations = tvChannels();
        int tuned = stations.indexOf(tvSource.term);
        Dialog picker = dialog(this);
        LinearLayout panel = column(this);
        panel.setBackground(crtSurface(background, phosphor));
        int inset = dp(this, 14);
        panel.setPadding(inset, dp(this, 10), inset, dp(this, 10));

        TextView title = crtText("YOUTUBE TV  /  CHANNEL SELECT", 19, phosphor);
        panel.addView(title, new LinearLayout.LayoutParams(-1, -2));
        String currentChannel = tuned < 0 ? "ON AIR" : String.format(Locale.ROOT, "ON AIR  CH %02d", tuned);
        TextView now = crtText(currentChannel, 15, phosphor);
        now.setPadding(0, dp(this, 4), 0, dp(this, 8));
        panel.addView(now, new LinearLayout.LayoutParams(-1, -2));
        View topRule = new View(this);
        topRule.setBackgroundColor(line);
        panel.addView(topRule, new LinearLayout.LayoutParams(-1, dp(this, 1)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        scroll.setScrollbarFadingEnabled(false);
        LinearLayout listings = column(this);
        scroll.addView(listings, new ScrollView.LayoutParams(-1, -2));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));

        View bottomRule = new View(this);
        bottomRule.setBackgroundColor(line);
        panel.addView(bottomRule, new LinearLayout.LayoutParams(-1, dp(this, 1)));
        TextView remoteHint = crtText("OK Tune   ·   Hold OK Edit   ·   Back Close", 13, muted);
        remoteHint.setPadding(0, dp(this, 7), 0, 0);
        panel.addView(remoteHint, new LinearLayout.LayoutParams(-1, -2));

        View focus = null;
        for (int i = 0; i < stations.size(); i++) {
            String station = stations.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(this, 42));
            row.setPadding(dp(this, 8), dp(this, 5), dp(this, 12), dp(this, 5));
            StateListDrawable rowSurface = new StateListDrawable();
            rowSurface.addState(new int[]{android.R.attr.state_focused}, crtSurface(phosphor, phosphor));
            rowSurface.addState(new int[]{}, crtSurface(i % 2 == 0 ? background : 0xff101e14, 0));
            row.setBackground(rowSurface);
            row.setFocusable(true);

            TextView number = crtText(String.format(Locale.ROOT, "%02d", i), 17, phosphor);
            row.addView(number, new LinearLayout.LayoutParams(dp(this, 46), -2));
            TextView name = crtText(tvChannelName(station), 17, phosphor);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView onAir = crtText("ON AIR", 13, muted);
            onAir.setVisibility(i == tuned ? View.VISIBLE : View.GONE);
            LinearLayout.LayoutParams badgeSize = new LinearLayout.LayoutParams(-2, -2);
            badgeSize.setMarginStart(dp(this, 8));
            row.addView(onAir, badgeSize);
            row.setOnFocusChangeListener((view, focused) -> {
                number.setTextColor(focused ? background : phosphor);
                name.setTextColor(focused ? background : phosphor);
                onAir.setTextColor(focused ? background : muted);
            });
            row.setOnClickListener(view -> {
                picker.dismiss();
                if (tvSource != null && !Objects.equals(station, tvSource.term)) playRandom(station);
            });
            if (station != null) row.setOnLongClickListener(view -> {
                picker.dismiss();
                editTvChannel(station);
                return true;
            });
            listings.addView(row, new LinearLayout.LayoutParams(-1, -2));
            if (focus == null || i == tuned) focus = row;
        }

        int width = Math.min(Math.max(1, screen.getWidth() - dp(this, 32)), dp(this, 620));
        int maxHeight = Math.max(1, screen.getHeight() - dp(this, 24));
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = Math.min(panel.getMeasuredHeight(), maxHeight);
        showDialog(picker, panel);
        picker.getWindow().setLayout(width, height);
        View selected = focus;
        if (selected != null) {
            selected.requestFocus();
            scroll.post(() -> {
                if (picker.isShowing() && selected.hasFocus()) {
                    selected.requestRectangleOnScreen(new Rect(0, 0, selected.getWidth(), selected.getHeight()), true);
                }
            });
        }
    }

    private TextView crtText(String label, int size, int color) {
        TextView view = text(this, label, size, color);
        view.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        return view;
    }

    private GradientDrawable crtSurface(int fill, int border) {
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(fill);
        if (border != 0) surface.setStroke(dp(this, 1), border);
        return surface;
    }

    private View homeRow(String label, String term, Runnable click) {
        TextView row = action(this, label, click);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setTextSize(20);
        row.setOnFocusChangeListener((view, focused) -> {
            if (focused) browserSelection = row;
        });
        if (term != null) row.setOnLongClickListener(view -> {
            editTvChannel(term);
            return true;
        });
        appendRow(row);
        return row;
    }

    private void openSearch(String previousQuery) {
        cancelRandom();
        Dialog dialog = dialog(this);
        LinearLayout panel = dialogPanel(this, "Search YouTube");
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setTextSize(22);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setHint("Enter a search term");
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setText(previousQuery);
        input.setSelection(input.length());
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
        showTextInput(dialog, panel, input);
    }

    private void editTvChannel(String station) {
        if (station == null) return;
        int[] action = {-1};
        browserDialog = choices(this, tvChannelName(station), new CharSequence[]{"Rename", "Delete", "Cancel"},
                0, choice -> action[0] = choice, () -> {
                    browserDialog = null;
                    if (action[0] == 0) renameTvChannel(station);
                    if (action[0] == 1) confirmRemoval(station);
                });
    }

    private void renameTvChannel(String original) {
        if (original == null) return;
        LibraryItem collection = tvLibrary.get(original);
        Dialog dialog = dialog(this);
        LinearLayout panel = dialogPanel(this, "Rename Channel");
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setTextSize(22);
        input.setTextColor(WHITE);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setText(tvChannelName(original));
        input.selectAll();
        panel.addView(input);
        Runnable rename = () -> {
            String term = input.getText().toString().trim().replaceAll("\\s+", " ");
            if (term.isEmpty()) {
                input.setError("Enter a channel name");
                return;
            }
            if (collection == null && !original.replaceAll("\\s+", " ").equalsIgnoreCase(term) && isSaved(term)) {
                input.setError("A channel with that name already exists");
                return;
            }
            if (collection != null) {
                tvLibrary.put(original, new LibraryItem(collection.channel, collection.item, term));
                saveLibrary("tv_library", tvLibrary);
                dialog.dismiss();
                if (!fullscreen) showRandomMenu(original);
                return;
            }
            int index = saved.indexOf(original);
            if (index < 0) {
                dialog.dismiss();
                return;
            }
            saved.set(index, term);
            persistSaved();
            dialog.dismiss();
            if (fullscreen) {
                if (tvSource != null && Objects.equals(tvSource.term, original) && !Objects.equals(original, term)) {
                    playRandom(term);
                }
            } else {
                showRandomMenu(term);
            }
        };
        input.setOnEditorActionListener((view, id, event) -> {
            if (id == EditorInfo.IME_ACTION_DONE) {
                rename.run();
                return true;
            }
            if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER) {
                if (event.getAction() == KeyEvent.ACTION_UP) rename.run();
                return true;
            }
            return false;
        });
        panel.addView(action(this, "Save Name", rename));
        showTextInput(dialog, panel, input);
    }

    private void showTextInput(Dialog dialog, LinearLayout panel, EditText input) {
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        showDialog(dialog, panel);
        input.requestFocus();
        input.post(() -> {
            if (dialog.isShowing()) {
                InputMethodManager keyboard = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (keyboard != null) keyboard.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private void confirmRemoval(String term) {
        if (term == null) return;
        Dialog dialog = dialog(this);
        boolean collection = tvLibrary.containsKey(term);
        LinearLayout panel = dialogPanel(this, "Remove “" + tvChannelName(term) + "”?");
        TextView cancel = action(this, "Cancel", dialog::dismiss);
        panel.addView(cancel);
        panel.addView(action(this, collection ? "Remove from YouTube TV" : "Remove Saved Search", () -> {
            if (collection) {
                tvLibrary.remove(term);
                saveLibrary("tv_library", tvLibrary);
            } else {
                saved.remove(term);
                persistSaved();
            }
            dialog.dismiss();
            if (fullscreen) {
                if (tvSource != null && Objects.equals(tvSource.term, term)) playRandom(null);
            } else {
                showRandomMenu(null);
            }
        }));
        showDialog(dialog, panel);
        cancel.requestFocus();
    }

    private void showDialog(Dialog dialog, LinearLayout panel) {
        browserDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (browserDialog == dialog) browserDialog = null;
        });
        dialog.setContentView(panel);
        dialog.show();
        dialog.getWindow().setLayout(dp(this, 440), -2);
    }

    private boolean isSaved(String term) {
        return savedSearchIndex(term) >= 0;
    }

    private int savedSearchIndex(String term) {
        if (term == null) return -1;
        String normalized = term.replaceAll("\\s+", " ");
        for (int i = 0; i < saved.size(); i++) {
            if (saved.get(i).replaceAll("\\s+", " ").equalsIgnoreCase(normalized)) return i;
        }
        return -1;
    }

    private void toggleSavedSearch() {
        if (query == null || browserDialog != null) return;
        int index = savedSearchIndex(query);
        boolean added = index < 0;
        if (added) saved.add(query);
        else saved.remove(index);
        persistSaved();

        showTransientConfirmation(added ? "Added to YouTube TV" : "Deleted from YouTube TV");
    }

    private void showTransientConfirmation(String message) {
        Dialog confirmation = dialog(this);
        LinearLayout panel = dialogPanel(this, message);
        showDialog(confirmation, panel);
        screen.postDelayed(() -> {
            if (confirmation.isShowing()) confirmation.dismiss();
        }, 1500);
    }

    private void persistSaved() {
        preferences.edit().putString("searches", new JSONArray(saved).toString()).apply();
    }

    private void newSearch(String term, String source) {
        filters.duration = filters.date = filters.priority = filters.year = 0;
        search(term, source, 0);
    }

    private void search(String term, String source, int initialSelection) {
        if (section != Section.SEARCH || !term.equals(query)) stopPlayer();
        section = Section.SEARCH;
        query = term;
        origin = source;
        resetListing(term, initialSelection);
    }

    private void resetListing(String title, int initialSelection) {
        cancelRequest();
        focusIndex = 0;
        restoreIndex = initialSelection;
        firstPage = true;
        failed = false;
        autoPageBudget = 3;
        videos = new ArrayList<>();
        collections.clear();
        videoRows.clear();
        seenVideos.clear();
        knownPages.clear();
        pages.clear();
        clearRows();
        scroll.scrollTo(0, 0);
        heading.setText(title);
        updateActions();
        collectionSearchRow = null;
        if (isCollectionList() && collectionSearch == null) addCollectionSearchRow();
        if (collectionSearchRow != null) collectionSearchRow.requestFocus();
        else if (initialSelection >= 0) firstSideAction().requestFocus();
        loadPage();
    }

    private SignInService accountService() {
        return YouTubeServiceManager.instance().getSignInService();
    }

    private void updateProfile() {
        Account account = accountService().getSelectedAccount();
        profile.setContentDescription(account == null ? "Sign in to YouTube" : "YouTube profile: " + account.getName());
        Glide.with(this).load(account == null ? null : account.getAvatarImageUrl()).circleCrop().dontAnimate()
                .placeholder(R.drawable.ondemand_profile).error(R.drawable.ondemand_profile).into(profile);
    }

    private void openProfile() {
        cancelRandom();
        List<Account> accounts = accountService().getAccounts();
        if (accounts == null || accounts.isEmpty()) {
            beginSignIn();
            return;
        }
        List<Account> available = new ArrayList<>(accounts);
        boolean signed = accountService().isSigned();
        CharSequence[] labels = new CharSequence[available.size() + (signed ? 2 : 1)];
        int selected = -1;
        for (int i = 0; i < available.size(); i++) {
            Account account = available.get(i);
            labels[i] = TextUtils.isEmpty(account.getName()) ? "YouTube account" : account.getName();
            if (account.isSelected()) selected = i;
        }
        labels[available.size()] = "Add YouTube account";
        if (signed) labels[available.size() + 1] = "Sign out";
        browserDialog = choices(this, "YouTube profile", labels, selected, index -> {
            if (index == available.size()) {
                profile.post(this::beginSignIn);
            } else {
                Account next = index < available.size() ? available.get(index) : null;
                if (next == null || !next.isSelected()) {
                    accountService().selectAccount(next);
                    accountChanged();
                }
            }
        }, () -> {
            browserDialog = null;
            profile.requestFocus();
        });
    }

    private void beginSignIn() {
        Dialog dialog = dialog(this);
        LinearLayout panel = dialogPanel(this, "Sign in to YouTube");
        LinearLayout signInDetails = new LinearLayout(this);
        signInDetails.setGravity(Gravity.CENTER_VERTICAL);
        ImageView qr = new ImageView(this);
        qr.setContentDescription("Scan to sign in to YouTube");
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qr.setVisibility(View.GONE);
        LinearLayout.LayoutParams qrSize = new LinearLayout.LayoutParams(dp(this, 158), dp(this, 158));
        qrSize.setMarginEnd(dp(this, 14));
        signInDetails.addView(qr, qrSize);

        LinearLayout signInCopy = column(this);
        TextView instructions = text(this, "Requesting a sign-in code…", 18, WHITE);
        TextView code = text(this, "", 32, YELLOW);
        code.setGravity(Gravity.CENTER);
        signInCopy.addView(instructions);
        signInCopy.addView(code);
        signInDetails.addView(signInCopy, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(signInDetails, new LinearLayout.LayoutParams(-1, -2));
        TextView cancel = action(this, "Cancel", dialog::dismiss);
        panel.addView(cancel);
        showDialog(dialog, panel);
        dialog.setOnDismissListener(ignored -> {
            if (signInRequest != null) signInRequest.dispose();
            signInRequest = null;
            browserDialog = null;
            profile.requestFocus();
        });
        cancel.requestFocus();
        signInRequest = accountService().signInObserve()
                .timeout(10, TimeUnit.MINUTES)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(value -> {
                    boolean hasQr = SignInQr.show(qr, value);
                    qr.setVisibility(hasQr ? View.VISIBLE : View.GONE);
                    instructions.setText(hasQr
                            ? "Scan with your phone to sign in, or enter this code at yt.be/activate."
                            : "On your phone or computer, open yt.be/activate and enter this code.");
                    code.setText(value);
                }, error -> {
                    Log.w(TAG, "YouTube device sign-in failed");
                    qr.setVisibility(View.GONE);
                    code.setText("");
                    instructions.setText("Couldn’t sign in. Close this screen and try again.");
                    cancel.setText("Close");
                }, () -> {
                    if (!accountService().isSigned()) {
                        qr.setVisibility(View.GONE);
                        code.setText("");
                        instructions.setText("No YouTube account was selected.");
                        cancel.setText("Close");
                        return;
                    }
                    dialog.dismiss();
                    accountChanged();
                });
    }

    private void accountChanged() {
        accountChannels.clear();
        accountChannelsLoaded = false;
        updateProfile();
        showHome();
        profile.requestFocus();
    }

    private boolean isCollectionList() {
        return section == Section.CHANNELS || section == Section.PLAYLISTS;
    }

    private String itemLabel() {
        if (section == Section.CHANNELS) return "channels";
        if (section == Section.PLAYLISTS) return "playlists";
        return "videos";
    }

    private View firstSideAction() {
        if (section == Section.SEARCH) return filterButton;
        if (addToTv.isShown()) return addToTv;
        if (section == Section.CHANNEL) return sort;
        return profile;
    }

    private void updateActions() {
        boolean searching = section == Section.SEARCH;
        boolean channelPage = section == Section.CHANNEL;
        heading.setVisibility(searching || channelPage || section == Section.HOME ? View.GONE : View.VISIBLE);
        channelChip.setVisibility(channelPage ? View.VISIBLE : View.GONE);
        if (channelPage) channelChip.setText(heading.getText());
        searchHeader.setVisibility(searching ? View.VISIBLE : View.GONE);
        if (searching) searchTerm.setText(query);
        sort.setVisibility(section == Section.CHANNEL ? View.VISIBLE : View.GONE);
        LibraryItem collection = currentLibraryItem();
        addToTv.setVisibility(collection != null ? View.VISIBLE : View.GONE);
        if (collection != null) {
            addToTv.setText(tvLibrary.containsKey(collection.key()) ? "Added to YouTube TV"
                    : collection.channel ? "Add Channel to YouTube TV" : "Add Playlist to YouTube TV");
        }
        sort.setText(oldestFirst ? "Sort  ·  Old" : "Sort  ·  New");
    }

    private void openLibrary(Section destination) {
        cancelRandom();
        section = destination;
        query = null;
        collectionSearch = null;
        resetListing(destination == Section.CHANNELS ? "Streaming" : "Playlists", -1);
    }

    private LibraryItem currentLibraryItem() {
        if ((section != Section.CHANNEL && section != Section.PLAYLIST) || collectionItem == null) return null;
        LibraryItem entry = new LibraryItem(section == Section.CHANNEL, collectionItem);
        return entry.key() == null ? null : entry;
    }

    private void addCurrentCollectionToTv() {
        LibraryItem entry = currentLibraryItem();
        if (entry == null || tvLibrary.containsKey(entry.key())) return;
        tvLibrary.put(entry.key(), entry);
        saveLibrary("tv_library", tvLibrary);
        updateActions();
    }

    private void addCollectionSearchRow() {
        boolean channels = section == Section.CHANNELS;
        TextView search = action(this, channels ? "Search Channels" : "Search Playlists", this::showCollectionSearch);
        search.setTextSize(20);
        search.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        search.setOnFocusChangeListener((view, focused) -> {
            if (focused) browserSelection = view;
        });
        collectionSearchRow = search;
        appendRow(search);
    }

    private void showCollectionSearch() {
        String kind = section == Section.CHANNELS ? "Channels" : "Playlists";
        Dialog search = dialog(this);
        LinearLayout panel = dialogPanel(this, "Search " + kind);
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setTextColor(WHITE);
        input.setTextSize(22);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        panel.addView(input);
        Runnable submit = () -> {
            String term = input.getText().toString().trim();
            if (term.isEmpty()) return;
            search.dismiss();
            collectionSearch = term;
            resetListing(kind + "  ·  " + term, 0);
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
        showTextInput(search, panel, input);
    }

    private void addLibrarySearchResult(LibraryItem entry) {
        if (!entry.channel || !accountService().isSigned() || accountChannelsLoaded || isAlreadyInLibrary(entry)) {
            editLibrary(entry, true);
            return;
        }
        if (browserDialog != null) return;
        Dialog check = dialog(this);
        LinearLayout panel = dialogPanel(this, "Checking your channels…");
        panel.addView(action(this, "Cancel", check::dismiss));
        showDialog(check, panel);
        ContentService service = YouTubeServiceManager.instance().getContentService();
        Disposable lookup = onScreen(service.getSubscribedChannelsByNameObserve()).take(1)
                .subscribe(this::rememberAccountChannels, error -> {
                    if (!check.isShowing()) return;
                    check.dismiss();
                    screen.post(() -> browserDialog = choices(this, "Couldn’t check your channels",
                            new CharSequence[]{"Close"}, 0, ignored -> {}, () -> browserDialog = null));
                }, () -> {
                    accountChannelsLoaded = true;
                    if (!check.isShowing()) return;
                    check.dismiss();
                    screen.post(() -> editLibrary(entry, true));
                });
        check.setOnDismissListener(ignored -> {
            browserDialog = null;
            lookup.dispose();
        });
    }

    private void rememberAccountChannels(MediaGroup group) {
        List<MediaItem> items = group.getMediaItems();
        if (items == null) return;
        for (MediaItem item : items) {
            if (item == null) continue;
            LibraryItem entry = new LibraryItem(true, item);
            if (entry.key() != null) accountChannels.put(entry.key(), entry);
        }
    }

    private void editLibrary(LibraryItem entry, boolean add) {
        String kind = entry.channel ? "channel" : "playlist";
        if (add && isAlreadyInLibrary(entry)) {
            browserDialog = choices(this, "You already have this " + kind + " added",
                    new CharSequence[]{"OK"}, 0, ignored -> {}, () -> browserDialog = null);
            return;
        }
        String button = add ? "Add" : "Remove";
        Dialog confirm = dialog(this);
        LinearLayout panel = dialogPanel(this, button + " “" + entry.item.getTitle() + "”?");
        TextView cancel = action(this, "Cancel", confirm::dismiss);
        panel.addView(cancel);
        panel.addView(action(this, button + " " + kind, () -> {
            setInLibrary(entry, add);
            confirm.dismiss();
            openLibrary(entry.channel ? Section.CHANNELS : Section.PLAYLISTS);
        }));
        showDialog(confirm, panel);
        cancel.requestFocus();
    }

    private void setInLibrary(LibraryItem entry, boolean add) {
        String key = entry.key();
        if (add) {
            localLibrary.put(key, entry);
            hiddenLibrary.remove(key);
        } else {
            localLibrary.remove(key);
            hiddenLibrary.add(key);
        }
        saveLibrary("local_library", localLibrary);
    }

    private void toggleCurrentChannel() {
        if (section != Section.CHANNEL || browserDialog != null) return;
        LibraryItem entry;
        if (collectionItem != null && collectionItem.getType() == MediaItem.TYPE_CHANNEL) {
            entry = new LibraryItem(true, collectionItem);
        } else if (!TextUtils.isEmpty(channelId)) {
            Video channel = new Video();
            channel.itemType = MediaItem.TYPE_CHANNEL;
            channel.title = heading.getText().toString();
            channel.channelId = channelId;
            entry = new LibraryItem(true, channel.toMediaItem());
        } else {
            showTransientConfirmation("Channel unavailable");
            return;
        }
        if (entry.key() == null) {
            showTransientConfirmation("Channel unavailable");
            return;
        }
        boolean add = !isAlreadyInLibrary(entry);
        setInLibrary(entry, add);
        showTransientConfirmation(add ? "Channel Added" : "Channel Deleted");
    }

    private boolean isAlreadyInLibrary(LibraryItem entry) {
        String key = entry.key();
        if (localLibrary.containsKey(key)) return true;
        if (!entry.channel || hiddenLibrary.contains(key)) return false;
        if (accountChannels.containsKey(key)) return true;
        // Some subscription rows have a browse token in place of a channel ID.
        String image = channelArtworkKey(entry.item);
        for (LibraryItem existing : accountChannels.values()) {
            if (!hiddenLibrary.contains(existing.key()) && TextUtils.isEmpty(existing.item.getChannelId())
                    && !TextUtils.isEmpty(image) && image.equals(channelArtworkKey(existing.item))
                    && entry.item.getTitle().equalsIgnoreCase(existing.item.getTitle())) return true;
        }
        return false;
    }

    private String channelArtworkKey(MediaItem item) {
        String artwork = item.getCardImageUrl();
        return artwork == null ? null : artwork.split("[=?]", 2)[0];
    }

    private void openChannel(String id, MediaItem item, String videoId, String name) {
        parentPage = new BrowseSnapshot();
        stopPlayer();
        section = Section.CHANNEL;
        channelId = id;
        collectionItem = item;
        channelVideoId = videoId;
        oldestFirst = false;
        resetListing(TextUtils.isEmpty(name) ? "Channel Videos" : name, 0);
    }

    private void openPlaylist(MediaItem item) {
        parentPage = new BrowseSnapshot();
        stopPlayer();
        section = Section.PLAYLIST;
        collectionItem = item;
        resetListing(item.getTitle(), 0);
    }

    private void chooseSort() {
        int current = oldestFirst ? 1 : 0;
        browserDialog = choices(this, "Sort Channel Videos", new CharSequence[]{"New", "Old"}, current, index -> {
            if (index != current) {
                oldestFirst = index == 1;
                resetListing(heading.getText().toString(), -1);
            }
        }, () -> {
            browserDialog = null;
            sort.requestFocus();
        });
    }

    private Observable<MediaGroup> firstGroups(ContentService service) {
        switch (section) {
            case RECOMMENDED:
                return service.getHomeObserve().flatMapIterable(groups -> groups);
            case SEARCH:
                return service.getSearchObserve(filters.searchQuery(query), filters.searchOptions()).flatMapIterable(groups -> groups);
            case CHANNELS:
            case PLAYLISTS:
                boolean channels = section == Section.CHANNELS;
                if (collectionSearch != null) {
                    return service.getSearchObserve(collectionSearch, channels ? SearchOptions.TYPE_CHANNEL
                            : SearchOptions.TYPE_PLAYLIST).flatMapIterable(groups -> groups);
                }
                if (!accountService().isSigned()) return Observable.empty();
                return channels ? service.getSubscribedChannelsByNameObserve() : service.getPlaylistsObserve();
            case PLAYLIST:
                return playlistVideos(service, collectionItem);
            case CHANNEL:
                return channelUploads(service);
            default:
                return Observable.empty();
        }
    }

    private Observable<MediaGroup> playlistVideos(ContentService service, MediaItem playlist) {
        if (!TextUtils.isEmpty(playlist.getReloadPageKey())) return service.getGroupObserve(playlist);
        if (!TextUtils.isEmpty(playlist.getChannelId())) {
            return service.getChannelObserve(playlist).flatMapIterable(groups -> groups);
        }
        String id = playlist.getPlaylistId();
        if (TextUtils.isEmpty(id)) return Observable.empty();
        return service.getChannelObserve(id.startsWith("VL") ? id : "VL" + id).flatMapIterable(groups -> groups);
    }

    private Observable<MediaGroup> channelUploads(ContentService service) {
        String id = channelId;
        String sourceVideo = channelVideoId;
        MediaItem item = collectionItem;
        // SmartTube's TV subscription tabs use a reload token in place of a channel ID.
        boolean hasReloadToken = item != null && !TextUtils.isEmpty(item.getReloadPageKey());
        if (!oldestFirst && item != null && (hasReloadToken || !TextUtils.isEmpty(id))) {
            Observable<MediaGroup> uploads = service.getGroupObserve(item);
            return TextUtils.isEmpty(id) ? uploads
                    : uploads.switchIfEmpty(service.getChannelObserve(id)
                            .flatMapIterable(OnDemandActivity::uploadGroups));
        }

        Observable<String> channel;
        if (!TextUtils.isEmpty(id)) {
            channel = Observable.just(id);
        } else if (!TextUtils.isEmpty(sourceVideo)) {
            channel = channelIdForVideo(sourceVideo);
        } else if (hasReloadToken) {
            channel = service.getGroupObserve(item).flatMap(group -> {
                String groupChannel = channelIdFromGroup(group);
                if (groupChannel != null) return Observable.just(groupChannel);
                List<MediaItem> entries = group.getMediaItems();
                if (entries != null) {
                    for (MediaItem entry : entries) {
                        if (entry != null && !TextUtils.isEmpty(entry.getVideoId())) {
                            return channelIdForVideo(entry.getVideoId());
                        }
                    }
                }
                return Observable.empty();
            });
        } else {
            channel = Observable.empty();
        }

        if (oldestFirst) {
            return channel.switchIfEmpty(Observable.error(new SortUnavailable()))
                    .flatMap(value -> oldestUploads(service, value));
        }
        return channel.switchIfEmpty(Observable.error(new IllegalStateException("Channel unavailable")))
                .flatMap(value -> service.getChannelObserve(value).flatMapIterable(OnDemandActivity::uploadGroups));
    }

    private Observable<String> channelIdForVideo(String videoId) {
        return YouTubeServiceManager.instance().getMediaItemService().getMetadataObserve(videoId)
                .filter(metadata -> !TextUtils.isEmpty(metadata.getChannelId()))
                .map(metadata -> metadata.getChannelId());
    }

    private static String channelIdFromGroup(MediaGroup group) {
        List<MediaItem> items = group.getMediaItems();
        if (items != null) {
            for (MediaItem item : items) {
                if (item != null && !TextUtils.isEmpty(item.getVideoId()) && !TextUtils.isEmpty(item.getChannelId())) {
                    return item.getChannelId();
                }
            }
        }
        String id = group.getChannelId();
        return id != null && id.startsWith("UC") ? id : null;
    }

    private static List<MediaGroup> uploadGroups(List<MediaGroup> groups) {
        List<MediaGroup> fallback = new ArrayList<>();
        for (MediaGroup group : groups) {
            if (group == null) continue;
            String title = group.getTitle();
            if ("Videos".equalsIgnoreCase(title) || "Uploads".equalsIgnoreCase(title)) {
                return Collections.singletonList(group);
            }
            if (group.getType() == MediaGroup.TYPE_CHANNEL_UPLOADS) fallback.add(group);
        }
        return fallback;
    }

    private static final class SortUnavailable extends IllegalStateException {
        SortUnavailable() { super("Oldest sort unavailable"); }
    }

    private Observable<MediaGroup> oldestUploads(ContentService service, String id) {
        return service.getChannelSortingOptionsObserve(id).flatMap(groups -> {
            for (MediaGroup group : groups) {
                if (group != null && "oldest".equalsIgnoreCase(group.getTitle())
                        && !TextUtils.isEmpty(group.getNextPageKey())) return service.continueGroupObserve(group);
            }
            return Observable.<MediaGroup>error(new SortUnavailable());
        }).switchIfEmpty(Observable.error(new SortUnavailable()));
    }

    private void appendCollection(MediaItem item) {
        boolean channel = section == Section.CHANNELS;
        LibraryItem entry = new LibraryItem(channel, item);
        String id = entry.key();
        if (TextUtils.isEmpty(id) || TextUtils.isEmpty(item.getTitle())
                || (collectionSearch == null && hiddenLibrary.contains(id)) || !seenVideos.add(id)) return;
        int index = collections.size();
        if (channel) {
            while (index > 0 && channelNames.compare(collections.get(index - 1).getTitle(), item.getTitle()) > 0) index--;
        }
        collections.add(index, item);
        CharSequence details = channel ? null : collectionSearch == null ? item.getSecondTitle() : playlistSearchDetails(item);
        View row = mediaRow(item.getTitle(), details, item.getCardImageUrl(),
                channel, () -> {
                    if (collectionSearch != null) addLibrarySearchResult(entry);
                    else if (channel) openChannel(item.getChannelId(), item, null, item.getTitle());
                    else openPlaylist(item);
                });
        if (collectionSearch == null) row.setOnLongClickListener(view -> {
            editLibrary(entry, false);
            return true;
        });
        videoRows.add(index, row);
        insertRow(row, index + (collectionSearchRow == null ? 0 : 1));
    }

    private CharSequence playlistSearchDetails(MediaItem item) {
        String count = item.getBadgeText();
        CharSequence details = item.getSecondTitle();
        String author = item.getAuthor();
        if (TextUtils.isEmpty(count)) return TextUtils.isEmpty(details) ? author : details;
        count = count.trim();
        if (TextUtils.isEmpty(count)) return TextUtils.isEmpty(details) ? author : details;
        if (count.matches("[\\p{Nd}.,\\s]+")) count += " videos";
        if (TextUtils.isEmpty(author) && !TextUtils.isEmpty(details)) {
            if (details.toString().contains(count)) return details;
            author = details.toString();
        }
        return TextUtils.isEmpty(author) ? count : author + "  ·  " + count;
    }

    private boolean requestNextPage(List<Video> queue) {
        if (queue == randomQueue) {
            loadRandomPage(queue);
            return true;
        }
        if (queue != videos) return false;
        if (!loading && (failed || pages.isEmpty())) return false;
        if (!loading) loadMore();
        return true;
    }

    private final class BrowseSnapshot {
        final BrowseSnapshot ancestor = parentPage;
        final Section previousSection = section;
        final MediaItem previousCollection = collectionItem;
        final String previousChannelId = channelId;
        final String previousChannelVideoId = channelVideoId;
        final boolean previousOldestFirst = oldestFirst;
        final String title = heading.getText().toString();
        final List<Video> previousVideos = videos;
        final List<MediaItem> previousCollections = new ArrayList<>(collections);
        final ArrayDeque<MediaGroup> previousPages = new ArrayDeque<>(pages);
        final Set<String> previousKeys = new HashSet<>(knownPages);
        final Set<String> previousIds = new HashSet<>(seenVideos);
        final boolean needsFirstPage = firstPage;
        final int row = Math.max(0, videoRows.indexOf(browserSelection));
        final int offset = scroll.getScrollY();
    }

    private void restoreParent() {
        BrowseSnapshot previous = parentPage;
        parentPage = previous.ancestor;
        stopPlayer();
        cancelRequest();
        clearRows();
        videoRows.clear();
        collections.clear();
        section = previous.previousSection;
        collectionItem = previous.previousCollection;
        channelId = previous.previousChannelId;
        channelVideoId = previous.previousChannelVideoId;
        oldestFirst = previous.previousOldestFirst;
        collectionSearchRow = null;
        if (isCollectionList() && collectionSearch == null) addCollectionSearchRow();
        heading.setText(previous.title);
        updateActions();
        videos = previous.previousVideos;
        seenVideos.clear();
        for (MediaItem item : previous.previousCollections) appendCollection(item);
        seenVideos.addAll(previous.previousIds);
        for (int i = 0; i < videos.size(); i++) addVideoRow(videos.get(i), i);
        knownPages.clear();
        knownPages.addAll(previous.previousKeys);
        pages.clear();
        pages.addAll(previous.previousPages);
        firstPage = previous.needsFirstPage;
        restoreIndex = previous.row;
        autoPageBudget = 3;
        failed = false;
        if (firstPage) {
            loadPage();
        } else {
            loading = true;
            pageComplete();
        }
        List<Video> restoredList = videos;
        scroll.post(() -> {
            if (videos == restoredList) scroll.scrollTo(0, previous.offset);
        });
    }

    private void openTvChannel(String term) {
        if (!fullscreen && player != null && tvSource != null && Objects.equals(term, tvSource.term)) {
            cancelRandom();
            expandPlayer();
            return;
        }
        playRandom(term);
    }

    private void playRandom(String term) {
        if (choosingRandom) return;
        choosingRandom = true;
        status.setText("Finding a random video…");
        TvSource source = new TvSource(term, tvLibrary.get(term));
        Set<String> playingOnly = new HashSet<>();
        String playingId = player == null ? null : player.currentVideoId();
        if (playingId != null) playingOnly.add(playingId);

        Set<String> excluded = new HashSet<>(playingOnly);
        if (source.collection == null) excluded.addAll(recentDiscoveryIds);
        Observable<List<Video>> selection = randomBatch(source, excluded);
        if (term != null && !excluded.equals(playingOnly)) {
            selection = selection.switchIfEmpty(Observable.defer(() -> {
                source.started = false;
                source.pages.clear();
                source.pageKeys.clear();
                return randomBatch(source, playingOnly);
            }));
        }
        request = selection.subscribe(candidates -> {
            String previewId = player == null ? null : player.currentVideoId();
            for (int i = candidates.size() - 1; i >= 0; i--) {
                if (Objects.equals(previewId, candidates.get(i).videoId)) candidates.remove(i);
            }
            if (candidates.isEmpty()) {
                randomUnavailable("Couldn’t find another video for this channel.");
                return;
            }
            choosingRandom = false;
            status.setText("");
            rememberDiscovery(candidates);
            clearRandomQueue();
            tvSource = source;
            randomQueue = candidates;
            openVideo(candidates, 0);
        }, error -> {
            Log.w(TAG, "Could not find a random video", error);
            randomUnavailable();
        }, () -> {
            if (choosingRandom) randomUnavailable(playingId == null
                    ? "Couldn’t find videos for this channel."
                    : "Couldn’t find another video for this channel.");
        });
    }

    private void loadRandomPage(List<Video> queue) {
        if (randomPageRequest != null && !randomPageRequest.isDisposed()) return;
        randomPageRequest = randomBatch(tvSource, recentVideos(queue)).subscribe(candidates -> {
            if (randomQueue != queue || player == null) return;
            rememberDiscovery(candidates);
            queue.addAll(candidates);
            player.trimHistory(queue);
            player.onQueueUpdated(queue, false);
        }, error -> {
            Log.w(TAG, "Could not load more random videos", error);
            if (randomQueue == queue && player != null) player.onQueueUpdated(queue, true);
        }, () -> {
            if (randomQueue == queue && player != null) player.onQueueUpdated(queue, true);
        });
    }

    private void clearRandomQueue() {
        if (randomPageRequest != null) randomPageRequest.dispose();
        randomPageRequest = null;
        randomQueue = null;
        tvSource = null;
    }

    private Observable<List<Video>> randomBatch(TvSource source, Set<String> excluded) {
        if (source.term == null) return allVideosPick(excluded);
        ContentService service = YouTubeServiceManager.instance().getContentService();
        String term = source.term;
        if (!source.started) {
            LibraryItem entry = source.collection;
            Observable<List<MediaGroup>> initial;
            if (entry == null) {
                initial = service.getSearchObserve(term, SearchOptions.TYPE_VIDEO).take(1);
            } else {
                Observable<MediaGroup> uploads = entry.channel ? tvChannelUploads(service, entry.item)
                        : playlistVideos(service, entry.item);
                initial = uploads.toList().toObservable();
            }
            return onScreen(initial).flatMap(groups -> {
                source.started = true;
                return shuffledTvPages(source, service, groups, excluded);
            });
        }
        return shuffledTvPages(source, service, Collections.emptyList(), excluded);
    }

    private Observable<MediaGroup> tvChannelUploads(ContentService service, MediaItem item) {
        Observable<MediaGroup> uploads = service.getGroupObserve(item);
        String channel = item.getChannelId();
        if (TextUtils.isEmpty(channel)) return uploads;
        return uploads.onErrorResumeNext(Observable.empty())
                .filter(group -> group.getMediaItems() != null && !group.getMediaItems().isEmpty())
                .switchIfEmpty(service.getChannelObserve(channel).flatMapIterable(OnDemandActivity::uploadGroups));
    }

    private Observable<List<Video>> shuffledTvPages(TvSource source, ContentService service, List<MediaGroup> groups,
                                                      Set<String> excluded) {
        List<Video> candidates = new ArrayList<>();
        Set<String> ids = new HashSet<>(excluded);
        addTvCandidates(source, groups, ids, candidates);
        int sampleDepth = 2 + random.nextInt(4);
        return sampleTvPages(source, service, ids, candidates, sampleDepth)
                .filter(batch -> !batch.isEmpty())
                .map(batch -> {
                    Collections.shuffle(batch, random);
                    return batch;
                });
    }

    private Observable<List<Video>> sampleTvPages(TvSource source, ContentService service, Set<String> ids,
                                                     List<Video> candidates, int pagesLeft) {
        if (pagesLeft == 0 || source.pages.isEmpty()) return Observable.just(candidates);
        MediaGroup group = source.pages.removeFirst();
        return Observable.defer(() -> service.continueGroupObserve(group)).timeout(3, TimeUnit.SECONDS).take(1)
                .observeOn(AndroidSchedulers.mainThread())
                .map(Collections::singletonList)
                .onErrorReturnItem(Collections.emptyList())
                .defaultIfEmpty(Collections.emptyList())
                .flatMap(next -> {
                    addTvCandidates(source, next, ids, candidates);
                    return sampleTvPages(source, service, ids, candidates, pagesLeft - 1);
                });
    }

    private void addTvCandidates(TvSource source, List<MediaGroup> groups, Set<String> ids, List<Video> candidates) {
        for (MediaGroup group : groups) {
            if (group == null) continue;
            String next = group.getNextPageKey();
            if (!TextUtils.isEmpty(next) && source.pageKeys.add(next)) source.pages.addLast(group);
            collectCandidates(group, ids, candidates, false);
        }
    }

    private Observable<List<Video>> allVideosPick(Set<String> excluded) {
        ContentService service = YouTubeServiceManager.instance().getContentService();
        return onScreen(Observable.range(0, 3)
                .concatMap(attempt -> randomCandidates(service, randomDateSearch(), excluded, false)
                        .timeout(6, TimeUnit.SECONDS)
                        .onErrorResumeNext(Observable.empty()))
                .take(1)
                .switchIfEmpty(Observable.defer(() -> randomFeedCandidates(service.getTrendingObserve(), excluded)
                        .timeout(4, TimeUnit.SECONDS).onErrorResumeNext(Observable.empty())))
                .switchIfEmpty(Observable.defer(() -> randomFeedCandidates(service.getHomeObserve(), excluded))))
                .<List<Video>>map(candidates -> new ArrayList<>(Collections.singletonList(
                        candidates.get(random.nextInt(candidates.size())))));
    }

    private Observable<List<Video>> randomFeedCandidates(Observable<List<MediaGroup>> feed, Set<String> excluded) {
        return feed.map(groups -> {
            List<Video> candidates = new ArrayList<>();
            Set<String> ids = new HashSet<>(excluded);
            for (MediaGroup group : groups) collectCandidates(group, ids, candidates, false);
            return candidates;
        }).filter(candidates -> !candidates.isEmpty()).take(1);
    }

    private String randomDateSearch() {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        Calendar month = Calendar.getInstance(utc);
        int months = (month.get(Calendar.YEAR) - 2005) * 12 + month.get(Calendar.MONTH) - Calendar.APRIL + 1;
        month.set(Calendar.DAY_OF_MONTH, 1);
        month.add(Calendar.MONTH, -random.nextInt(Math.max(1, months)));
        SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        date.setTimeZone(utc);
        String start = date.format(month.getTime());
        month.add(Calendar.MONTH, 12);
        return "after:" + start + " before:" + date.format(month.getTime());
    }

    private Observable<List<Video>> welcomeBatch(Set<String> excluded) {
        List<String> searches = new ArrayList<>();
        Collections.addAll(searches, TRAILER_SEARCHES);
        Collections.shuffle(searches, random);
        return shuffledSearchBatch(searches, excluded);
    }

    private Observable<List<Video>> shuffledSearchBatch(List<String> terms, Set<String> excluded) {
        ContentService service = YouTubeServiceManager.instance().getContentService();
        return onScreen(Observable.fromIterable(terms)
                .concatMap(term -> randomCandidates(service, term, excluded, true)
                        .onErrorResumeNext(Observable.empty()))
                .take(1))
                .map(candidates -> {
                    Collections.shuffle(candidates, random);
                    return candidates;
                });
    }

    private Observable<List<Video>> randomCandidates(ContentService service, String term, Set<String> excluded,
                                                    boolean trailersOnly) {
        int options = SearchOptions.TYPE_VIDEO;
        if (random.nextBoolean()) options |= SearchOptions.SORT_BY_UPLOAD_DATE;
        return service.getSearchObserve(term, options)
                .take(1).flatMap(groups -> {
                    List<Video> candidates = new ArrayList<>();
                    Set<String> ids = new HashSet<>(excluded);
                    for (MediaGroup group : groups) collectCandidates(group, ids, candidates, trailersOnly);
                    if (!candidates.isEmpty()) return Observable.just(candidates);
                    return Observable.fromIterable(groups)
                            .filter(group -> group != null && !TextUtils.isEmpty(group.getNextPageKey()))
                            .take(3)
                            .concatMap(group -> service.continueGroupObserve(group).map(page -> {
                                List<Video> next = new ArrayList<>();
                                collectCandidates(page, ids, next, trailersOnly);
                                return next;
                            }).onErrorResumeNext(Observable.empty()))
                            .filter(next -> !next.isEmpty())
                            .take(1);
                });
    }

    private void collectCandidates(MediaGroup group, Set<String> ids, List<Video> candidates, boolean trailersOnly) {
        List<MediaItem> items = group == null ? null : group.getMediaItems();
        if (items == null) return;
        for (MediaItem item : items) {
            if (item == null || item.isUpcoming() || item.isLive()) continue;
            String title = item.getTitle();
            if (trailersOnly && (title == null || !title.toLowerCase(Locale.ROOT).contains("trailer"))) continue;
            String id = item.getVideoId();
            if (TextUtils.isEmpty(id) || !ids.add(id)) continue;
            candidates.add(Video.from(item));
        }
    }

    private void showHomePreview() {
        welcomeEnabled = true;
        LinearLayout logo = column(this);
        logo.setGravity(Gravity.CENTER);
        logo.setPadding(dp(this, 8), dp(this, 3), dp(this, 8), dp(this, 3));
        logo.setBackground(surface(this, 0xea102951, BORDER));
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        TextView youtube = text(this, "YouTube", 16, WHITE);
        youtube.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        logo.addView(youtube);
        TextView onDemand = text(this, "ON DEMAND", 8, YELLOW);
        onDemand.setLetterSpacing(0.15f);
        logo.addView(onDemand);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        corner.setMarginEnd(dp(this, 8));
        corner.bottomMargin = dp(this, 8);
        previewLogo = logo;
        preview.addView(logo, corner);
        if (active) loadWelcomePage();
    }

    private Set<String> recentVideos(List<Video> queue) {
        Set<String> ids = new HashSet<>(recentDiscoveryIds);
        for (int i = Math.max(0, queue.size() - 64); i < queue.size(); i++) ids.add(queue.get(i).videoId);
        return ids;
    }

    private void rememberDiscovery(List<Video> candidates) {
        for (Video video : candidates) recentDiscoveryIds.add(video.videoId);
        while (recentDiscoveryIds.size() > 192) {
            java.util.Iterator<String> oldest = recentDiscoveryIds.iterator();
            oldest.next();
            oldest.remove();
        }
    }

    private void ensureWelcomePlaying() {
        if (!active || !welcomeEnabled || welcomePlayer != null) return;
        if (welcomeQueue.isEmpty()) {
            loadWelcomePage();
        } else {
            try {
                welcomePlayer = new DemandPlayer(this, queue -> {
                    loadWelcomePage();
                    return welcomeEnabled;
                });
                preview.addView(welcomePlayer, 0, new FrameLayout.LayoutParams(-1, -1));
                welcomePlayer.openAmbient(welcomeQueue);
            } catch (RuntimeException | LinkageError error) {
                Log.w(TAG, "Could not start welcome preview", error);
                releaseWelcomePlayer();
                welcomeQueue.clear();
                scheduleWelcomeRetry();
            }
        }
    }

    private void loadWelcomePage() {
        if (!welcomeEnabled || !active || (welcomeRequest != null && !welcomeRequest.isDisposed())) return;
        boolean[] delivered = {false};
        welcomeRequest = Observable.defer(() -> welcomeBatch(recentVideos(welcomeQueue))).subscribe(candidates -> {
            if (!welcomeEnabled) return;
            delivered[0] = true;
            List<Video> batch = candidates.subList(0, Math.min(8, candidates.size()));
            rememberDiscovery(batch);
            welcomeQueue.addAll(batch);
            if (welcomePlayer == null) {
                ensureWelcomePlaying();
            } else {
                welcomePlayer.trimHistory(welcomeQueue);
                welcomePlayer.onQueueUpdated(welcomeQueue, false);
            }
        }, error -> scheduleWelcomeRetry(), () -> {
            if (!delivered[0]) scheduleWelcomeRetry();
        });
    }

    private void scheduleWelcomeRetry() {
        screen.removeCallbacks(retryWelcome);
        if (welcomeEnabled && active) screen.postDelayed(retryWelcome, 3_000);
    }

    private void releaseWelcomePlayer() {
        if (welcomePlayer != null) {
            welcomePlayer.release();
            preview.removeView(welcomePlayer);
            welcomePlayer = null;
        }
    }

    private void stopWelcome() {
        welcomeEnabled = false;
        screen.removeCallbacks(retryWelcome);
        if (welcomeRequest != null) welcomeRequest.dispose();
        welcomeRequest = null;
        releaseWelcomePlayer();
        welcomeQueue.clear();
        if (previewLogo != null) {
            preview.removeView(previewLogo);
            previewLogo = null;
        }
    }

    private void randomUnavailable() {
        randomUnavailable("Couldn’t find videos for this channel.");
    }

    private void randomUnavailable(String message) {
        choosingRandom = false;
        if (fullscreen && browserDialog == null) {
            browserDialog = choices(this, message, new CharSequence[]{"Close"}, 0,
                    ignored -> {}, () -> browserDialog = null);
        } else {
            status.setText(message);
        }
    }

    private void cancelRandom() {
        if (choosingRandom) {
            cancelRequest();
            status.setText("");
        }
    }

    private void cancelRequest() {
        if (request != null) request.dispose();
        request = null;
        choosingRandom = false;
        loading = false;
    }

    private <T> Observable<T> onScreen(Observable<T> source) {
        return source.timeout(PAGE_TIMEOUT_SECONDS, TimeUnit.SECONDS).observeOn(AndroidSchedulers.mainThread());
    }

    private void loadMore() {
        autoPageBudget = 3;
        if (videoRows.isEmpty()) restoreIndex = 0;
        loadPage();
    }

    private void loadPage() {
        if (loading || section == Section.HOME || (!firstPage && pages.isEmpty())) return;
        loading = true;
        failed = false;
        if (retryAction.hasFocus()) {
            if (!videoRows.isEmpty()) videoRows.get(Math.min(focusIndex, videoRows.size() - 1)).requestFocus();
            else firstSideAction().requestFocus();
        }
        retryAction.setVisibility(View.GONE);
        status.setText(firstPage && section == Section.SEARCH ? "Searching YouTube…" : "Loading " + itemLabel() + "…");
        try {
            ContentService service = YouTubeServiceManager.instance().getContentService();
            if (firstPage) {
                if (isCollectionList() && collectionSearch == null) {
                    boolean channels = section == Section.CHANNELS;
                    request = onScreen(firstGroups(service)).toList().subscribe(groups -> {
                        if (channels) {
                            accountChannels.clear();
                            accountChannelsLoaded = true;
                        }
                        for (MediaGroup group : groups) appendGroup(group);
                        appendLocalLibrary(channels);
                        firstPage = false;
                        pageComplete();
                    }, error -> {
                        appendLocalLibrary(channels);
                        searchFailed(error);
                    });
                } else {
                    request = onScreen(firstGroups(service)).subscribe(this::appendGroup, this::searchFailed, () -> {
                        firstPage = false;
                        pageComplete();
                    });
                }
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

    private void appendLocalLibrary(boolean channels) {
        for (LibraryItem entry : localLibrary.values()) {
            if (entry.channel == channels) appendCollection(entry.item);
        }
    }

    private void appendGroup(MediaGroup group) {
        if (group == null) return;
        if (section == Section.CHANNEL && TextUtils.isEmpty(channelId)) channelId = channelIdFromGroup(group);
        String next = group.getNextPageKey();
        if (!TextUtils.isEmpty(next) && knownPages.add(next)) pages.addLast(group);
        List<MediaItem> items = group.getMediaItems();
        if (items == null) return;
        if (section == Section.CHANNELS && collectionSearch == null) rememberAccountChannels(group);
        for (MediaItem item : items) {
            if (item == null) continue;
            if (isCollectionList()) {
                appendCollection(item);
                continue;
            }
            if (TextUtils.isEmpty(item.getVideoId())) continue;
            if ((section == Section.SEARCH || section == Section.RECOMMENDED)
                    && (item.getType() == MediaItem.TYPE_CHANNEL || item.getType() == MediaItem.TYPE_PLAYLIST)) continue;
            Video video = Video.from(item);
            if ((section == Section.SEARCH && !filters.includes(video))
                    || !seenVideos.add(section == Section.PLAYLIST ? video.videoId + ":" + item.getPlaylistIndex()
                            : video.videoId)) continue;
            int index = videos.size();
            videos.add(video);
            if (section != Section.SEARCH) addVideoRow(video, index);
        }
    }

    private void appendSearchPage() {
        if (section != Section.SEARCH || videoRows.size() == videos.size()) return;
        int first = videoRows.size();
        Comparator<Video> ranking = filters.ranking();
        if (ranking != null) Collections.sort(videos.subList(first, videos.size()), ranking);
        for (int i = first; i < videos.size(); i++) addVideoRow(videos.get(i), i);
    }

    private void searchFailed(Throwable error) {
        appendSearchPage();
        Log.w(TAG, "Could not load " + itemLabel(), error);
        loading = false;
        failed = true;
        status.setText(error instanceof SortUnavailable ? "Old sorting is unavailable for this channel."
                : "Couldn’t load " + itemLabel() + ". Try again.");
        retryAction.setVisibility(View.VISIBLE);
        if (videoRows.isEmpty() && !fullscreen && browserDialog == null) retryAction.requestFocus();
        if (player != null) player.onQueueUpdated(videos, true);
    }

    private void pageComplete() {
        appendSearchPage();
        boolean more = !pages.isEmpty();
        if (restoreIndex >= 0 && !videoRows.isEmpty() && (restoreIndex < videoRows.size() || !more || autoPageBudget == 0)) {
            View selected = videoRows.get(Math.min(restoreIndex, videoRows.size() - 1));
            browserSelection = selected;
            restoreIndex = -1;
            if (!fullscreen && browserDialog == null && !preview.hasFocus()) selected.requestFocus();
        }
        loading = false;
        boolean needsMore = restoreIndex >= videoRows.size()
                || (player != null && player.isWaitingForNext(videos));
        if (more && (videoRows.isEmpty() || (autoPageBudget > 0 && needsMore))) {
            if (autoPageBudget > 0) autoPageBudget--;
            Section current = section;
            List<Video> list = videos;
            rows.post(() -> {
                if (section == current && videos == list && !failed) loadPage();
            });
        } else if (player != null) {
            player.onQueueUpdated(videos, !more || autoPageBudget == 0);
        }
        status.setText(videoRows.isEmpty() && !more ? "No " + itemLabel() + " found." : "");
    }

    private void addVideoRow(Video video, int index) {
        long length = SearchFilters.durationOf(video);
        String details = length > 0 ? time(length) : video.badge;
        String author = video.getAuthor();
        if (!TextUtils.isEmpty(author)) details = TextUtils.isEmpty(details) ? author : author + "  ·  " + details;
        View row = mediaRow(video.getTitle(), details, video.getCardImageUrl(), false, () -> openVideo(index));
        row.setOnLongClickListener(view -> {
            showVideoActions(video);
            return true;
        });
        videoRows.add(row);
        appendRow(row);
    }

    private void showVideoActions(Video video) {
        Dialog dialog = dialog(this);
        LinearLayout panel = dialogPanel(this, video.getTitle());
        TextView videoTitle = (TextView) panel.getChildAt(0);
        videoTitle.setMaxLines(3);
        videoTitle.setEllipsize(TextUtils.TruncateAt.END);
        int descriptionHeight = Math.min(dp(this, 240), screen.getHeight() / 2);
        ScrollView descriptionScroll = new ScrollView(this) {
            @Override protected void onMeasure(int width, int height) {
                int limit = MeasureSpec.getMode(height) == MeasureSpec.UNSPECIFIED ? descriptionHeight
                        : Math.min(descriptionHeight, MeasureSpec.getSize(height));
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
            }
        };
        descriptionScroll.setFocusable(true);
        TextView description = text(this, TextUtils.isEmpty(video.description) ? "Loading description…" : video.description, 16, WHITE);
        description.setPadding(0, 0, dp(this, 6), dp(this, 10));
        descriptionScroll.addView(description);
        panel.addView(descriptionScroll, new LinearLayout.LayoutParams(-1, -2));
        TextView channel = action(this, "Go to Channel", () -> {
            dialog.dismiss();
            openChannel(video.channelId, video.mediaItem, video.videoId, video.getAuthor());
        });
        panel.addView(channel);
        showDialog(dialog, panel);
        channel.requestFocus();
        if (!TextUtils.isEmpty(video.description)) return;

        String unavailable = "Description unavailable";
        MediaItemService mediaItems = YouTubeServiceManager.instance().getMediaItemService();
        Disposable lookup = Observable.defer(() -> mediaItems.getMetadataObserve(video.videoId))
                .take(1)
                .filter(metadata -> !TextUtils.isEmpty(metadata.getDescription()))
                .map(metadata -> metadata.getDescription())
                .onErrorResumeNext(Observable.empty())
                .switchIfEmpty(Observable.defer(() -> mediaItems.getFormatInfoObserve(video.videoId))
                        .take(1)
                        .filter(format -> !TextUtils.isEmpty(format.getDescription()))
                        .map(format -> format.getDescription()))
                .timeout(12, TimeUnit.SECONDS)
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .defaultIfEmpty(unavailable)
                .subscribe(value -> {
                    if (dialog.isShowing()) description.setText(value);
                }, error -> {
                    if (dialog.isShowing()) description.setText(unavailable);
                });
        dialog.setOnDismissListener(ignored -> {
            lookup.dispose();
            if (browserDialog == dialog) browserDialog = null;
        });
    }

    private View mediaRow(String name, CharSequence details, String artwork, boolean avatar, Runnable click) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int padding = dp(this, 9);
        row.setPadding(padding, dp(this, 5), padding, dp(this, 5));
        focusSurface(row, true);
        row.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        row.setOnClickListener(view -> click.run());
        LinearLayout labels = column(this);
        TextView title = text(this, name, isCollectionList() ? 20 : 18, WHITE);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(title);
        TextView subtitle = text(this, details == null ? "" : details.toString(), 15, MUTED);
        subtitle.setSingleLine();
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        subtitle.setVisibility(TextUtils.isEmpty(details) ? View.GONE : View.VISIBLE);
        labels.addView(subtitle);
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));

        ImageView image = new ImageView(this);
        boolean fillVideoFrame = section == Section.CHANNEL || section == Section.PLAYLIST;
        image.setScaleType(fillVideoFrame ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        image.setClipToOutline(true);
        image.setBackground(surface(this, DARK, BORDER));
        LinearLayout.LayoutParams imageLayout = new LinearLayout.LayoutParams(dp(this, avatar ? 63 : 112), dp(this, 63));
        imageLayout.setMarginStart(dp(this, 10));
        row.addView(image, imageLayout);
        int placeholder = avatar ? R.drawable.ondemand_profile : R.drawable.ondemand_banner;
        RequestBuilder<Drawable> artworkRequest =
                Glide.with(this).load(artwork).dontAnimate().placeholder(placeholder).error(placeholder);
        if (fillVideoFrame) artworkRequest.centerCrop().into(image);
        else artworkRequest.fitCenter().into(image);
        row.setTag(image);
        row.setOnFocusChangeListener((view, selected) -> {
            title.setTextColor(selected ? DARK : WHITE);
            subtitle.setTextColor(selected ? DARK : MUTED);
            if (selected) {
                int index = videoRows.indexOf(row);
                if (index >= 0) focusIndex = index;
                browserSelection = row;
                if (!loading && !failed && !pages.isEmpty() && index >= 0
                        && index >= videoRows.size() - 3) loadMore();
            }
        });
        return row;
    }

    private void appendRow(View row) {
        insertRow(row, rows.getChildCount());
    }

    private void insertRow(View row, int index) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(this, 4);
        rows.addView(row, index, params);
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
        openVideo(videos, index);
    }

    private void openVideo(List<Video> queue, int index) {
        stopWelcome();
        if (queue != randomQueue) clearRandomQueue();
        boolean sameVideo = player != null && player.hasQueueItem(queue, index);
        try {
            if (player == null) {
                player = new DemandPlayer(this, this::requestNextPage);
                player.setChannelPicker(this::showTvChannelPicker);
                screen.addView(player, new FrameLayout.LayoutParams(-1, -1));
            }
            expandPlayer();
            if (!sameVideo) {
                boolean randomPlayback = queue == randomQueue;
                player.open(queue, index, randomPlayback, randomPlayback && tvSource.term == null);
            }
        } catch (RuntimeException | LinkageError error) {
            Log.e(TAG, "Could not start playback", error);
            releasePlayer();
            browser.setVisibility(View.VISIBLE);
            if (browserSelection != null) browserSelection.requestFocus();
            browserDialog = choices(this, "Couldn’t start playback", new CharSequence[]{"Retry", "Close"}, 1,
                    choice -> {
                        if (choice == 0) screen.post(() -> openVideo(queue, index));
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
            firstSideAction().requestFocus();
        }
        playbackReturnFocus = null;
    }

    private void positionDock() {
        if (fullscreen || player == null || preview.getWidth() <= preview.getPaddingLeft() + preview.getPaddingRight()
                || preview.getHeight() <= preview.getPaddingTop() + preview.getPaddingBottom()) return;
        Rect frame = new Rect(preview.getPaddingLeft(), preview.getPaddingTop(),
                preview.getWidth() - preview.getPaddingRight(), preview.getHeight() - preview.getPaddingBottom());
        screen.offsetDescendantRectToMyCoords(preview, frame);
        // Foreground playback keeps its surface when switching between fullscreen and docked.

        FrameLayout.LayoutParams dock = new FrameLayout.LayoutParams(frame.width(), frame.height(),
                Gravity.TOP | Gravity.LEFT);
        dock.leftMargin = frame.left;
        dock.topMargin = frame.top;
        player.setLayoutParams(dock);
    }

    private void stopPlayer() {
        clearRandomQueue();
        releasePlayer();
    }

    private void releasePlayer() {
        if (player == null) return;
        player.release();
        screen.removeView(player);
        player = null;
        fullscreen = false;
        setPreviewAvailable(false);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (player != null && player.handleKey(event)) return true;
        if (!fullscreen && event.getAction() == KeyEvent.ACTION_DOWN) {
            boolean fromRows = rows.hasFocus() || retryAction.hasFocus();
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT && section == Section.SEARCH && rows.hasFocus()) {
                return searchTerm.requestFocus();
            }
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT && fromRows) {
                if (preview.isEnabled()) return preview.requestFocus();
                return firstSideAction().requestFocus();
            }
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP && rows.hasFocus()
                    && rows.getChildCount() > 0 && rows.getChildAt(0).hasFocus()) {
                if (section == Section.SEARCH) return searchTerm.requestFocus();
                if (section == Section.CHANNEL) return channelChip.requestFocus();
                return profile.requestFocus();
            }
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN && !failed && !pages.isEmpty()
                    && rows.getChildCount() > 0 && rows.getChildAt(rows.getChildCount() - 1).hasFocus()) {
                if (!loading) loadMore();
                return true;
            }
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN && (searchHeader.hasFocus() || channelChip.hasFocus())) {
                if (browserSelection != null) return browserSelection.requestFocus();
                if (rows.getChildCount() > 0) return rows.getChildAt(0).requestFocus();
            }
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN && profile.hasFocus()) {
                if (browserSelection != null) return browserSelection.requestFocus();
                return firstSideAction().requestFocus();
            }
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT && !fromRows
                    && !searchHeader.hasFocus() && browserSelection != null) {
                return browserSelection.requestFocus();
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public void onBackPressed() {
        if (fullscreen) {
            if (choosingRandom) {
                cancelRandom();
            } else if (!player.dismissOverlay()) dockPlayer();
        } else if (parentPage != null) {
            restoreParent();
        } else if (isCollectionList() && collectionSearch != null) {
            openLibrary(section);
        } else if (section != Section.HOME) {
            Section previous = section;
            showHome();
            if (previous == Section.RECOMMENDED) homeRecommended.requestFocus();
            if (previous == Section.CHANNELS) homeChannels.requestFocus();
            if (previous == Section.PLAYLISTS) homePlaylists.requestFocus();
            if (previous == Section.RANDOM) homeRandom.requestFocus();
        } else {
            finish();
        }
    }

    @Override protected void onStart() {
        super.onStart();
        active = true;
        if (player != null) player.resume();
        if (welcomePlayer != null) {
            welcomePlayer.resume();
            if (welcomePlayer.isWaitingForNext(welcomeQueue)) loadWelcomePage();
        } else if (welcomeQueue.isEmpty()) {
            loadWelcomePage();
        } else {
            ensureWelcomePlaying();
        }
    }

    @Override protected void onStop() {
        active = false;
        screen.removeCallbacks(retryWelcome);
        if (welcomePlayer != null) welcomePlayer.suspend();
        if (player != null) player.suspend();
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("query", section == Section.SEARCH ? query : null);
        state.putString("origin", origin);
        state.putInt("row", focusIndex);
        state.putInt("duration", filters.duration);
        state.putInt("date", filters.date);
        state.putInt("priority", filters.priority);
        state.putInt("year", filters.year);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        query = null;
        cancelRequest();
        if (signInRequest != null) signInRequest.dispose();
        if (browserDialog != null) browserDialog.dismiss();
        stopWelcome();
        stopPlayer();
        super.onDestroy();
    }
}
