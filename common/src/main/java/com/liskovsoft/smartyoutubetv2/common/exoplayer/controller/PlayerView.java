package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

import java.util.List;

public interface PlayerView {
    void setQualityInfo(String info);
    /**
     * The badges of the tracks played (see QualityBadges), none between two videos
     */
    void setQualityBadges(List<String> badges);
    void setVideo(Video video);
    /**
     * Position of the frame shown by frame stepping, ahead of the player's own position, or -1 when there's none
     */
    void setFramePositionMs(long positionMs);
}
