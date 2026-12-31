package com.liskovsoft.smartyoutubetv2.tv.ui.modern.playback;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

/**
 * The labels over the seek bar of the modern player are on one line, also where the letters of a language make one of them taller
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernTimeRowTest {
    private View mRow;
    private TextView mCurrentTime;
    private TextView mEndingTime;
    private TextView mTotalTime;

    @Before
    public void setUp() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Modern_Player);
        FrameLayout root = new FrameLayout(activity);
        mRow = LayoutInflater.from(activity).inflate(R.layout.modern_playback_transport_row, root, false);
        root.addView(mRow);
        activity.setContentView(root);

        mCurrentTime = mRow.findViewById(R.id.current_time);
        mEndingTime = mRow.findViewById(R.id.ending_time);
        mTotalTime = mRow.findViewById(R.id.total_time);
        mCurrentTime.setText("0:14");
        mEndingTime.setText("Remaining: 10:20");
        mTotalTime.setText("10:34");
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void sameHeight_allAtTheTop() {
        assertEquals(0, mCurrentTime.getTop());
        assertEquals(0, mEndingTime.getTop());
        assertEquals(0, mTotalTime.getTop());
    }

    /**
     * The remaining time in Hebrew, and the live label of a stream: the current time stays where it is, they're on its line
     */
    @Test
    public void tallerLabel_onTheLineOfTheCurrentTime() {
        for (TextView label : new TextView[] {mEndingTime, mTotalTime}) {
            // What the font of the letters adds over them (no fonts here)
            label.setPadding(0, 2, 0, 0);
            shadowOf(Looper.getMainLooper()).idle();

            assertEquals(0, mCurrentTime.getTop());
            assertEquals(baseline(mCurrentTime), baseline(mEndingTime));
            assertEquals(baseline(mCurrentTime), baseline(mTotalTime));
        }
    }

    private static int baseline(TextView label) {
        return label.getTop() + label.getBaseline();
    }
}
