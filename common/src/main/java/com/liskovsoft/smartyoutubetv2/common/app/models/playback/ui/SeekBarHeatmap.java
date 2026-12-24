package com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.Heatmap;

import java.util.List;

/**
 * YouTube's "Most replayed" graph over the seek bar, as the bar draws it: a point at the middle of each part of the video, from its
 * start to its end (x, 0 to 1) and as high as the part is watched again (y, 0 to 1 of the graph's height)
 */
public class SeekBarHeatmap {
    public final float[] x;
    public final float[] y;

    private SeekBarHeatmap(float[] x, float[] y) {
        this.x = x;
        this.y = y;
    }

    /**
     * Null without a graph. The parts span the whole video (their ends are its length): no need of the player's duration, which may not
     * be known yet. The least replayed part is drawn as high as YouTube draws it (Heatmap#getMinHeight).
     */
    @Nullable
    public static SeekBarHeatmap from(@Nullable Heatmap heatmap) {
        List<Heatmap.Part> parts = heatmap != null ? heatmap.getParts() : null;

        if (parts == null || parts.isEmpty()) {
            return null;
        }

        Heatmap.Part last = parts.get(parts.size() - 1);
        long lengthMs = last.getStartMs() + last.getDurationMs();

        if (lengthMs <= 0) {
            return null;
        }

        float minHeight = Math.max(0, Math.min(1, heatmap.getMinHeight()));
        float[] x = new float[parts.size()];
        float[] y = new float[parts.size()];

        for (int i = 0; i < parts.size(); i++) {
            Heatmap.Part part = parts.get(i);
            float score = Math.max(0, Math.min(1, part.getScore()));
            x[i] = Math.min(1, (part.getStartMs() + part.getDurationMs() / 2f) / lengthMs);
            y[i] = minHeight + (1 - minHeight) * score;
        }

        return new SeekBarHeatmap(x, y);
    }
}
