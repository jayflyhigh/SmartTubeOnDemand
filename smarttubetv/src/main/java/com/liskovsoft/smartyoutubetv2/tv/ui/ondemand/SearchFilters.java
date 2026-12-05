package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Pattern;

final class SearchFilters {
    static final int FIRST_YEAR = 2005;
    private static final Pattern WITHIN_HOUR = Pattern.compile(
            "(?i)\\b(?:[0-5]?[0-9]|an?|one) (?:minutes?|seconds?) ago\\b");
    static final String[] DURATIONS = {"Any duration", "Under 3 minutes", "3–20 minutes", "Over 20 minutes"};
    static final String[] DATES = {"Any time", "Last hour", "Today", "This week", "This month", "This year"};
    static final String[] PRIORITIES = {"Relevance", "Newest", "Most Views", "Top rated"};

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
    int year;

    int searchOptions() {
        // The provider's parameter table only defines these filters separately.
        if (priority != 0) return SORT_OPTIONS[priority];
        return date != 0 ? DATE_OPTIONS[date] : SearchOptions.TYPE_VIDEO;
    }

    static int currentYear() {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).get(Calendar.YEAR);
    }

    String searchQuery(String term) {
        if (year != 0) return term + " after:" + year + "-01-01 before:" + (year + 1) + "-01-01";
        if (priority == 0 || date == 0) return term;

        TimeZone utc = TimeZone.getTimeZone("UTC");
        Calendar start = Calendar.getInstance(utc);
        switch (date) {
            case 1: start.add(Calendar.HOUR_OF_DAY, -1); break;
            case 3: start.add(Calendar.DATE, -7); break;
            case 4: start.add(Calendar.MONTH, -1); break;
            case 5: start.add(Calendar.YEAR, -1); break;
            default: break;
        }
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        format.setTimeZone(utc);
        return term + " after:" + format.format(start.getTime());
    }

    boolean includes(Video video) {
        if (!includesDuration(duration, video.isLive ? -1 : durationOf(video))) return false;
        if (priority == 0 || date != 1) return true;
        if (video.mediaItem == null) return false;
        long published = video.mediaItem.getPublishedDate();
        if (published > 0) {
            long age = System.currentTimeMillis() - published;
            return age >= 0 && age < 60 * 60 * 1000L;
        }
        String age = video.mediaItem.getProductionDate();
        return age != null && WITHIN_HOUR.matcher(age).find();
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
