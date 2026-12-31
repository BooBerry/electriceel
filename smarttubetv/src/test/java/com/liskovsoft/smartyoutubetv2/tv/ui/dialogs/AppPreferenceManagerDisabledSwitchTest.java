package com.liskovsoft.smartyoutubetv2.tv.ui.dialogs;

import android.app.Application;
import android.content.Context;

import androidx.preference.Preference;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.Arrays;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The classic skin greys out a switch while the item it's disabled by is on, and again as that one changes, as the modern skin does:
 * two switches of a panel that can't be on together (see DeArrowSettingsPresenter#appendSwitches)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AppPreferenceManagerDisabledSwitchTest {
    @Test
    public void aSwitch_isGreyedOutWhileTheOneItsDisabledByIsOn_asThatOneChanges() {
        AppPreferenceManager manager = new AppPreferenceManager(getContext());
        OptionItem first = UiOptionItem.from("First", option -> {}, true);
        OptionItem second = UiOptionItem.from("Second", option -> {}, false);
        first.setDisabledBy(second);
        second.setDisabledBy(first);

        Preference firstSwitch = manager.createPreference(OptionCategory.singleSwitch(first));
        Preference secondSwitch = manager.createPreference(OptionCategory.singleSwitch(second));

        assertTrue(firstSwitch.isEnabled());
        assertFalse("Greyed out while the first is on", secondSwitch.isEnabled());

        // Turned off by its switch
        firstSwitch.callChangeListener(false);

        assertTrue("The first one off", secondSwitch.isEnabled());

        secondSwitch.callChangeListener(true);

        assertFalse("Greyed out while the second is on", firstSwitch.isEnabled());
    }

    /**
     * Changed under the switches (see AppDialogPresenter.onSettingsSynced): greyed out again as the states are shown again
     */
    @Test
    public void refreshStates_greysOutAgain() {
        AppPreferenceManager manager = new AppPreferenceManager(getContext());
        OptionItem first = UiOptionItem.from("First", option -> {}, false);
        OptionItem second = UiOptionItem.from("Second", option -> {}, false);
        second.setDisabledBy(first);
        Preference secondSwitch = manager.createPreference(OptionCategory.singleSwitch(second));

        assertTrue(secondSwitch.isEnabled());

        first.setSelected(true);
        manager.refreshStates();

        assertFalse(secondSwitch.isEnabled());
    }

    @Test
    public void aSwitchNotEnabled_isGreyedOut() {
        AppPreferenceManager manager = new AppPreferenceManager(getContext());
        OptionItem item = UiOptionItem.from("Item", option -> {}, false);
        item.setEnabled(false);

        assertFalse(manager.createPreference(OptionCategory.singleSwitch(item)).isEnabled());
    }

    /**
     * Nothing to pick in it, e.g. Network engine while something needs OkHttp
     */
    @Test
    public void aRadioListWithEachChoiceGreyedOut_isGreyedOut() {
        AppPreferenceManager manager = new AppPreferenceManager(getContext());
        OptionItem first = UiOptionItem.from("First", option -> {}, true);
        OptionItem second = UiOptionItem.from("Second", option -> {}, false);
        OptionCategory list = OptionCategory.radioList("List", Arrays.asList(first, second));
        first.setEnabled(false);

        assertTrue("One can be picked", manager.createPreference(list).isEnabled());

        second.setEnabled(false);

        assertFalse(manager.createPreference(list).isEnabled());
    }

    /**
     * E.g. Voice boost once Stable volume is on: its row, shown again with its description, is off too
     */
    @Test
    public void aSwitchTurnedOffByAnother_isShownOff() {
        AppPreferenceManager manager = new AppPreferenceManager(getContext());
        OptionItem item = UiOptionItem.from("Item", option -> {}, true);
        androidx.preference.TwoStatePreference preference =
                (androidx.preference.TwoStatePreference) manager.createPreference(OptionCategory.singleSwitch(item));
        preference.setChecked(true);

        item.setSelected(false);
        item.setDescription(item.getDescription());

        assertFalse(preference.isChecked());
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
