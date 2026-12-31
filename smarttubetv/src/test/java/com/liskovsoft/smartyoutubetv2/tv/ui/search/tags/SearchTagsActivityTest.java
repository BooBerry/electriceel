package com.liskovsoft.smartyoutubetv2.tv.ui.search.tags;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

/**
 * With no results, the key toward the microphone takes the focus back to it: Left, Right in a right-to-left language
 * (Hebrew, Arabic), where the search bar is mirrored and the microphone is at its right. Left there goes on to the
 * search button instead of getting stuck on the settings one (#295)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class SearchTagsActivityTest {
    @Test
    @Config(qualifiers = "en-ldltr")
    public void leftReselectsTheMicrophoneInALeftToRightLanguage() {
        assertEquals("Left goes back to the microphone", KeyEvent.KEYCODE_DPAD_LEFT, SearchTagsActivity.micKey(window()));
    }

    @Test
    @Config(qualifiers = "iw-ldrtl")
    public void rightReselectsTheMicrophoneInARightToLeftLanguage() {
        assertEquals("Right goes back to the microphone", KeyEvent.KEYCODE_DPAD_RIGHT, SearchTagsActivity.micKey(window()));
    }

    /**
     * The window the activity reads the direction from, as in the language set
     */
    private static View window() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        shadowOf(Looper.getMainLooper()).idle(); // The first layout pass gives the window the language's direction
        return activity.getWindow().getDecorView();
    }
}
