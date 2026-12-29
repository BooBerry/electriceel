package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import android.text.TextUtils;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Use Web Proxy works over OkHttp only: on, the player uses it and the engines are greyed out, with a note that says where the proxy
 * is. Off, the engine picked is used again. It switched the engine unseen, the engine could be picked away from OkHttp, and off it gave
 * the device's own engine (SmartTube #6693).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class WebProxyEngineTest {
    private int mSavedDataSource;
    private int mSavedDnsType;
    private boolean mSavedProxy;
    private Object mSavedIpv6Working;

    @Before
    public void setUp() throws Exception {
        mSavedDataSource = getTweaks().getPlayerDataSource();
        mSavedDnsType = getTweaks().getPreferredDnsType();
        mSavedProxy = getGeneral().isProxyEnabled();
        mSavedIpv6Working = ipv6Working().get(null);
        getGeneral().setProxyEnabled(false);
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        // IPv6 not found to fail: it greys out every engine too (see AppDialogUtil#createNetworkEngineCategory), as a test run before
        // may have left it
        ipv6Working().set(null, null);
    }

    @After
    public void tearDown() throws Exception {
        getTweaks().setPlayerDataSource(mSavedDataSource);
        getTweaks().setPreferredDnsType(mSavedDnsType);
        getGeneral().setProxyEnabled(mSavedProxy);
        ipv6Working().set(null, mSavedIpv6Working);
        AppDialogPresenter.instance(getContext()).onFinish();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * What the IPv6 test found (see OkHttpManager#isIpv6Disabled), as ErrorFixerControllerTest sets it
     */
    private static Field ipv6Working() throws Exception {
        Field field = Class.forName("com.liskovsoft.sharedutils.okhttp.Ipv6CheckDns").getDeclaredField("sIsIpv6Working");
        field.setAccessible(true);
        return field;
    }

    @Test
    public void proxyOn_theEnginesAreGreyedOut_withTheNoteLast() {
        getGeneral().setProxyEnabled(true);
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET);

        OptionCategory category = AppDialogUtil.createNetworkEngineCategory(getContext(), () -> {});
        List<OptionItem> engines = category.options;

        assertTrue("Nothing to pick: its row is greyed out too", category.isLocked());
        assertFalse(engines.get(0).isEnabled());
        assertFalse(engines.get(1).isEnabled());
        assertFalse("Picked, but not what's used", engines.get(1).isSelected());
        assertFalse(engines.get(2).isEnabled());
        assertTrue("OkHttp, the one used", engines.get(2).isSelected());

        OptionItem last = engines.get(engines.size() - 1);

        assertTrue("A note, last in the list", last.isNote());
        assertEquals(getContext().getString(R.string.setting_needs_other_off, getContext().getString(R.string.enable_web_proxy),
                getContext().getString(R.string.settings_system) + " > "
                        + getContext().getString(R.string.settings_network), getContext().getString(R.string.player_network_stack)),
                String.valueOf(last.getTitle()));
    }

    @Test
    public void proxyOff_noEngineIsGreyedOut_noNoteOfTheProxy() {
        List<OptionItem> engines = AppDialogUtil.createNetworkEngineCategory(getContext(), () -> {}).options;

        assertEquals("The engines, and the note on what goes over them", 4, engines.size());

        for (OptionItem engine : engines) {
            assertTrue(String.valueOf(engine.getTitle()), engine.isEnabled());
        }
    }

    @Test
    public void proxyTurnedOn_thePlayerUsesOkHttp_andOff_theEnginePicked() {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET);

        proxyRow().onSelect(true);

        assertTrue(getGeneral().isProxyEnabled());
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP, Utils.getPlayerDataSource(getContext()));

        proxyRow().onSelect(false);

        assertFalse(getGeneral().isProxyEnabled());
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET, Utils.getPlayerDataSource(getContext()));
    }

    /**
     * The app's own DNS works over OkHttp only too
     */
    @Test
    public void proxyTurnedOff_withTheAppsOwnDns_staysOnOkHttp() {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET);
        proxyRow().onSelect(true);
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);

        proxyRow().onSelect(false);

        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP, Utils.getPlayerDataSource(getContext()));
    }

    /**
     * The system's DNS chosen: the engine picked is used again, but not while the proxy needs OkHttp
     */
    @Test
    public void theSystemsDnsChosen_whileProxyOn_staysOnOkHttp() {
        getGeneral().setProxyEnabled(true);
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET);
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        GeneralSettingsPresenter.instance(getContext()).showDns(0);

        dnsRow(R.string.dns_system).onSelect(true);

        assertEquals(PlayerTweaksData.DNS_TYPE_SYSTEM, getTweaks().getPreferredDnsType());
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP, Utils.getPlayerDataSource(getContext()));

        getGeneral().setProxyEnabled(false);

        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET, Utils.getPlayerDataSource(getContext()));
    }

    /**
     * The Network card's row, as it's built now
     */
    private static OptionItem proxyRow() {
        return find(SettingsPanel.collect(rows -> GeneralSettingsPresenter.instance(getContext()).appendNetworkRows(rows)),
                getContext().getString(R.string.enable_web_proxy));
    }

    /**
     * Of the DNS menu shown
     */
    private static OptionItem dnsRow(int titleId) {
        return find(AppDialogPresenter.instance(getContext()).getCategories(), getContext().getString(titleId));
    }

    private static OptionItem find(List<OptionCategory> categories, String title) {
        for (OptionCategory category : categories) {
            if (category.options == null) {
                continue;
            }

            for (OptionItem item : category.options) {
                if (TextUtils.equals(title, item.getTitle())) {
                    return item;
                }
            }
        }

        throw new AssertionError("No row " + title);
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }

    private static PlayerTweaksData getTweaks() {
        return PlayerTweaksData.instance(getContext());
    }

    private static GeneralData getGeneral() {
        return GeneralData.instance(getContext());
    }
}
