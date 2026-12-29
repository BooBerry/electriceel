package com.liskovsoft.smartyoutubetv2.common.misc;

import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

/**
 * Making a WebView gives every activity's resources a new implementation, with the display's metrics: the views made between the
 * poToken's WebView and the next resume had the display's size, the ones after it the app's (see MotherActivity#getResources)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MotherActivityDensityTest {
    private static final float DELTA = 0.001f;
    private ActivityController<HostActivity> mController;

    public static class HostActivity extends MotherActivity {}

    @Before
    public void setUp() {
        MotherActivity.invalidate();
        mController = Robolectric.buildActivity(HostActivity.class);
        mController.create().start().resume();
    }

    @After
    public void tearDown() {
        mController.pause();
        mController.destroy();
        MotherActivity.invalidate();
    }

    @Test
    public void theAppsDensityOutlivesNewResources() {
        HostActivity activity = mController.get();
        float density = MotherActivity.getCachedDisplayMetrics().density;
        assertEquals(density, activity.getResources().getDisplayMetrics().density, DELTA);

        setDisplayDensity(activity, density * 2, density * 2);

        assertEquals(density, activity.getResources().getDisplayMetrics().density, DELTA);
        assertEquals(density, activity.getResources().getDisplayMetrics().scaledDensity, DELTA);
    }

    /**
     * A display of the app's own density with a font scale: the app's text has none
     */
    @Test
    public void aFontScaleOfTheNewResourcesIsUndoneToo() {
        HostActivity activity = mController.get();
        float density = MotherActivity.getCachedDisplayMetrics().density;

        setDisplayDensity(activity, density, density * 1.3f);

        assertEquals(density, activity.getResources().getDisplayMetrics().scaledDensity, DELTA);
    }

    @Test
    public void textsMadeBeforeAndAfterAreOfOneSize() {
        HostActivity activity = mController.get();
        float density = MotherActivity.getCachedDisplayMetrics().density;
        float before = getTextSize(activity);

        setDisplayDensity(activity, density * 2, density * 2);

        assertEquals(before, getTextSize(activity), DELTA);
    }

    /**
     * What the WebView's load leaves: the display's own metrics in the activity's resources
     */
    private static void setDisplayDensity(HostActivity activity, float density, float scaledDensity) {
        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        metrics.density = density;
        metrics.scaledDensity = scaledDensity;
    }

    private static float getTextSize(HostActivity activity) {
        TextView view = new TextView(activity);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);

        return view.getTextSize();
    }
}
