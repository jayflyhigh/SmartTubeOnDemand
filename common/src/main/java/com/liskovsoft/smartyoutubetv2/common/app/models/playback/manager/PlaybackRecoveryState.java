package com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager;

import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

import java.util.List;

public interface PlaybackRecoveryState {
    long getPositionMs();
    long getDurationMs();
    boolean getPlayWhenReady();
    boolean isPlaying();
    List<FormatItem> getVideoFormats();
    FormatItem getVideoFormat();
    FormatItem getSubtitleFormat();
    Throwable getUnthrownError();
}
