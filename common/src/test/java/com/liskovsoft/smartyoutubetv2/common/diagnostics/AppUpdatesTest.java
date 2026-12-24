package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * The first video start since the app was installed or updated. KWBGDHPX 12-15 09:29:14: 21.5 s, 41 s into the first process after an
 * update, and nothing marked it as that start.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AppUpdatesTest {
    private static final long INSTALLED = 1_765_000_000_000L;
    private static final long UPDATED = 1_765_790_920_000L;

    @Test
    public void theFirstStartAfterAnUpdateIsToldOnce() throws Exception {
        Context context = RuntimeEnvironment.getApplication();

        JSONObject first = AppUpdates.takeFirstStart(context, INSTALLED, UPDATED, UPDATED + 41_000);

        assertEquals(AppUpdates.KIND_UPDATE, first.getString("kind"));
        assertEquals(41_000, first.getLong("agoMs"));
        // The next starts, of this process or the next ones, aren't
        assertNull(AppUpdates.takeFirstStart(context, INSTALLED, UPDATED, UPDATED + 90_000));

        // Updated again
        JSONObject next = AppUpdates.takeFirstStart(context, INSTALLED, UPDATED + 3_600_000, UPDATED + 3_605_000);

        assertEquals(AppUpdates.KIND_UPDATE, next.getString("kind"));
        assertEquals(5_000, next.getLong("agoMs"));
    }

    @Test
    public void aNewInstallsFirstStartIsAnInstalls() throws Exception {
        Context context = RuntimeEnvironment.getApplication();

        JSONObject first = AppUpdates.takeFirstStart(context, INSTALLED, INSTALLED, INSTALLED + 120_000);

        assertEquals(AppUpdates.KIND_INSTALL, first.getString("kind"));
        assertEquals(120_000, first.getLong("agoMs"));
        assertNull(AppUpdates.takeFirstStart(context, INSTALLED, INSTALLED, INSTALLED + 500_000));
    }

    /**
     * The system didn't tell when: nothing is said
     */
    @Test
    public void anUnknownUpdateTimeSaysNothing() {
        assertNull(AppUpdates.takeFirstStart(RuntimeEnvironment.getApplication(), 0, 0, UPDATED));
    }
}
