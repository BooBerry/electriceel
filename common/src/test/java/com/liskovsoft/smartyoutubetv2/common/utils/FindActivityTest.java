package com.liskovsoft.smartyoutubetv2.common.utils;

import android.app.Activity;
import android.content.ContextWrapper;
import android.view.ContextThemeWrapper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * Utils#findActivity: the activity of a view's context, also when a theme wraps it, and none for a context without one
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FindActivityTest {
    private Activity mActivity;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    }

    @Test
    public void theActivityItself() {
        assertSame(mActivity, Utils.findActivity(mActivity));
    }

    /**
     * A themed view's context (e.g. a section's theme overlay)
     */
    @Test
    public void throughAThemeWrapper() {
        assertSame(mActivity, Utils.findActivity(new ContextThemeWrapper(mActivity, android.R.style.Theme_Black)));
    }

    @Test
    public void throughWrappersOfWrappers() {
        ContextWrapper wrapped = new ContextWrapper(new ContextThemeWrapper(mActivity, android.R.style.Theme_Black));

        assertSame(mActivity, Utils.findActivity(wrapped));
    }

    @Test
    public void noneForTheApplication() {
        assertNull(Utils.findActivity(RuntimeEnvironment.getApplication()));
        assertNull(Utils.findActivity(new ContextThemeWrapper(RuntimeEnvironment.getApplication(), android.R.style.Theme_Black)));
    }

    @Test
    public void noneForNull() {
        assertNull(Utils.findActivity(null));
    }
}
