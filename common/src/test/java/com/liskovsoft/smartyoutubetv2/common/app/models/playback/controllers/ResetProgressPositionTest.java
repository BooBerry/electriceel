package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Reset progress: a list loaded after it with the position YouTube had before doesn't resume there. One watched since elsewhere does.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ResetProgressPositionTest {
    @Test
    public void thePositionBeforeTheResetIsNotResumed() throws Exception {
        State reset = new State(new Video(), 0, 600_000, 1, 60);
        State atStart = new State(new Video(), 0, 600_000, 1);
        Video item = createLaterItem(360);

        assertFalse(VideoStateController.isStateOutdated(reset, item));
        // Not reset: YouTube's newer position
        assertTrue(VideoStateController.isStateOutdated(atStart, item));
    }

    @Test
    public void aPositionWatchedSinceIsResumed() throws Exception {
        State reset = new State(new Video(), 0, 600_000, 1, 60);

        assertTrue(VideoStateController.isStateOutdated(reset, createLaterItem(480)));
    }

    /**
     * Of 10 minutes, loaded after the states before it
     */
    private static Video createLaterItem(int startTimeSeconds) throws Exception {
        Thread.sleep(5);
        Video item = new Video();
        item.startTimeSeconds = startTimeSeconds;
        java.lang.reflect.Field durationMs = Video.class.getDeclaredField("durationMs");
        durationMs.setAccessible(true);
        durationMs.set(item, 600_000);
        return item;
    }
}
