package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;

import java.util.List;
import java.util.Locale;

final class DiscoveryAudio {
    private DiscoveryAudio() {}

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
                if (!isAudio(track) || !isEnglish(track.getLanguage())) continue;
                if (track.getLanguage().contains("(original)")) return track;
                if (dubbed == null) dubbed = track;
            }
        }
        return dubbed;
    }

    static boolean hasEnglishSpeechCaptions(MediaItemFormatInfo stream) {
        List<MediaFormat> formats = stream.getAdaptiveFormats();
        if (formats != null) {
            for (MediaFormat track : formats) {
                if (isAudio(track) && !isUntagged(track.getLanguage())) return false;
            }
        }
        List<MediaSubtitle> captions = stream.getSubtitles();
        if (captions == null) return false;
        boolean english = false;
        for (MediaSubtitle caption : captions) {
            if (caption == null || !"asr".equals(caption.getType())) continue;
            if (!isEnglish(caption.getLanguageCode())) return false;
            english = true;
        }
        return english;
    }

    private static boolean isAudio(MediaFormat track) {
        return track != null && track.getMimeType() != null && track.getMimeType().startsWith("audio/");
    }
}
