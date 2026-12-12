package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.google.android.exoplayer2.ExoPlayerFactory;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The AFR rows of the stats overlay: all of them with the AFR on, its status alone with it off. On Android 14, where each of them can
 * show (Match content frame rate and Surface frame rate from 12, Rate when panels close from 14).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class DebugInfoManagerAfrTest {
    private Activity mActivity;
    private SimpleExoPlayer mPlayer;
    private DebugInfoManager mManager;
    private boolean mSavedAfrEnabled;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mSavedAfrEnabled = PlayerData.instance(mActivity).isAfrEnabled();
        mPlayer = ExoPlayerFactory.newSimpleInstance(mActivity);
        mManager = new DebugInfoManager(new FrameLayout(mActivity), mPlayer, null);
    }

    @After
    public void tearDown() {
        mPlayer.release();
        PlayerData.instance(mActivity).setAfrEnabled(mSavedAfrEnabled);
    }

    @Test
    public void afrOff_itsStatusAlone() throws Exception {
        PlayerData.instance(mActivity).setAfrEnabled(false);

        appendAfrInfo();

        assertEquals(Arrays.asList("AFR status"), column("column1"));
        assertEquals(Arrays.asList("Disabled"), column("column2"));
    }

    @Test
    public void afrOn_allItsRows() throws Exception {
        PlayerData.instance(mActivity).setAfrEnabled(true);

        appendAfrInfo();

        assertEquals(Arrays.asList("AFR backend", "Match content frame rate", "AFR mode switch", "AFR frame rate", "Surface frame rate",
                "Rate when panels close", "AFR status"), column("column1"));
    }

    private void appendAfrInfo() throws Exception {
        Method append = DebugInfoManager.class.getDeclaredMethod("appendAfrInfo");
        append.setAccessible(true);
        append.invoke(mManager);
    }

    private List<String> column(String name) throws Exception {
        Field field = DebugInfoManager.class.getDeclaredField(name);
        field.setAccessible(true);
        ViewGroup column = (ViewGroup) field.get(mManager);
        List<String> texts = new ArrayList<>();

        for (int i = 0; i < column.getChildCount(); i++) {
            texts.add(((TextView) column.getChildAt(i)).getText().toString());
        }

        return texts;
    }
}
