package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.StreamTarget;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;

public final class PlaybackStreams {
    private PlaybackStreams() {}

    public static boolean open(Context context, StreamTarget target, MediaItemFormatInfo info) {
        if (info.isUnplayable()) return false;
        PlayerTweaksData tweaks = PlayerTweaksData.instance(context);
        boolean hls = info.isLive() && info.containsHlsUrl();
        boolean dash = info.isLive() && info.containsDashUrl();
        boolean forceHls = hls && tweaks.isHlsStreamsForced();
        boolean adaptive = !forceHls && !(dash && tweaks.isDashUrlStreamsForced())
                && !(info.containsUrlFormats() && PlayerData.instance(context).isLegacyCodecsForced());
        boolean sabrLive = info.isLive() && info.containsSabrFormats() && MediaServiceData.instance().isSabrLiveEnabled();

        if (adaptive && info.containsDashFormats() && !sabrLive) {
            if (tweaks.isHighBitrateFormatsEnabled() && info.hasExtendedHlsFormats()) {
                target.openMerged(info, info.getHlsManifestUrl());
            } else {
                target.openDash(info);
            }
        } else if (adaptive && info.containsSabrFormats()) {
            target.openSabr(info);
        } else if (dash && !forceHls) {
            target.openDashUrl(info.getDashManifestUrl());
        } else if (hls) {
            target.openHlsUrl(info.getHlsManifestUrl());
        } else if (info.containsUrlFormats()) {
            target.openUrlList(info.createUrlList());
        } else {
            return false;
        }
        return true;
    }
}
