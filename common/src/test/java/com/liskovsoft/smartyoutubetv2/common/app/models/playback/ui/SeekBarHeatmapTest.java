package com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui;

import com.liskovsoft.mediaserviceinterfaces.data.Heatmap;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * The most replayed graph as the seek bar draws it
 */
public class SeekBarHeatmapTest {
    /**
     * A point at the middle of each part, along the whole video (the parts' ends are its length), as high as YouTube draws the part:
     * the least replayed at the lowest height (4 of 28 dp), the most at the top
     */
    @Test
    public void pointsAreAtTheMiddleOfEachPart() {
        SeekBarHeatmap heatmap = SeekBarHeatmap.from(heatmap(4f / 28, 0f, 1f, 0.5f, 0.25f));

        assertEquals(4, heatmap.x.length);
        assertEquals(0.125f, heatmap.x[0], 0.0001f);
        assertEquals(0.375f, heatmap.x[1], 0.0001f);
        assertEquals(0.875f, heatmap.x[3], 0.0001f);
        assertEquals(4f / 28, heatmap.y[0], 0.0001f);
        assertEquals(1f, heatmap.y[1], 0.0001f);
        assertEquals(4f / 28 + (1 - 4f / 28) * 0.5f, heatmap.y[2], 0.0001f);
    }

    /**
     * A score or a height out of range doesn't draw past the graph
     */
    @Test
    public void valuesAreKeptInRange() {
        SeekBarHeatmap heatmap = SeekBarHeatmap.from(heatmap(-1f, 2f, -0.5f));

        assertEquals(1f, heatmap.y[0], 0f);
        assertEquals(0f, heatmap.y[1], 0f);
    }

    @Test
    public void noGraphWithoutParts() {
        assertNull(SeekBarHeatmap.from(null));
        assertNull(SeekBarHeatmap.from(heatmap(0f)));
    }

    /**
     * Parts of 10 s each, with these scores
     */
    private static Heatmap heatmap(float minHeight, float... scores) {
        List<Heatmap.Part> parts = new ArrayList<>();

        for (int i = 0; i < scores.length; i++) {
            long startMs = i * 10_000L;
            float score = scores[i];
            parts.add(new Heatmap.Part() {
                @Override
                public long getStartMs() {
                    return startMs;
                }

                @Override
                public long getDurationMs() {
                    return 10_000;
                }

                @Override
                public float getScore() {
                    return score;
                }
            });
        }

        return new Heatmap() {
            @Override
            public List<Part> getParts() {
                return Collections.unmodifiableList(parts);
            }

            @Override
            public float getMinHeight() {
                return minHeight;
            }
        };
    }
}
