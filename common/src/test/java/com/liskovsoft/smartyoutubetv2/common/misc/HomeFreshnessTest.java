package com.liskovsoft.smartyoutubetv2.common.misc;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Home is loaded again as the app is opened on it once it's older than YouTube says it keeps, 20 min when it doesn't say. Gone back to
 * from another screen of the app, e.g. the player, only after 3 hours (#286).
 */
public class HomeFreshnessTest {
    private static final long LOAD_MS = 1_000_000;
    private static final long MINUTE_MS = 60 * 1_000;
    private static final long HOUR_MS = 60 * MINUTE_MS;

    @Test
    public void notLoadedIsNeverOutdated() {
        assertFalse(HomeFreshness.isOutdated(-1, 0, true, LOAD_MS + 24 * HOUR_MS));
        assertFalse(HomeFreshness.isOutdated(-1, 0, false, LOAD_MS + 24 * HOUR_MS));
    }

    @Test
    public void openedOnItKeepsAsLongAsYouTubeSays() {
        assertFalse(HomeFreshness.isOutdated(LOAD_MS, 5 * MINUTE_MS, true, LOAD_MS + 5 * MINUTE_MS - 1));
        assertTrue(HomeFreshness.isOutdated(LOAD_MS, 5 * MINUTE_MS, true, LOAD_MS + 5 * MINUTE_MS));
    }

    @Test
    public void openedOnItKeeps20MinWhenYouTubeDoesntSay() {
        assertFalse(HomeFreshness.isOutdated(LOAD_MS, 0, true, LOAD_MS + 20 * MINUTE_MS - 1));
        assertTrue(HomeFreshness.isOutdated(LOAD_MS, 0, true, LOAD_MS + 20 * MINUTE_MS));
    }

    @Test
    public void goneBackToItKeeps3HoursWhateverYouTubeSays() {
        assertFalse(HomeFreshness.isOutdated(LOAD_MS, 20 * MINUTE_MS, false, LOAD_MS + 3 * HOUR_MS - 1));
        assertTrue(HomeFreshness.isOutdated(LOAD_MS, 20 * MINUTE_MS, false, LOAD_MS + 3 * HOUR_MS));
        assertFalse(HomeFreshness.isOutdated(LOAD_MS, 0, false, LOAD_MS + 3 * HOUR_MS - 1));
    }

    @Test
    public void theMaxAgeIsTheFirstRowsThatSays() {
        assertEquals(1_200_000, HomeFreshness.getMaxAgeMs(Arrays.asList(null, group(0), group(1_200_000), group(600_000))));
    }

    @Test
    public void noRowSaysIsZero() {
        assertEquals(0, HomeFreshness.getMaxAgeMs(null));
        assertEquals(0, HomeFreshness.getMaxAgeMs(Collections.emptyList()));
        assertEquals(0, HomeFreshness.getMaxAgeMs(Collections.singletonList(group(0))));
    }

    private static MediaGroup group(long maxAgeMs) {
        return (MediaGroup) Proxy.newProxyInstance(MediaGroup.class.getClassLoader(), new Class<?>[]{MediaGroup.class},
                (proxy, method, args) -> {
                    if ("getMaxAgeMs".equals(method.getName())) {
                        return maxAgeMs;
                    }

                    Class<?> returned = method.getReturnType();

                    if (returned == boolean.class) {
                        return false;
                    } else if (returned == int.class) {
                        return 0;
                    } else if (returned == long.class) {
                        return 0L;
                    }

                    return null;
                });
    }
}
