package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Live indicator as a button is a switch of Setup player buttons (Player > Button options), off by default
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerSettingsLiveButtonTest {
    private PlayerTweaksData mData;
    private boolean mSavedEnabled;

    @Before
    public void setUp() {
        mData = PlayerTweaksData.instance(getContext());
        mSavedEnabled = mData.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
        mData.setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
    }

    @After
    public void tearDown() {
        if (mSavedEnabled) {
            mData.setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
        } else {
            mData.setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
        }
    }

    @Test
    public void aSwitchOfThePlayerButtonsOffByDefault() {
        OptionCategory buttons = playerButtons();
        OptionItem item = liveButton(buttons);

        assertEquals(OptionCategory.TYPE_CHECKBOX_LIST, buttons.type);
        assertTrue(item.isToggle());
        assertFalse(item.isSelected());
    }

    @Test
    public void turnedOnAndOff() {
        liveButton(playerButtons()).onSelect(true);
        assertTrue(mData.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE));
        assertTrue(liveButton(playerButtons()).isSelected());

        liveButton(playerButtons()).onSelect(false);
        assertFalse(mData.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE));
        assertFalse(liveButton(playerButtons()).isSelected());
    }

    private static OptionItem liveButton(OptionCategory buttons) {
        for (OptionItem item : buttons.options) {
            if ("Live indicator as a button".contentEquals(item.getTitle())) {
                return item;
            }
        }

        throw new AssertionError("Live indicator as a button");
    }

    private static OptionCategory playerButtons() {
        List<OptionCategory> categories = new ArrayList<>();
        PlayerSettingsPresenter.instance(getContext()).appendButtonsRows(categories::add);

        for (OptionCategory category : categories) {
            if (getContext().getString(R.string.player_buttons).contentEquals(category.title)) {
                return category;
            }
        }

        throw new AssertionError("Setup player buttons");
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
