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
 * Use Web Proxy works over OkHttp only: on, the player is switched to it and the other engines are greyed out, with a note that says
 * where the proxy is. Off, the engine picked before is given back. It switched the engine unseen, the engine could be picked away from
 * OkHttp, and off it gave the device's own engine (SmartTube #6693).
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
        getTweaks().setEngineBeforeProxy(-1);
        // IPv6 not found to fail: it greys out every engine (see AppDialogUtil#createNetworkEngineCategory), as a test run before may
        // have left it
        ipv6Working().set(null, null);
    }

    @After
    public void tearDown() throws Exception {
        getTweaks().setPlayerDataSource(mSavedDataSource);
        getTweaks().setPreferredDnsType(mSavedDnsType);
        getGeneral().setProxyEnabled(mSavedProxy);
        getTweaks().setEngineBeforeProxy(-1);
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
    public void proxyOn_theOtherEnginesAreGreyedOut_withTheNoteLast() {
        getGeneral().setProxyEnabled(true);
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);

        List<OptionItem> engines = AppDialogUtil.createNetworkEngineCategory(getContext()).options;

        assertFalse(engines.get(0).isEnabled());
        assertFalse(engines.get(1).isEnabled());
        assertTrue("OkHttp", engines.get(2).isEnabled());
        assertTrue(engines.get(2).isSelected());

        OptionItem last = engines.get(engines.size() - 1);

        assertTrue("A note, last in the list", last.isNote());
        assertEquals(getContext().getString(R.string.setting_needs_other_off, getContext().getString(R.string.enable_web_proxy),
                getContext().getString(R.string.settings_system) + " > " + getContext().getString(R.string.settings_general) + " > "
                        + getContext().getString(R.string.network_settings), getContext().getString(R.string.player_network_stack)),
                String.valueOf(last.getTitle()));
    }

    @Test
    public void proxyOff_noEngineIsGreyedOut_noNote() {
        List<OptionItem> engines = AppDialogUtil.createNetworkEngineCategory(getContext()).options;

        assertEquals(3, engines.size());

        for (OptionItem engine : engines) {
            assertTrue(String.valueOf(engine.getTitle()), engine.isEnabled());
        }
    }

    /**
     * One the device's own isn't: that one was given
     */
    @Test
    public void proxyTurnedOn_switchesToOkHttp_andOff_givesBackTheEnginePicked() {
        int picked = Utils.getFasterDataSource() == PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT ? PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET
                : PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT;
        getTweaks().setPlayerDataSource(picked);

        proxyRow().onSelect(true);

        assertTrue(getGeneral().isProxyEnabled());
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP, getTweaks().getPlayerDataSource());

        proxyRow().onSelect(false);

        assertFalse(getGeneral().isProxyEnabled());
        assertEquals(picked, getTweaks().getPlayerDataSource());
        assertEquals("Given back once", -1, getTweaks().getEngineBeforeProxy());
    }

    /**
     * On from before the engine was kept: the device's own engine, as before
     */
    @Test
    public void proxyTurnedOff_noEngineKept_theDevicesOwn() {
        getGeneral().setProxyEnabled(true);
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);

        proxyRow().onSelect(false);

        assertEquals(Utils.getFasterDataSource(), getTweaks().getPlayerDataSource());
    }

    /**
     * The app's own DNS works over OkHttp only too
     */
    @Test
    public void proxyTurnedOff_withTheAppsOwnDns_keepsOkHttp() {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET);
        proxyRow().onSelect(true);
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);

        proxyRow().onSelect(false);

        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP, getTweaks().getPlayerDataSource());
    }

    /**
     * The system's DNS chosen gives the faster engine, but not while the proxy needs OkHttp
     */
    @Test
    public void theSystemsDnsChosen_whileProxyOn_keepsOkHttp() {
        getGeneral().setProxyEnabled(true);
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        GeneralSettingsPresenter.instance(getContext()).showDns();

        dnsRow(R.string.dns_system).onSelect(true);

        assertEquals(PlayerTweaksData.DNS_TYPE_SYSTEM, getTweaks().getPreferredDnsType());
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP, getTweaks().getPlayerDataSource());
    }

    /**
     * The Network card's row, as it's built now
     */
    private static OptionItem proxyRow() {
        return find(SettingsPanel.collect(rows -> GeneralSettingsPresenter.instance(getContext()).appendNetworkRows(rows)),
                getContext().getString(R.string.enable_web_proxy));
    }

    /**
     * Of the DNS card shown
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
