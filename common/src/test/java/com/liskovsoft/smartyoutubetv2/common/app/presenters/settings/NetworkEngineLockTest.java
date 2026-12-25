package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import android.text.TextUtils;

import com.liskovsoft.sharedutils.okhttp.OkHttpManager;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Network engine, in System - Network, is greyed out and shows OkHttp while something needs it: Use Web Proxy, a DNS of the app's own, or
 * IPv6 that failed its test once OkHttp is picked. The panel's last row says which. Another engine picked stays the player's when IPv6
 * fails.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class NetworkEngineLockTest {
    private int mSavedDataSource;
    private int mSavedDnsType;
    private boolean mSavedProxy;
    private boolean mSavedIpv6Test;

    @Before
    public void setUp() throws Exception {
        mSavedDataSource = getTweaks().getPlayerDataSource();
        mSavedDnsType = getTweaks().getPreferredDnsType();
        mSavedProxy = getGeneral().isProxyEnabled();
        mSavedIpv6Test = getTweaks().isIpv6TestEnabled();
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        getGeneral().setProxyEnabled(false);
        getTweaks().setIpv6TestEnabled(true);
        ipv6Working().set(null, null);
    }

    @After
    public void tearDown() throws Exception {
        getTweaks().setPlayerDataSource(mSavedDataSource);
        getTweaks().setPreferredDnsType(mSavedDnsType);
        getGeneral().setProxyEnabled(mSavedProxy);
        getTweaks().setIpv6TestEnabled(mSavedIpv6Test);
        ipv6Working().set(null, null);
        AppDialogPresenter.instance(getContext()).onFinish();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * The system's DNS with IPv4 first too: it's the default, and greyed the engine out for everyone
     */
    @Test
    public void nothingNeedsOkHttp_isNotLocked() {
        for (int dnsType : new int[] {PlayerTweaksData.DNS_TYPE_SYSTEM, PlayerTweaksData.DNS_TYPE_IPV4}) {
            getTweaks().setPreferredDnsType(dnsType);

            assertFalse("DNS " + dnsType, engines().isLocked());
            assertNull("DNS " + dnsType, lockNote(panel()));
        }
    }

    /**
     * The panel shown is built again as the test is turned off in it
     */
    @Test
    public void ipv6Failed_isLocked_tillTheTestIsTurnedOff() throws Exception {
        ipv6Working().set(null, false);
        GeneralSettingsPresenter.instance(getContext()).showNetwork();

        assertTrue(engines(shown()).isLocked());
        assertTrue(lockNote(shown()), lockNote(shown()).contains(getContext().getString(R.string.ipv6_test)));

        row(shown(), R.string.ipv6_test).onSelect(false);

        assertFalse(getTweaks().isIpv6TestEnabled());
        assertFalse(engines(shown()).isLocked());
        assertNull(lockNote(shown()));
    }

    /**
     * OkHttp picked in the panel shown while IPv6 fails: greyed out at once, not the next time it's opened
     */
    @Test
    public void okHttpPickedWhileIpv6Fails_isLocked() throws Exception {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
        ipv6Working().set(null, false);
        GeneralSettingsPresenter.instance(getContext()).showNetwork();

        assertFalse(engines(shown()).isLocked());

        engines(shown()).options.get(2).onSelect(true);

        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP, getTweaks().getPlayerDataSource());
        assertTrue(engines(shown()).isLocked());
    }

    /**
     * The row shows the engine picked again
     */
    @Test
    public void webProxyTurnedOff_showsTheEnginePicked() {
        getGeneral().setProxyEnabled(true);
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
        GeneralSettingsPresenter.instance(getContext()).showNetwork();

        assertTrue(engines(shown()).isLocked());
        assertTrue("OkHttp", engines(shown()).options.get(2).isSelected());

        row(shown(), R.string.enable_web_proxy).onSelect(false);

        assertFalse(engines(shown()).isLocked());
        assertTrue("Default", engines(shown()).options.get(0).isSelected());
    }

    /**
     * What goes over each: the app's own requests are OkHttp's whichever is picked, and the thumbnails the device's own
     */
    @Test
    public void theEnginesSayWhatTheyAreFor() {
        List<OptionItem> engines = engines().options;

        assertEquals("Default (videos, thumbnails) / OkHttp (browsing)", String.valueOf(engines.get(0).getTitle()));
        assertEquals("Cronet (videos) / OkHttp (browsing) / Default (thumbnails)", String.valueOf(engines.get(1).getTitle()));
        assertEquals("OkHttp (videos, browsing) / Default (thumbnails)", String.valueOf(engines.get(2).getTitle()));
        assertTrue("What the uses are", engines.get(3).isNote());
        assertTrue(String.valueOf(engines.get(3).getTitle()), String.valueOf(engines.get(3).getTitle()).contains("Default: "));
    }

    /**
     * The thumbnails are OkHttp's then, till the test is turned off, in the panel shown too
     */
    @Test
    public void ipv6Failed_theThumbnailsAreOkHttps() throws Exception {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
        ipv6Working().set(null, false);
        GeneralSettingsPresenter.instance(getContext()).showNetwork();
        List<OptionItem> engines = engines(shown()).options;

        assertEquals("Default (videos) / OkHttp (browsing, thumbnails)", String.valueOf(engines.get(0).getTitle()));
        assertEquals("Cronet (videos) / OkHttp (browsing, thumbnails)", String.valueOf(engines.get(1).getTitle()));
        assertEquals("OkHttp (videos, browsing, thumbnails)", String.valueOf(engines.get(2).getTitle()));

        row(shown(), R.string.ipv6_test).onSelect(false);

        assertEquals("Default (videos, thumbnails) / OkHttp (browsing)", String.valueOf(engines(shown()).options.get(0).getTitle()));
    }

    /**
     * It was a card of Player - General
     */
    @Test
    public void itsNotInThePlayerSettings() {
        for (SettingsItem item : PlayerGeneralSettingsPresenter.instance(getContext()).getItems(getContext())) {
            assertFalse(TextUtils.equals(getContext().getString(R.string.player_network_stack), item.title));
        }
    }

    /**
     * On again, it's not the old answer that counts: IPv6 is tested again
     */
    @Test
    public void ipv6TestTurnedOff_forgetsItsAnswer() throws Exception {
        ipv6Working().set(null, false);

        getTweaks().setIpv6TestEnabled(false);

        assertNull(ipv6Working().get(null));

        getTweaks().setIpv6TestEnabled(true);

        assertFalse(OkHttpManager.isIpv6Disabled());
        assertFalse(engines().isLocked());
    }

    /**
     * The app's own requests leave IPv6 out, the player's go over the engine chosen: it was put on OkHttp. Default, not Cronet, which
     * can't load under Robolectric.
     */
    @Test
    public void ipv6Failed_anotherEngineChosen_staysThePlayers() throws Exception {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
        ipv6Working().set(null, false);

        assertTrue("The app's own requests", OkHttpManager.isIpv6Disabled());
        assertEquals(Utils.NETWORK_ENGINE_DEFAULT, Utils.getEffectiveNetworkEngine(getContext()));
        assertNull(lockNote(panel()));

        for (OptionItem engine : engines().options) {
            assertTrue(String.valueOf(engine.getTitle()), engine.isEnabled());
        }

        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);

        assertTrue("The answer is kept", OkHttpManager.isIpv6Disabled());
        assertEquals(Utils.NETWORK_ENGINE_OKHTTP_NO_IPV6, Utils.getEffectiveNetworkEngine(getContext()));
        assertTrue(engines().isLocked());
    }

    @Test
    public void webProxy_isLocked() {
        getGeneral().setProxyEnabled(true);

        assertTrue(engines().isLocked());
        assertTrue(lockNote(panel()), lockNote(panel()).contains(getContext().getString(R.string.enable_web_proxy)));
    }

    @Test
    public void aDnsOfTheAppsOwn_isLocked() {
        for (int dnsType : new int[] {PlayerTweaksData.DNS_TYPE_GOOGLE, PlayerTweaksData.DNS_TYPE_CLOUDFLARE, PlayerTweaksData.DNS_TYPE_CUSTOM}) {
            getTweaks().setPreferredDnsType(dnsType);

            assertTrue("DNS " + dnsType, engines().isLocked());
            assertEquals(getContext().getString(R.string.setting_needs_other_picked, getContext().getString(R.string.dns_system),
                    getContext().getString(R.string.settings_system) + " > " + getContext().getString(R.string.settings_network) + " > "
                            + getContext().getString(R.string.settings_dns) + " > " + getContext().getString(R.string.dns_server), getContext().getString(R.string.player_network_stack)),
                    lockNote(panel()));
        }
    }

    /**
     * The DNS is a menu of its own in the card, not rows of it (was a card of the System settings)
     */
    @Test
    public void theDnsMenuIsInTheCard() {
        OptionItem dns = row(panel(), R.string.settings_dns);

        assertTrue(dns.isMenu());
        assertEquals(getContext().getString(R.string.dns_server), String.valueOf(SettingsPanel.collect(dns.getPanel()).get(0).title));
        assertNull(AppDialogPresenter.findItem(panel(), (category, option) ->
                TextUtils.equals(getContext().getString(R.string.dns_google), option.getTitle())));
        assertFalse(hasCard(SystemSectionSettingsPresenter.instance(getContext()).getItems(getContext()),
                getContext().getString(R.string.settings_dns)));
    }

    /**
     * E.g. of another profile: the DNS is every profile's, the engine each one's. Cronet was greyed out and still the one selected, and
     * the one used, around the DNS.
     */
    @Test
    public void cronetPicked_okHttpNeeded_isOnOkHttp_andShowsIt() {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET);
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);

        OptionCategory engines = engines();

        assertTrue(engines.isLocked());
        assertFalse("Cronet", engines.options.get(1).isSelected());
        assertTrue("OkHttp", engines.options.get(2).isSelected());
        assertEquals(Utils.NETWORK_ENGINE_OKHTTP, Utils.getEffectiveNetworkEngine(getContext()));

        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);

        assertFalse(engines().isLocked());
        assertTrue("The one picked again", engines().options.get(1).isSelected());
    }

    /**
     * It was a card of System - General
     */
    @Test
    public void itsCardIsInTheSystemSection() {
        String title = getContext().getString(R.string.settings_network);

        assertTrue(hasCard(SystemSectionSettingsPresenter.instance(getContext()).getItems(getContext()), title));
        assertFalse(hasCard(SystemGeneralSettingsPresenter.instance(getContext()).getItems(getContext()), title));
    }

    private static boolean hasCard(List<SettingsItem> items, String title) {
        for (SettingsItem item : items) {
            if (TextUtils.equals(title, item.title)) {
                return true;
            }
        }

        return false;
    }

    /**
     * The rows of the Network card, as they're built now
     */
    private static List<OptionCategory> panel() {
        return SettingsPanel.collect(rows -> GeneralSettingsPresenter.instance(getContext()).appendNetworkRows(rows));
    }

    /**
     * The rows of the panel shown
     */
    private static List<OptionCategory> shown() {
        return AppDialogPresenter.instance(getContext()).getCategories();
    }

    private static OptionCategory engines() {
        return engines(panel());
    }

    private static OptionCategory engines(List<OptionCategory> panel) {
        String title = getContext().getString(R.string.player_network_stack);

        for (OptionCategory category : panel) {
            if (TextUtils.equals(title, category.title)) {
                return category;
            }
        }

        throw new AssertionError("No row " + title);
    }

    /**
     * Why Network engine is greyed out: the panel's last row, null when it's the engine's
     */
    private static String lockNote(List<OptionCategory> panel) {
        OptionItem last = panel.get(panel.size() - 1).options.get(0);

        return last.isNote() ? String.valueOf(last.getTitle()) : null;
    }

    private static OptionItem row(List<OptionCategory> panel, int titleId) {
        String title = getContext().getString(titleId);
        OptionItem item = AppDialogPresenter.findItem(panel, (category, option) -> TextUtils.equals(title, option.getTitle()));

        if (item == null) {
            throw new AssertionError("No row " + title);
        }

        return item;
    }

    /**
     * What the IPv6 test found, null not tested (see OkHttpManager#isIpv6Disabled)
     */
    private static Field ipv6Working() throws Exception {
        Field field = Class.forName("com.liskovsoft.sharedutils.okhttp.Ipv6CheckDns").getDeclaredField("sIsIpv6Working");
        field.setAccessible(true);
        return field;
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
