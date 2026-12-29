package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.prefs.DebuggingData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SettingsLogTest {
    private boolean mSavedAfr;

    @Before
    public void setUp() {
        mSavedAfr = getPlayerData().isAfrEnabled();
        getPlayerData().setAfrEnabled(true);
        ShadowLooper.idleMainLooper();
        DebuggingData.instance(getContext()).setSettingsLogEnabled(true);
        ShadowLooper.idleMainLooper();
        SettingsLog.clear();
    }

    @After
    public void tearDown() {
        DebuggingData.instance(getContext()).setSettingsLogEnabled(false);
        getPlayerData().setAfrEnabled(mSavedAfr);
        ShadowLooper.idleMainLooper();
        SettingsLog.clear();
    }

    @Test
    public void aChangeIsRecordedWithWhatMadeItAndItsSave() throws Exception {
        getPlayerData().setAfrEnabled(false);
        ShadowLooper.idleMainLooper();

        List<String> lines = SettingsLog.readAll();

        assertEquals(lines.toString(), 2, lines.size());
        assertTrue(lines.get(0), lines.get(0).contains(" Saving video_player_data: 16: true -> false, by PlayerData.setAfrEnabled:"));
        assertTrue(lines.get(0), lines.get(0).contains(" < SettingsLogTest.aChangeIsRecordedWithWhatMadeItAndItsSave:"));
        assertTrue(lines.get(1), lines.get(1).contains(
                " AFR set: Off, was On, by PlayerData.setAfrEnabled:"));
    }

    /**
     * The settings read again (e.g. the account changed) before the change was saved: it's lost, and the log says so
     */
    @Test
    public void aChangeDroppedByAReloadIsRecorded() throws Exception {
        getPlayerData().setAfrEnabled(false);
        getPlayerData().onProfileChanged();

        assertTrue(getPlayerData().isAfrEnabled());
        List<String> lines = SettingsLog.readAll();
        assertTrue(lines.get(0), lines.get(0).endsWith(" Read again (account changed): AFR On, was Off"));
        assertTrue(lines.get(1), lines.get(1).contains(" Dropped, not saved yet: a change by PlayerData.setAfrEnabled:"));
    }

    @Test
    public void nothingIsRecordedWithTheLogOff() throws Exception {
        DebuggingData.instance(getContext()).setSettingsLogEnabled(false);

        getPlayerData().setAfrEnabled(false);
        getPlayerData().onProfileChanged();
        ShadowLooper.idleMainLooper();

        assertEquals(0, SettingsLog.readAll().size());
    }

    /**
     * Any other setting, one of the classes that save each value by its index too (see DataSaverBase)
     */
    @Test
    public void anotherSettingIsRecorded() throws Exception {
        boolean isShown = DebuggingData.instance(getContext()).isStartGraphShown();
        DebuggingData.instance(getContext()).setStartGraphShown(isShown); // the first save tells each value
        ShadowLooper.idleMainLooper();
        SettingsLog.clear();

        DebuggingData.instance(getContext()).setStartGraphShown(!isShown);
        ShadowLooper.idleMainLooper();
        List<String> lines = SettingsLog.readAll();
        DebuggingData.instance(getContext()).setStartGraphShown(isShown);
        ShadowLooper.idleMainLooper();

        assertEquals(lines.toString(), 1, lines.size());
        assertTrue(lines.get(0), lines.get(0).contains(" Saving DebuggingData: 7: "));
        assertTrue(lines.get(0), lines.get(0).contains(", by DebuggingData.setStartGraphShown:"));
    }

    /**
     * One save of both: neither is taken for the other's
     */
    @Test
    public void aSaveOfTwoChangesTellsBoth() throws Exception {
        boolean isResSwitch = getPlayerData().isAfrResSwitchEnabled();
        getPlayerData().setAfrResSwitchEnabled(!isResSwitch);
        getPlayerData().setAfrEnabled(false);
        ShadowLooper.idleMainLooper();
        String last = SettingsLog.readAll().get(0);
        getPlayerData().setAfrResSwitchEnabled(isResSwitch);

        assertTrue(last, last.contains(", by PlayerData.setAfrResSwitchEnabled:"));
        assertTrue(last, last.contains(" and PlayerData.setAfrEnabled:"));
    }

    @Test
    public void textsAndTheNumbersOfTheGeneralSettingsArentTold() {
        String oldData = Helpers.mergeData("secret", 1234, true, null, 5);
        String newData = Helpers.mergeData("other", 4321, false, "added", 5);

        assertEquals("0: text -> text, 1: 1234 -> 4321, 2: true -> false, 3: none -> text",
                SettingsLog.describeChanges(oldData, newData, true));
        assertEquals("0: text -> text, 1: text -> text, 2: true -> false, 3: none -> text",
                SettingsLog.describeChanges(oldData, newData, false));
        assertNull(SettingsLog.describeChanges(oldData, oldData, true));
        assertEquals("0: none -> 0, 1: none -> 0, 2: none -> 0, 3: none -> 0, 4: none -> 0, 5: none -> 0, 6: none -> 0, 7: none -> 0"
                + " and 2 more", SettingsLog.describeChanges(null, Helpers.mergeData(0, 0, 0, 0, 0, 0, 0, 0, 0, 0), true));
    }

    @Test
    public void onlyTheLastOnesAreKept() throws Exception {
        String filler = new String(new char[400]).replace('\0', 'x');

        for (int i = 0; i < SettingsLog.MAX_LINES * 2; i++) {
            SettingsLog.record(filler + i);
        }

        List<String> lines = SettingsLog.readAll();

        assertEquals(SettingsLog.MAX_LINES, lines.size());
        assertTrue(lines.get(0).endsWith("x" + (SettingsLog.MAX_LINES * 2 - 1)));
    }

    @Test
    public void aLambdaIsToldAsItsMethod() {
        assertEquals("Controller.createList:12 < Item.onSelect:3", SettingsLog.describeSource(new StackTraceElement[] {
                new StackTraceElement(SettingsLog.class.getName(), "getSource", "SettingsLog.java", 1),
                new StackTraceElement("com.liskovsoft.Controller", "lambda$createList$4", "Controller.java", 12),
                new StackTraceElement("android.os.Handler", "dispatchMessage", "Handler.java", 9),
                new StackTraceElement("com.liskovsoft.Item", "onSelect", "Item.java", 3)}));
        assertEquals("unknown", SettingsLog.describeSource(new StackTraceElement[0]));
    }

    private static PlayerData getPlayerData() {
        return PlayerData.instance(getContext());
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
