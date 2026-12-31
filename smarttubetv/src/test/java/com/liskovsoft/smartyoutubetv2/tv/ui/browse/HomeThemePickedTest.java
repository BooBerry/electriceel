package com.liskovsoft.smartyoutubetv2.tv.ui.browse;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;

import androidx.test.platform.app.InstrumentationRegistry;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData.ColorScheme;
import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * A theme picked in the side panel over Home of the classic skin (Theme found by the search of its Settings section): Home is all
 * in it behind the panel, its sidebar too, drawn as if it was opened in it
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-xhdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
// The screen is drawn to compare its colors
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HomeThemePickedTest {
    private static final int DARK_GREY = 1;
    private static final int ELECTRIC_BLUE = 8;

    private ActivityController<BrowseActivity> mController;
    private BrowseActivity mHome;
    private int mSkinId;
    private ColorScheme mColorScheme;

    @Before
    public void setUp() {
        // A remote: the cards take the focus
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        mSkinId = getData().getSkinId();
        mColorScheme = getData().getColorScheme();
        getData().setSkinId(MainUIData.SKIN_CLASSIC);
        setScheme(DARK_GREY);
    }

    @After
    public void tearDown() {
        mController.close();
        getData().setSkinId(mSkinId);
        getData().setColorScheme(mColorScheme);
    }

    @Test
    public void homeAndItsSidebarAreAllInThePickedTheme() {
        open();
        Bitmap old = draw();
        mController.pause();

        // Twice: what the first one left isn't there for the second (e.g. on the back stack)
        pick(DARK_GREY, ELECTRIC_BLUE);
        // The edges of an icon are drawn a bit differently in the first screen that has it in a theme
        draw();
        pick(DARK_GREY, ELECTRIC_BLUE);
        assertEquals(View.VISIBLE, mHome.findViewById(android.R.id.content).getVisibility());
        mController.resume();
        idle();
        Bitmap picked = draw();
        assertFalse(picked.sameAs(old));
        openSidebar();
        Bitmap pickedSidebar = draw();

        mController.close();
        open();
        assertTrue("Home", draw().sameAs(picked));
        openSidebar();
        assertTrue("The sidebar", draw().sameAs(pickedSidebar));
    }

    private void open() {
        BrowsePresenter.instance(getContext()).selectSection(MediaGroup.TYPE_SETTINGS);
        mController = Robolectric.buildActivity(BrowseActivity.class).setup();
        mHome = mController.get();
        idle();
    }

    private void pick(int... schemeIds) {
        for (int schemeId : schemeIds) {
            setScheme(schemeId);
            MotherActivity.onThemePicked(getContext());
            idle();
        }
    }

    /**
     * Back from the cards goes to the sidebar, at the first press
     */
    private void openSidebar() {
        assertTrue(mHome.findViewById(R.id.main_frame).findFocus() != null);
        assertFalse(mHome.findViewById(R.id.browse_headers).hasFocus());

        mHome.onBackPressed();
        idle();

        assertTrue(mHome.findViewById(R.id.browse_headers).hasFocus());
        assertFalse(mHome.isFinishing());
    }

    private Bitmap draw() {
        View decor = mHome.getWindow().getDecorView();
        Bitmap bitmap = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        decor.draw(new Canvas(bitmap));
        return bitmap;
    }

    private static void setScheme(int schemeId) {
        for (ColorScheme scheme : getData().getColorSchemes()) {
            if (scheme.id == schemeId) {
                getData().setColorScheme(scheme);
                return;
            }
        }
        throw new IllegalArgumentException("No scheme " + schemeId);
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static MainUIData getData() {
        return MainUIData.instance(getContext());
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
