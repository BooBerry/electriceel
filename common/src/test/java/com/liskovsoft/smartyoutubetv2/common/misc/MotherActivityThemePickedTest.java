package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;

import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData.ColorScheme;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

/**
 * A theme picked in the settings panel, for the screen visible behind it (see MotherActivity#onThemePicked)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MotherActivityThemePickedTest {
    private static final int FIRST = 1;
    private static final int SECOND = 2;

    private ActivityController<? extends HostActivity> mController;
    private ColorScheme mColorScheme;

    /**
     * It has only its background to show in the new theme
     */
    public static class HostActivity extends MotherActivity {
        View mContent;
        int mRecreated;

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            initContent();
        }

        void initContent() {
            mContent = new Button(this);
            mContent.setFocusableInTouchMode(true);
            setContentView(mContent);
        }

        @Override
        public void recreate() {
            mRecreated++;
        }
    }

    public static class InPlaceActivity extends HostActivity {
        @Override
        protected boolean recreateContent() {
            initContent();
            return true;
        }
    }

    @Before
    public void setUp() {
        mColorScheme = getData().getColorScheme();
        setScheme(FIRST);
    }

    @After
    public void tearDown() {
        mController.close();
        getData().setColorScheme(mColorScheme);
    }

    @Test
    public void contentMadeAgainIsShownAndKept() {
        HostActivity activity = openBehindPanel(InPlaceActivity.class);

        for (int scheme : new int[] {SECOND, FIRST, SECOND}) {
            View old = activity.mContent;

            pick(scheme);

            assertNotSame(old, activity.mContent);
            assertTrue(isShown(activity));
            assertTrue("The focus isn't lost with the old content", activity.mContent.hasFocus());
        }

        mController.resume();

        assertEquals(0, activity.mRecreated);
        assertTrue(isShown(activity));
    }

    @Test
    public void contentThatIsNotMadeAgainIsHiddenUntilTheScreenIsRecreated() {
        HostActivity activity = openBehindPanel(HostActivity.class);

        pick(SECOND);

        assertFalse(isShown(activity));
        assertEquals("Not under the panel", 0, activity.mRecreated);

        mController.resume();

        assertEquals(1, activity.mRecreated);
    }

    /**
     * The theme is the one the screen was made in, but its content is hidden: it stayed so once the panel was closed
     */
    @Test
    public void hiddenScreenIsRecreatedInTheThemePickedBackToo() {
        HostActivity activity = openBehindPanel(HostActivity.class);

        pick(SECOND);
        pick(FIRST);
        mController.resume();

        assertEquals(1, activity.mRecreated);
    }

    @Test
    public void screenIsKeptWithNoThemePicked() {
        HostActivity activity = openBehindPanel(HostActivity.class);

        MotherActivity.onThemePicked(getContext());
        mController.resume();

        assertTrue(isShown(activity));
        assertEquals(0, activity.mRecreated);
    }

    private <T extends HostActivity> T openBehindPanel(Class<T> activityClass) {
        ActivityController<T> controller = Robolectric.buildActivity(activityClass).setup();
        mController = controller;
        controller.pause();
        return controller.get();
    }

    private static boolean isShown(HostActivity activity) {
        return activity.findViewById(android.R.id.content).getVisibility() == View.VISIBLE;
    }

    private static void pick(int schemeId) {
        setScheme(schemeId);
        MotherActivity.onThemePicked(getContext());
    }

    private static void setScheme(int schemeId) {
        List<ColorScheme> schemes = getData().getColorSchemes();

        for (ColorScheme scheme : schemes) {
            if (scheme.id == schemeId) {
                getData().setColorScheme(scheme);
                return;
            }
        }

        throw new IllegalArgumentException("No scheme " + schemeId);
    }

    private static MainUIData getData() {
        return MainUIData.instance(getContext());
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
