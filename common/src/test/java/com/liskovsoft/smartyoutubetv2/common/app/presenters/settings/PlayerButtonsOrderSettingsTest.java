package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.app.Activity;
import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarServiceTesting;
import com.liskovsoft.smartyoutubetv2.common.misc.SkinTraits;
import com.liskovsoft.smartyoutubetv2.common.misc.Skins;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerButtons;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Order of the player buttons: the lists of the modern player are named by the side their buttons are on, the other one in a
 * right-to-left language, where the player mirrors them (#288)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerButtonsOrderSettingsTest {
    private static final int SKIN = 98;

    /**
     * The panels made the sidebar: dropped, or it writes its sidebar into the profiles of the tests run after this one (as
     * SettingsTogglesTest)
     */
    @After
    public void tearDown() {
        Skins.setProvider(null);
        SidebarServiceTesting.reset();
    }

    @Test
    public void modernPlayer_leftToRight() {
        useModernPlayer();

        assertEquals(names(R.string.player_buttons_left, R.string.player_buttons_social, R.string.player_buttons_right), titles());
        assertFirstButton(R.string.player_buttons_left, PlayerTweaksData.PLAYER_BUTTON_OPEN_CHANNEL);
        assertFirstButton(R.string.player_buttons_right, PlayerTweaksData.PLAYER_BUTTON_HIGH_QUALITY);
    }

    @Test
    @Config(qualifiers = "iw-ldrtl")
    public void modernPlayer_hebrew() {
        assertSidesMirrored("צד ימין", "צד שמאל");
    }

    @Test
    @Config(qualifiers = "ar-ldrtl")
    public void modernPlayer_arabic() {
        assertSidesMirrored("الجانب الأيمن", "الجانب الأيسر");
    }

    /**
     * Its rows aren't sides
     */
    @Test
    @Config(qualifiers = "iw-ldrtl")
    public void classicPlayer_sameNamesInHebrew() {
        assertEquals(names(R.string.player_buttons_top_row, R.string.player_buttons_bottom_row), titles());
    }

    /**
     * @param right the name of the right side in the language, the one of the avatar's list
     */
    private static void assertSidesMirrored(String right, String left) {
        useModernPlayer();

        assertEquals(right, getContext().getString(R.string.player_buttons_right));
        assertEquals(left, getContext().getString(R.string.player_buttons_left));
        // The same lists in the same order, from the start
        assertEquals(names(R.string.player_buttons_right, R.string.player_buttons_social, R.string.player_buttons_left), titles());
        assertFirstButton(R.string.player_buttons_right, PlayerTweaksData.PLAYER_BUTTON_OPEN_CHANNEL);
        assertFirstButton(R.string.player_buttons_left, PlayerTweaksData.PLAYER_BUTTON_HIGH_QUALITY);
    }

    private static void assertFirstButton(int titleResId, long button) {
        for (OptionCategory category : orderLists()) {
            if (getContext().getString(titleResId).equals(String.valueOf(category.title))) {
                assertEquals(getContext().getString(PlayerButtons.getTitle(button)), String.valueOf(category.options.get(0).getTitle()));
                return;
            }
        }

        throw new AssertionError("No list " + getContext().getString(titleResId));
    }

    private static List<String> titles() {
        List<String> result = new ArrayList<>();

        for (OptionCategory category : orderLists()) {
            result.add(String.valueOf(category.title));
        }

        return result;
    }

    private static List<String> names(int... resIds) {
        List<String> result = new ArrayList<>();

        for (int resId : resIds) {
            result.add(getContext().getString(resId));
        }

        return result;
    }

    /**
     * What the Order of the player buttons button of Button options opens
     */
    private static List<OptionCategory> orderLists() {
        String title = getContext().getString(R.string.player_buttons_order);

        for (OptionCategory category : SettingsPanel.collect(rows -> PlayerSettingsPresenter.instance(getContext()).appendButtonsRows(rows))) {
            for (OptionItem item : category.options) {
                if (title.equals(String.valueOf(item.getTitle()))) {
                    List<OptionCategory> lists = SettingsPanel.collect(item.getPanel());
                    assertTrue(!lists.isEmpty());
                    return lists;
                }
            }
        }

        throw new AssertionError("No " + title);
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }

    private static void useModernPlayer() {
        // The classic traits but for the player
        SkinTraits traits = (SkinTraits) Proxy.newProxyInstance(SkinTraits.class.getClassLoader(), new Class<?>[] {SkinTraits.class},
                (proxy, method, args) -> method.getName().equals("hasModernPlayer") ? (Object) true : method.invoke(SkinTraits.CLASSIC, args));

        Skins.setProvider(new Skins.Provider() {
            @Override
            public List<Integer> getSkinIds() {
                return Collections.singletonList(SKIN);
            }

            @Override
            public int getSkinNameResId(int skinId) {
                return 0;
            }

            @Override
            public int getAppliedSkinId() {
                return SKIN;
            }

            @Override
            public int getAppliedLookId() {
                return SKIN;
            }

            @Override
            public SkinTraits getTraits(int skinId) {
                return traits;
            }

            @Override
            public void applyPickedSkin(Context context) {
            }

            @Override
            public boolean isPickedSkinInPlace(Context context) {
                return true;
            }

            @Override
            public boolean replace(Activity activity) {
                return false;
            }
        });
    }
}
