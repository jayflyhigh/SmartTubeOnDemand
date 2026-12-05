package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SearchFilters {
    static final int FIRST_YEAR = 2005;
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static final Pattern ISO_DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}(?=$|[Tt Zz+\\-])");
    private static final Pattern RELATIVE_AGE = Pattern.compile(
            "(?i)^([0-9]{1,6}|an?|one) (second|minute|hour|day|week|month|year)s? ago$");
    private static final Pattern VIEWS = Pattern.compile(
            "(?i)^([0-9][0-9,.\\s]*?)\\s*([KMB]?)\\s+views?$");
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
        return Calendar.getInstance(UTC).get(Calendar.YEAR);
    }

    String searchQuery(String term) {
        if (year != 0) return term + " after:" + year + "-01-01 before:" + (year + 1) + "-01-01";
        if (priority == 0 || date == 0) return term;

        Calendar start = Calendar.getInstance(UTC);
        switch (date) {
            case 1: start.add(Calendar.HOUR_OF_DAY, -1); break;
            case 3: start.add(Calendar.DATE, -7); break;
            case 4: start.add(Calendar.MONTH, -1); break;
            case 5: start.add(Calendar.YEAR, -1); break;
            default: break;
        }
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        format.setTimeZone(UTC);
        return term + " after:" + format.format(start.getTime());
    }

    boolean includes(Video video) {
        if (!includesDuration(duration, video.isLive ? -1 : durationOf(video))) return false;
        if (date == 0 && year == 0) return true;
        long now = System.currentTimeMillis();
        long newest = publishedAt(video, now, false);
        if (newest < 0) return priority == 0 || date != 1;

        Calendar start = Calendar.getInstance(UTC);
        start.setTimeInMillis(now);
        long end = now;
        if (year != 0) {
            start.clear();
            start.set(year, Calendar.JANUARY, 1);
            Calendar nextYear = (Calendar) start.clone();
            nextYear.add(Calendar.YEAR, 1);
            end = Math.min(end, nextYear.getTimeInMillis() - 1);
        } else {
            switch (date) {
                case 1: start.add(Calendar.HOUR_OF_DAY, -1); break;
                case 2:
                    start.set(Calendar.HOUR_OF_DAY, 0);
                    start.set(Calendar.MINUTE, 0);
                    start.set(Calendar.SECOND, 0);
                    start.set(Calendar.MILLISECOND, 0);
                    break;
                case 3: start.add(Calendar.DATE, -7); break;
                case 4: start.add(Calendar.MONTH, -1); break;
                case 5: start.add(Calendar.YEAR, -1); break;
                default: return true;
            }
        }
        long earliest = start.getTimeInMillis();
        return (date == 1 ? newest > earliest : newest >= earliest)
                && publishedAt(video, now, true) <= end;
    }

    Comparator<Video> ranking() {
        if (priority == 1) {
            long now = System.currentTimeMillis();
            return (first, second) -> Long.compare(publishedAt(second, now, false), publishedAt(first, now, false));
        }
        if (priority == 2) return (first, second) -> Long.compare(viewCount(second), viewCount(first));
        return null;
    }

    private static long publishedAt(Video video, long now, boolean oldest) {
        if (video.mediaItem == null) return -1;
        long published = video.mediaItem.getPublishedDate();
        if (published > 0) return published;
        String raw = video.mediaItem.getProductionDate();
        if (raw == null) return -1;
        String value = raw.trim();
        if (ISO_DATE.matcher(value).find()) {
            SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            parser.setTimeZone(UTC);
            parser.setLenient(false);
            Date parsed = parser.parse(value.substring(0, 10), new ParsePosition(0));
            return parsed == null ? -1 : parsed.getTime() + (oldest ? 0 : TimeUnit.DAYS.toMillis(1) - 1);
        }
        Matcher age = RELATIVE_AGE.matcher(value);
        if (!age.matches()) return -1;
        String amount = age.group(1);
        int units = Character.isDigit(amount.charAt(0)) ? Integer.parseInt(amount) : 1;
        int field;
        switch (age.group(2).toLowerCase(Locale.ROOT)) {
            case "second": field = Calendar.SECOND; break;
            case "minute": field = Calendar.MINUTE; break;
            case "hour": field = Calendar.HOUR_OF_DAY; break;
            case "day": field = Calendar.DATE; break;
            case "week": field = Calendar.WEEK_OF_YEAR; break;
            case "month": field = Calendar.MONTH; break;
            default: field = Calendar.YEAR; break;
        }
        Calendar date = Calendar.getInstance(UTC);
        date.setTimeInMillis(now);
        date.add(field, -units - (oldest ? 1 : 0));
        return date.getTimeInMillis();
    }

    private static long viewCount(Video video) {
        CharSequence details = video.getSecondTitle();
        if (details == null) return -1;
        for (String part : details.toString().split("[·•]")) {
            String value = part.replaceAll("\\p{Cf}", "").trim();
            if (value.equalsIgnoreCase("No views")) return 0;
            Matcher match = VIEWS.matcher(value);
            if (!match.matches()) continue;
            String count = match.group(1).trim().replaceAll("\\s", "");
            String suffix = match.group(2).toUpperCase(Locale.ROOT);
            try {
                switch (suffix) {
                    case "K": return Math.round(Double.parseDouble(count.replace(',', '.')) * 1_000);
                    case "M": return Math.round(Double.parseDouble(count.replace(',', '.')) * 1_000_000);
                    case "B": return Math.round(Double.parseDouble(count.replace(',', '.')) * 1_000_000_000);
                    default: return Long.parseLong(count.replace(",", "").replace(".", ""));
                }
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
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
