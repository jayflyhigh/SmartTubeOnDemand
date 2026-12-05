package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

final class SearchFilters {
    static final String[] DURATIONS = {"Any duration", "Under 3 minutes", "3–20 minutes", "Over 20 minutes"};
    static final String[] DATES = {"Any time", "Last hour", "Today", "This week", "This month", "This year"};
    static final String[] PRIORITIES = {"Relevance", "Newest", "Most viewed", "Top rated"};

    private static final int[] DATE_OPTIONS = {0, SearchOptions.UPLOAD_DATE_LAST_HOUR,
            SearchOptions.UPLOAD_DATE_TODAY, SearchOptions.UPLOAD_DATE_THIS_WEEK,
            SearchOptions.UPLOAD_DATE_THIS_MONTH, SearchOptions.UPLOAD_DATE_THIS_YEAR};
    private static final int[] SORT_OPTIONS = {0, SearchOptions.SORT_BY_UPLOAD_DATE,
            SearchOptions.SORT_BY_VIEW_COUNT, SearchOptions.SORT_BY_RATING};
    private static final long THREE_MINUTES = 180_000;
    private static final long TWENTY_MINUTES = 1_200_000;

    int duration;
    int date;
    int priority;

    int searchOptions() {
        // YouTube's short-duration bucket ends at four minutes. Apply the exact bounds locally.
        return SearchOptions.TYPE_VIDEO | DATE_OPTIONS[date] | SORT_OPTIONS[priority];
    }

    boolean includes(Video video) {
        return includesDuration(duration, video.isLive ? -1 : durationOf(video));
    }

    static boolean includesDuration(int filter, long durationMs) {
        if (filter == 0) return true;
        if (durationMs <= 0) return false;
        switch (filter) {
            case 1: return durationMs < THREE_MINUTES;
            case 2: return durationMs >= THREE_MINUTES && durationMs <= TWENTY_MINUTES;
            case 3: return durationMs > TWENTY_MINUTES;
            default: return false;
        }
    }

    static long durationOf(Video video) {
        long measured = video.getDurationMs();
        if (measured > 0 || video.badge == null) return measured;
        String[] components = video.badge.trim().split(":", -1);
        if (components.length < 2 || components.length > 3) return -1;
        long seconds = 0;
        for (String component : components) {
            if (!component.matches("[0-9]{1,3}")) return -1;
            seconds = seconds * 60 + Integer.parseInt(component);
        }
        return seconds * 1000;
    }
}
