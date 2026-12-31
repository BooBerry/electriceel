package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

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
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The AFR rows of the stats overlay: all of them with the AFR on, its status alone with it off, at the overlay's end. On Android 14, where each of them can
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
        mManager = new DebugInfoManager(new FrameLayout(mActivity), mPlayer, new ExoPlayerInitializer(mActivity));
    }

    @After
    public void tearDown() {
        mPlayer.release();
        PlayerData.instance(mActivity).setAfrEnabled(mSavedAfrEnabled);
    }

    @Test
    public void afrOff_noRow() throws Exception {
        PlayerData.instance(mActivity).setAfrEnabled(false);

        appendAfrInfo();

        assertTrue(column("column1").isEmpty());
    }

    @Test
    public void afrOn_itsRowsWithAValue() throws Exception {
        PlayerData.instance(mActivity).setAfrEnabled(true);

        appendAfrInfo();

        List<String> all = Arrays.asList("AFR status", "AFR backend", "Match content frame rate", "AFR mode switch", "AFR frame rate",
                "Surface frame rate", "Rate when panels close");
        List<String> rows = column("column1");
        assertTrue(rows.toString(), rows.contains("Match content frame rate"));
        assertTrue(rows.toString(), all.containsAll(rows));
        assertFalse(column("column2").toString(), column("column2").contains("none"));
    }

    /**
     * With no mode asked for there's nothing to keep: "Not needed", in the full overlay only
     */
    @Test
    public void rateWhenPanelsClose_notWhenNotNeeded() throws Exception {
        PlayerData.instance(mActivity).setAfrEnabled(true);
        appendAfrInfo();
        assertFalse(column("column1").contains("Rate when panels close"));

        ReflectionHelpers.setField(mManager, "mIsFull", true);
        appendAfrInfo();
        assertTrue(column("column2").contains("Not needed"));
        ReflectionHelpers.setField(mManager, "mIsFull", false);

        int shown = Collections.frequency(column("column1"), "Rate when panels close");
        mActivity.getWindow().getAttributes().preferredDisplayModeId = 1;
        appendAfrInfo();
        assertEquals(shown + 1, Collections.frequency(column("column1"), "Rate when panels close"));
    }

    /**
     * Turning the AFR on or off adds or takes away rows at the overlay's end only: the ones above stay where they are
     */
    @Test
    public void afrOnOrOff_noRowAboveTheAddedOnesMoves() throws Exception {
        PlayerData.instance(mActivity).setAfrEnabled(false);
        update();
        List<String> off = column("column1");

        PlayerData.instance(mActivity).setAfrEnabled(true);
        update();
        List<String> on = column("column1");

        assertTrue(on.size() > off.size());
        assertEquals(off, on.subList(0, off.size()));
    }

    private void appendAfrInfo() throws Exception {
        Method append = DebugInfoManager.class.getDeclaredMethod("appendAfrInfo");
        append.setAccessible(true);
        append.invoke(mManager);
    }

    /**
     * The whole overlay, as each refresh makes it
     */
    private void update() throws Exception {
        Method update = DebugInfoManager.class.getDeclaredMethod("updateAndPost");
        update.setAccessible(true);
        update.invoke(mManager);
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
