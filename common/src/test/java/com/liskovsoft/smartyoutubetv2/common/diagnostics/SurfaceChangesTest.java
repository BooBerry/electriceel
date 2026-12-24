package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * GFPDXMFC #5: a codec threw in MediaCodec.stop as it was released for a new surface, and nothing told what had changed the surface
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SurfaceChangesTest {
    @After
    public void tearDown() {
        SurfaceChanges.reset();
    }

    @Test
    public void theLastChangesAreToldTheNewestFirst() {
        assertNull(SurfaceChanges.describe(1_000));

        SurfaceChanges.onChanged(0, 0, 10_000);
        SurfaceChanges.onChanged(1920, 1080, 11_200);

        assertEquals("1920x1080 0.2 s ago, none 1.4 s ago", SurfaceChanges.describe(11_400));
        // Too long before an error to be its
        assertNull(SurfaceChanges.describe(11_200 + SurfaceChanges.TOLD_MS + 1));
    }
}
