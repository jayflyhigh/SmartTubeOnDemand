package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;

import java.util.List;
import java.util.Locale;

final class DiscoveryAudio {
    // Public English-language clips used when broad discovery has no verified clip ready.
    private static final String[] FALLBACK_IDS = {"jNQXAC9IVRw", "CMNry4PE93Y"};

    private DiscoveryAudio() {}

    static String nextFallback(String previous) {
        return FALLBACK_IDS[0].equals(previous) ? FALLBACK_IDS[1] : FALLBACK_IDS[0];
    }

    static boolean isFallback(String videoId) {
        return FALLBACK_IDS[0].equals(videoId) || FALLBACK_IDS[1].equals(videoId);
    }

    private static String languageOf(MediaFormat format) {
        String label = format.getLanguage();
        return isUntagged(label) ? format.getAudioTrackId() : label;
    }

    static boolean isEnglish(String label) {
        if (label == null) return false;
        String language = label.trim().toLowerCase(Locale.ROOT).split("[-_ .(]", 2)[0];
        return "en".equals(language) || "eng".equals(language) || "english".equals(language);
    }

    static boolean isUntagged(String label) {
        return label == null || label.trim().isEmpty() || "und".equalsIgnoreCase(label);
    }

    static MediaFormat englishTrack(List<MediaFormat> formats) {
        MediaFormat dubbed = null;
        if (formats != null) {
            for (MediaFormat track : formats) {
                if (!isAudio(track) || !isEnglish(languageOf(track))) continue;
                if (languageOf(track).contains("(original)") || languageOf(track).endsWith(".4")) return track;
                if (dubbed == null) dubbed = track;
            }
        }
        return dubbed;
    }

    static boolean hasOnlyEnglishAudio(List<MediaFormat> formats) {
        if (formats == null) return false;
        boolean found = false;
        for (MediaFormat track : formats) {
            if (!isAudio(track)) continue;
            if (!isEnglish(languageOf(track))) return false;
            found = true;
        }
        return found;
    }

    static boolean hasEnglishSpeechCaptions(MediaItemFormatInfo stream) {
        List<MediaFormat> formats = stream.getAdaptiveFormats();
        if (formats != null) {
            for (MediaFormat track : formats) {
                if (isAudio(track) && !isUntagged(languageOf(track))) return false;
            }
        }
        List<MediaSubtitle> captions = stream.getSubtitles();
        if (captions == null) return false;
        boolean english = false;
        for (MediaSubtitle caption : captions) {
            if (caption == null || !isAutomaticCaption(caption)) continue;
            if (!isEnglish(caption.getLanguageCode())) return false;
            english = true;
        }
        return english;
    }

    private static boolean isAutomaticCaption(MediaSubtitle caption) {
        String id = caption.getVssId();
        return "asr".equals(caption.getType()) || (id != null && id.startsWith("a."));
    }

    private static boolean isAudio(MediaFormat track) {
        return track != null && track.getMimeType() != null && track.getMimeType().startsWith("audio/");
    }
}
