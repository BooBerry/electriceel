package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.misc.WeakHashSet;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.sharedutils.prefs.SharedPreferencesBase;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarService;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SettingsLog;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager.AccountChangeListener;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class AppPrefs extends SharedPreferencesBase implements AccountChangeListener {
    private static final String TAG = AppPrefs.class.getSimpleName();
    private static final String PREFS_DIR = "app_prefs";
    @SuppressLint("StaticFieldLeak")
    private static AppPrefs sInstance;
    private static final String ANONYMOUS_PROFILE_NAME = "anonymous";
    /**
     * The removed "Use separate settings per each account": off, every account used the shared settings
     */
    private static final String MULTI_PROFILES = "multi_profiles";
    private static final String STATE_UPDATER_DATA = "state_updater_data";
    private static final String CHANNEL_GROUP_DATA = "channel_group_data";
    public static final String SIDEBAR_DATA = "sidebar_data";
    /**
     * Electric Eel's settings of the sidebar (see SidebarService): kept apart from {@link #SIDEBAR_DATA}, where SmartTube adds its own
     */
    public static final String SIDEBAR_OPTIONS_DATA = "sidebar_options_data";
    static final String HOME_SCREEN_PLAYLISTS_DATA = "home_screen_playlists_data";
    static final String HOME_SCREEN_CHANNELS_DATA = "home_screen_channels_data";
    private static final String VIEW_MANAGER_DATA = "view_manager_data";
    private static final String WEB_PROXY_URI = "web_proxy_uri";
    private static final String WEB_PROXY_ENABLED = "web_proxy_enabled";
    private static final String LAST_PROFILE_NAME = "last_profile_name";
    private static final String SHARED_SETTINGS_PROFILE_NAME = "shared_settings_profile_name";
    /**
     * The profiles that got a copy of the one they shared (see copySharedProfiles)
     */
    private static final String COPIED_PROFILE_NAMES = "copied_profile_names";
    /**
     * The profile that takes the settings of a backup restored without an account, at the next start (see takeRestoredSettings).
     * A data file of its own: it's written while the preferences in memory are the ones the restore replaced.
     */
    private static final String RESTORED_SETTINGS_PROFILE_NAME = "restored_settings_profile_name";
    /**
     * The settings each account has its own of (see getProfileData): a new kind of them goes here too, to be copied
     */
    private static final String[] PROFILE_DATA_KEYS = {
            MainUIData.MAIN_UI_DATA, MainUIData.CARD_BADGES_DATA, GeneralData.GENERAL_DATA, PlayerData.VIDEO_PLAYER_DATA, PlayerData.AFR_KEEP_MODE_DATA, PlayerData.AFR_SKIP_RATES_DATA, PlayerData.AUTO_MAX_SIZE_DATA, PlayerData.AUTO_AUDIO_DATA, PlayerData.AUDIO_COPIES_DATA, PlaybackRules.CHANNEL_RULES_DATA, PlaybackRules.NIGHT_MODE_DATA, PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA,
            PlayerTweaksData.PLAYER_BUTTONS_ADDED_DATA, PlayerTweaksData.PLAYER_BUTTONS2_DATA, PlayerTweaksData.PLAYER_BUTTONS2_ADDED_DATA,
            PlayerTweaksData.LIVE_BUTTON_DATA, PlayerTweaksData.AUDIO_BUTTON_DATA, PlayerTweaksData.KEEP_AUDIO_ALIVE_DATA, PlayerTweaksData.DECODER_FALLBACK_DATA, PlayerTweaksData.SHORTS_POSITION_DATA, PlayerTweaksData.PLAYER_BADGES_DATA,
            PlayerTweaksData.SEEKBAR_FOCUS_DATA, PlayerTweaksData.HOLD_STATS_DATA,
            PlayerTweaksData.LIVE_BUFFER_DATA, PlayerTweaksData.START_BUFFER_DATA, PlayerTweaksData.RESUME_BACK_DATA, PlayerTweaksData.NOT_TUNNELED_DATA,
            PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA, PlayerTweaksData.PLAYER_ENGINE_DATA, PlayerTweaksData.PLAYER_PLACES_DATA,
            PlayerClockData.class.getSimpleName(), MostReplayedData.class.getSimpleName(), AutoChaptersData.class.getSimpleName(),
            AutoDubsData.class.getSimpleName(),
            LocaleData.LOCALE_DATA, BlockedChannelData.BLOCKED_CHANNEL_DATA, KeywordFilterData.KEYWORD_FILTER_DATA, FilterExclusionData.FILTER_EXCLUSION_DATA,
            CollaborationsData.class.getSimpleName(), TopChannelsData.class.getSimpleName(), ExploreTopicsData.class.getSimpleName(),
            ShowsData.class.getSimpleName(), StreamedData.class.getSimpleName(), WatchLaterData.class.getSimpleName(), MusicAutoplayData.class.getSimpleName(),
            MembersData.class.getSimpleName(),
            OldVideosData.class.getSimpleName(), DurationData.class.getSimpleName(), ViewsData.class.getSimpleName(),
            AiSListFilterData.class.getSimpleName(), SponsorBlockData.SPONSOR_BLOCK_DATA,
            HideContentData.HIDE_CONTENT_DATA, DeArrowData.class.getSimpleName(), SearchData.SEARCH_DATA, SearchData.SECTION_SEARCH_DATA, SIDEBAR_OPTIONS_DATA,
            DuplicatesData.class.getSimpleName(), CensoredWordsData.class.getSimpleName(), SentenceSubtitlesData.class.getSimpleName(),
            SecondSubtitlesData.class.getSimpleName(),
            CaptionStylesData.class.getSimpleName(), ChannelGroupFilterData.class.getSimpleName(),
            OpenedVideosData.class.getSimpleName(), CategoryFilterData.MUSIC_KEY, CategoryFilterData.GAMING_KEY,
            CategoryFilterData.SPORTS_KEY, CategoryFilterData.NEWS_KEY, CategoryFilterData.TECH_KEY
    };
    private String mBootResolution;
    /**
     * The selected profile had no settings of its own when it was selected (see isNewProfile)
     */
    private boolean mIsNewProfile;
    private final WeakHashSet<ProfileChangeListener> mListeners = new WeakHashSet<>();

    public interface ProfileChangeListener {
        void onProfileChanged();

        /**
         * The selected profile is told again: e.g. another account was removed. What it has not saved yet is still its own.
         */
        default void onProfileSelectedAgain() {
            onProfileChanged();
        }

        /**
         * The settings of another account were copied to the current one (see copyProfileData)
         */
        default void onProfileDataCopied() {
            onProfileChanged();
        }

        /**
         * Saves the values still waiting to be saved: the storage sync is about to change the files (see StorageSync)
         */
        default void persistPendingData() {
        }

        /**
         * The storage sync changed these data keys of the selected profile (see StorageSync): a listener that keeps one of
         * them reads it again
         */
        default void onProfileDataSynced(Set<String> keys) {
        }
    }

    private AppPrefs(Context context) {
        //super(context, R.xml.app_prefs); // IndexOutOfBoundsException on Google Streamer
        super(context);

        initProfiles();
    }

    private void initProfiles() {
        migrateSharedSettings();
        migrateToProfileData(AiSListFilterData.class.getSimpleName());
        migrateToProfileData(SponsorBlockData.SPONSOR_BLOCK_DATA);
        migrateToProfileData(DeArrowData.class.getSimpleName());
        migrateToProfileData(SearchData.SEARCH_DATA);
        initSharedSettingsProfile();
        MediaServiceManager.instance().addAccountListener(this);
        initAccountProfile();
        // Before the owners of the settings read them: one that saves its defaults at once would make the profile look used
        mIsNewProfile = !hasProfileData();
        migrateHiddenStreams();
    }

    /**
     * Hide streams from Subscriptions of Hide content is part of Streamed or Live now (Hide or mark content).
     * The current account had it checked: Streamed or Live hides streams in Subscriptions, unless its mode was picked already,
     * then it stays as it was set. Run on the account's settings before their owners read them.
     *
     * @return the keys of the settings it changed
     */
    Set<String> migrateHiddenStreams() {
        String hideContent = HideContentData.removeHiddenStreams(getProfileData(HideContentData.HIDE_CONTENT_DATA));

        if (hideContent == null) {
            return Collections.emptySet();
        }

        Set<String> keys = new LinkedHashSet<>();
        String streamedKey = StreamedData.class.getSimpleName();
        String streamed = StreamedData.hideInSubscriptions(getProfileData(streamedKey));

        if (streamed != null) {
            setProfileData(streamedKey, streamed);
            keys.add(streamedKey);
        }

        setProfileData(HideContentData.HIDE_CONTENT_DATA, hideContent);
        keys.add(HideContentData.HIDE_CONTENT_DATA);

        return keys;
    }

    /**
     * The accounts with the same name shared the profile named after them: each has its own now (see Account.getProfileName),
     * the selected account's from the start
     */
    private void initAccountProfile() {
        // The accounts are kept in it
        GlobalPreferences.instance(getContext());

        copySharedProfiles(MediaServiceManager.instance().getAccounts());

        Account account = MediaServiceManager.instance().getSelectedAccount();

        takeRestoredSettings(account);

        if (account != null) {
            selectProfile(account);
        }
    }

    /**
     * A backup made without an account was restored while this account was selected, and the account stayed (see
     * setRestoredSettingsProfile): the backup's settings, the ones of no account, become the account's own, in place of the ones
     * it had. Once, before its profile is selected: the profile in use is still the backup's. Not its Home screen channels: the
     * launcher would show each channel twice.
     *
     * @param account the selected one
     */
    @VisibleForTesting
    void takeRestoredSettings(@Nullable Account account) {
        File marker = getDataFile(RESTORED_SETTINGS_PROFILE_NAME);
        String to = FileHelpers.getFileContents(marker);

        if (to == null) {
            return;
        }

        FileHelpers.delete(marker);

        String from = getProfileName();

        if (account == null || !to.equals(getProfileName(account)) || to.equals(from)) {
            return;
        }

        for (String key : getProfileKeys()) {
            if (HOME_SCREEN_PLAYLISTS_DATA.equals(key) || HOME_SCREEN_CHANNELS_DATA.equals(key)) {
                continue;
            }

            // As the backup's profile read it (see getProfileData)
            String fromKey = getProfileKey(key);
            String data = getData(fromKey);

            if (TextUtils.isEmpty(data) && !fromKey.equals(key) && isProfileDataKey(key) && isSharedSettingsProfile()) {
                data = getData(key);
            }

            // Empty: the defaults
            setData(to + "_" + key, data != null ? data : "");
        }
    }

    /**
     * A backup made without an account is restored while the account of the profile is selected, and the account stays: its
     * settings become the account's when the app starts again (see takeRestoredSettings). Written as the restored files are, not
     * to the preferences: the ones in memory are the ones the restore replaced.
     */
    public void setRestoredSettingsProfile(String profileName) {
        FileHelpers.stringToFileAtomic(profileName, getDataFile(RESTORED_SETTINGS_PROFILE_NAME));
    }

    /**
     * An account that shared the profile named after it with the others of its name gets a copy of it, once
     * (see Account.getSharedProfileName). Not its home screen channels: the launcher would show each channel twice.
     */
    void copySharedProfiles(@Nullable List<Account> accounts) {
        if (accounts == null) {
            return;
        }

        Set<String> copied = new LinkedHashSet<>();
        String[] copiedNames = Helpers.splitArray(getString(COPIED_PROFILE_NAMES, null));

        if (copiedNames != null) {
            Collections.addAll(copied, copiedNames);
        }

        for (Account account : accounts) {
            String from = account != null ? account.getSharedProfileName() : null;
            String to = account != null ? account.getProfileName() : null;

            if (from == null || to == null || from.equals(to) || copied.contains(to)) {
                continue;
            }

            boolean isFromSharedSettingsProfile = from.equals(getString(SHARED_SETTINGS_PROFILE_NAME, null));

            for (String key : getProfileKeys()) {
                if (HOME_SCREEN_PLAYLISTS_DATA.equals(key) || HOME_SCREEN_CHANNELS_DATA.equals(key)) {
                    continue;
                }

                String data = getData(from + "_" + key);

                // The shared settings are its own too (see getProfileData)
                if (TextUtils.isEmpty(data) && isFromSharedSettingsProfile && isProfileDataKey(key)) {
                    data = getData(key);
                }

                if (data != null) {
                    setData(to + "_" + key, data);
                }
            }

            copied.add(to);
            putString(COPIED_PROFILE_NAMES, Helpers.mergeList(copied));
        }
    }

    private static boolean isProfileDataKey(String key) {
        for (String profileDataKey : PROFILE_DATA_KEYS) {
            if (profileDataKey.equals(key)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Each account has its own settings now: with "Use separate settings per each account" off, every account used the shared ones,
     * so each account that has been used gets them as its own
     */
    void migrateSharedSettings() {
        if (getBoolean(MULTI_PROFILES, true)) {
            return;
        }

        for (String profileName : getUsedProfileNames()) {
            for (String key : PROFILE_DATA_KEYS) {
                String data = getData(key);
                // Empty: the defaults
                setData(profileName + "_" + key, data != null ? data : "");
            }
        }

        // All of them have their own now
        putString(SHARED_SETTINGS_PROFILE_NAME, "");
        putString(MULTI_PROFILES, null);
    }

    /**
     * The settings were for all the accounts before: each account that has been used keeps them as its own, an account added
     * after this starts from the defaults. Until an account is selected, the shared key is the one in use (see getProfileKey).
     */
    void migrateToProfileData(String key) {
        String data = getData(key);

        if (TextUtils.isEmpty(data) || TextUtils.isEmpty(getProfileName())) {
            return;
        }

        for (String profileName : getUsedProfileNames()) {
            String profileKey = profileName + "_" + key;

            if (TextUtils.isEmpty(getData(profileKey))) {
                setData(profileKey, data);
            }
        }

        // Once
        setData(key, "");
    }

    /**
     * Found by the data each account has its own of: the history and the sidebar are kept per account even with the shared settings
     */
    private Set<String> getUsedProfileNames() {
        Set<String> result = new LinkedHashSet<>();
        String profileName = getProfileName();

        if (!TextUtils.isEmpty(profileName)) {
            result.add(profileName);
        }

        String[] names = new File(FileHelpers.getFilesDir(getContext()), PREFS_DIR).list();

        if (names == null) {
            return result;
        }

        for (String name : names) {
            for (String key : getProfileKeys()) {
                String suffix = "_" + key;

                if (name.length() > suffix.length() && name.endsWith(suffix)) {
                    result.add(name.substring(0, name.length() - suffix.length()));
                }
            }
        }

        return result;
    }

    @VisibleForTesting
    static Set<String> getProfileKeys() {
        Set<String> result = new LinkedHashSet<>();

        result.add(STATE_UPDATER_DATA);
        result.add(SIDEBAR_DATA);
        result.add(CHANNEL_GROUP_DATA);
        result.add(HiddenVideosData.HIDDEN_VIDEOS_DATA);
        result.add(HOME_SCREEN_PLAYLISTS_DATA);
        result.add(HOME_SCREEN_CHANNELS_DATA);
        // Not one of PROFILE_DATA_KEYS: the settings of another account copied leave the account's Home rows (see copyProfileData)
        result.add(HomeRowsData.HOME_ROWS_DATA);
        Collections.addAll(result, PROFILE_DATA_KEYS);

        return result;
    }

    /**
     * Settings without the name are from SmartTube's backup or from a version before this one: all of them are shared,
     * and they're the current account's. Kept for that account only (see getProfileData). Empty: no account had any yet.
     */
    void initSharedSettingsProfile() {
        if (getString(SHARED_SETTINGS_PROFILE_NAME, null) == null) {
            String profileName = getProfileName();
            putString(SHARED_SETTINGS_PROFILE_NAME, profileName != null ? profileName : "");
        }
    }

    @Override
    public void onAccountChanged(Account account) {
        SettingsLog.record("Account selected: the settings are read again");
        copySharedProfiles(MediaServiceManager.instance().getAccounts());
        boolean isFromNone = account != null && isNoneProfile();

        // Before None's settings are copied: the ones still waiting to be saved are copied too. FIX (fork): and an account's, saved to it
        // before another is selected: a setting just changed was dropped, and the old one came back, with the same account told again too.
        persistPendingData();

        // Before the account's profile is selected: the ones left
        String noneSidebar = isFromNone ? getSidebarData() : null;
        Map<String, String> noneSettings = isFromNone ? getSettings() : null;
        boolean isNoneNew = mIsNewProfile;
        String profileName = getProfileName();
        keepUnnamedProfile();
        selectProfile(account);

        // Before anything is taken into it. The same profile again stays what it was: it may have saved its defaults since.
        boolean isSameProfile = getProfileName().equals(profileName);

        if (!isSameProfile) {
            mIsNewProfile = !hasProfileData();
        }

        takeNoneSidebar(noneSidebar);
        takeNoneSettings(noneSettings, isNoneNew);
        migrateHiddenStreams();

        if (isSameProfile) {
            mListeners.forEach(ProfileChangeListener::onProfileSelectedAgain);
        } else {
            onProfileChanged();
        }
    }

    /**
     * The selected profile had no settings of its own when it was selected: a new account, or the first start. Its look is the
     * one of new users (see MainUIData.restoreState). An account signed in from None that took None's settings has None's.
     */
    public boolean isNewProfile() {
        return mIsNewProfile;
    }

    /**
     * The selected profile has settings of its own, or the shared ones it keeps (see getProfileData). Read from the files, not
     * decoded: the history can be big.
     */
    private boolean hasProfileData() {
        boolean isSharedSettingsProfile = isSharedSettingsProfile();

        for (String key : getProfileKeys()) {
            String profileKey = getProfileKey(key);

            if (hasData(profileKey)
                    || (isSharedSettingsProfile && isProfileDataKey(key) && !profileKey.equals(key) && hasData(key))) {
                return true;
            }
        }

        return false;
    }

    /**
     * Saved in its file, or still being written to it (see PendingSave), or still in the preferences it's moved from when first read
     * (see getData)
     */
    private boolean hasData(String key) {
        return getDataFile(key).length() > 0 || hasPendingData(key) || !TextUtils.isEmpty(getString(key, null));
    }

    /**
     * No account (or None) was picked yet: the profile in use is the settings without a profile name
     */
    private boolean isUnnamedProfile() {
        return TextUtils.isEmpty(getProfileName());
    }

    /**
     * The settings of the selected profile that an account signed in from it takes, as it reads them (see getProfileData): its Home
     * rows too, without the ones of its subscription groups, which the account doesn't get (see takeNoneSettings). Empty: the defaults.
     */
    private Map<String, String> getSettings() {
        Map<String, String> result = new LinkedHashMap<>();

        for (String key : PROFILE_DATA_KEYS) {
            result.put(key, getProfileData(key));
        }

        result.put(HomeRowsData.HOME_ROWS_DATA, HomeRowsData.removeChannelGroups(getProfileData(HomeRowsData.HOME_ROWS_DATA)));

        return result;
    }

    /**
     * The settings without a profile name, the ones set up before an account (or None) was first picked, are None's: once a
     * profile is picked, None's are the ones of its own profile, so they're kept there. Picking None later shows them again,
     * not the defaults. Only the ones None has none of: an account picked from None takes its settings too (see
     * takeNoneSettings), and a profile is never unnamed again, so this happens once.
     */
    private void keepUnnamedProfile() {
        if (!isUnnamedProfile()) {
            return;
        }

        for (String key : getProfileKeys()) {
            String noneKey = ANONYMOUS_PROFILE_NAME + "_" + key;

            if (hasData(noneKey)) {
                continue;
            }

            String data = getData(key);

            if (!TextUtils.isEmpty(data)) {
                setData(noneKey, data);
            }
        }
    }

    /**
     * A new account picked while None was in use (e.g. the first one signed in) starts from None's settings and Home rows, the ones set
     * up before signing in, rather than the defaults: the app looks the same after signing in. Not the history, the channel groups
     * or the hidden videos (and the sidebar is taken by takeNoneSidebar). An account that has settings of its own keeps them,
     * and an account picked from another account starts from the defaults (see getProfileData).
     *
     * @param noneSettings the ones None has in use, null when the account isn't picked from None
     * @param isNoneNew None had no settings of its own when it was picked: the ones it never saved are the defaults of new users
     */
    private void takeNoneSettings(@Nullable Map<String, String> noneSettings, boolean isNoneNew) {
        if (noneSettings == null || !mIsNewProfile) {
            return;
        }

        for (Map.Entry<String, String> setting : noneSettings.entrySet()) {
            if (!TextUtils.isEmpty(setting.getValue())) {
                setData(getProfileKey(setting.getKey()), setting.getValue());
            }
        }

        // The ones None never saved are None's defaults too, e.g. its skin (see MainUIData.restoreState)
        mIsNewProfile = isNoneNew;
    }

    /**
     * None is in use: it was picked, or no account was ever picked (the settings without a profile name)
     */
    private boolean isNoneProfile() {
        String profileName = getProfileName();

        return TextUtils.isEmpty(profileName) || ANONYMOUS_PROFILE_NAME.equals(profileName);
    }

    /**
     * An account picked while None was in use (e.g. the first one signed in) that has no sidebar of its own yet starts from None's,
     * the one set up before signing in, rather than the default one. Once: saved, it's the account's own from then on. An account
     * picked from another account starts from the default sidebar, as from the default settings (see getProfileData).
     *
     * @param noneSidebar the one None has saved, null when it has none or the account isn't picked from None
     */
    private void takeNoneSidebar(@Nullable String noneSidebar) {
        if (!TextUtils.isEmpty(noneSidebar) && TextUtils.isEmpty(getSidebarData())) {
            setSidebarData(noneSidebar);
        }
    }

    public static AppPrefs instance(Context context) {
        if (sInstance == null) {
            sInstance = new AppPrefs(context);
        }

        return sInstance;
    }

    public String getBootResolution() {
        return mBootResolution;
    }

    public void setBootResolution(String resolution) {
        mBootResolution = resolution;
    }

    public String getStateUpdaterData() {
        return getData(getStateUpdaterKey());
    }

    /**
     * Not decoded: thousands of states are decoded in parts, at once
     */
    public byte[] getStateUpdaterBytes() {
        return getDataBytes(getStateUpdaterKey());
    }

    /**
     * The key of the history of the current profile. Taken before a write off the main thread, so the history goes to its own
     * profile even if the profile changes before the write.
     */
    public String getStateUpdaterKey() {
        return getProfileKey(STATE_UPDATER_DATA);
    }

    public String getChannelGroupData() {
        return getData(getProfileKey(CHANNEL_GROUP_DATA));
    }

    public void setChannelGroupData(String data) {
        setData(getProfileKey(CHANNEL_GROUP_DATA), data);
    }

    public String getSidebarData() {
        return getData(getProfileKey(SIDEBAR_DATA));
    }

    public void setSidebarData(String data) {
        setData(getProfileKey(SIDEBAR_DATA), data);
    }

    public String getHomeScreenPlaylistsData() {
        return getData(getProfileKey(HOME_SCREEN_PLAYLISTS_DATA));
    }

    public void setHomeScreenPlaylistsData(String data) {
        setData(getProfileKey(HOME_SCREEN_PLAYLISTS_DATA), data);
    }

    public String getHomeScreenChannelsData() {
        return getData(getProfileKey(HOME_SCREEN_CHANNELS_DATA));
    }

    public void setHomeScreenChannelsData(String data) {
        setData(getProfileKey(HOME_SCREEN_CHANNELS_DATA), data);
    }

    /**
     * The given account's, whichever is selected
     * @param account null: signed out
     */
    public String getHomeScreenPlaylistsData(@Nullable Account account) {
        return getData(getProfileKey(account, HOME_SCREEN_PLAYLISTS_DATA));
    }

    /**
     * The given account's, whichever is selected
     * @param account null: signed out
     */
    public String getHomeScreenChannelsData(@Nullable Account account) {
        return getData(getProfileKey(account, HOME_SCREEN_CHANNELS_DATA));
    }

    /**
     * An account without its own settings starts from the defaults, not from the shared ones: they're the first account's, so
     * every account added after it got that account's theme and the rest.<br/>
     * The account the shared settings were made with keeps them (see initSharedSettingsProfile): copied to its own when first read.<br/>
     * Null too when what's saved can't be read (see readProfileData)
     */
    public String getProfileData(String key) {
        String profileKey = getProfileKey(key);
        String data = getData(profileKey);

        // The account's own ones that can't be read now aren't replaced with the shared ones
        if (data == null && getDataFile(profileKey).length() > 0) {
            return null;
        }

        try {
            return withSharedData(key, profileKey, data);
        } catch (IOException e) {
            Log.e(TAG, "Can't read the shared %s: %s", key, e.getMessage());
            return null;
        }
    }

    /**
     * As getProfileData, but settings that are there and can't be read are an error, not the defaults (see SharedPreferencesBase.readData)
     */
    @Nullable
    public String readProfileData(String key) throws IOException {
        String profileKey = getProfileKey(key);

        return withSharedData(key, profileKey, readData(profileKey));
    }

    /**
     * FIX (fork): null when the settings are there and can't be read, empty when nothing is saved.<br/>
     * For what's moved once from old settings, and for every new setting of the fork with a file of its own. Null isn't "nothing saved":
     * the file isn't written then, or the next save of another setting makes the defaults permanent. It's read again before each save
     * and in persistPendingData, and what the user changed meanwhile is kept over it: in onProfileSelectedAgain and
     * onProfileDataSynced too, not in onProfileChanged. SettingsRecord does all of it: use one. Tested with TestAccounts.makeUnreadable.<br/>
     * And at each use (its getter), so the user's value is there as soon as it can be read: with isProfileDataReadable before.
     */
    @Nullable
    public String getProfileDataIfReadable(String key) {
        String data = getProfileData(key);

        if (data != null) {
            return data;
        }

        try {
            data = readProfileData(key);
            return data != null ? data : "";
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * FIX (fork): tried once. For the getters of settings that couldn't be read: getProfileDataIfReadable waits between its tries, a
     * getter called for each button would hold the UI.
     */
    public boolean isProfileDataReadable(String... keys) {
        try {
            for (String key : keys) {
                readProfileData(key);
            }

            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * As #getProfileDataIfReadable, of what's the same for every account
     */
    @Nullable
    String getDataIfReadable(String key) {
        String data = getData(key);

        if (data != null) {
            return data;
        }

        try {
            data = readData(key);
            return data != null ? data : "";
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * @param data the account's own, the shared ones are taken when it has none (see getProfileData)
     */
    private String withSharedData(String key, String profileKey, @Nullable String data) throws IOException {
        if (TextUtils.isEmpty(data) && !profileKey.equals(key) && isSharedSettingsProfile()) {
            data = readData(key);

            if (!TextUtils.isEmpty(data)) {
                setData(profileKey, data);
            }
        }

        return data;
    }

    public void setProfileData(String key, String data) {
        if (SettingsLog.isEnabled()) {
            SettingsLog.recordSave(key, getData(getProfileKey(key)), data);
        }

        setData(getProfileKey(key), data);
    }

    /**
     * Replaces the settings of the current account with the ones the given account has in use (see getProfileData).
     * The history, channel groups, hidden videos, sidebar, Home rows and home screen channels stay the current account's.
     */
    public void copyProfileData(Account from) {
        String fromName = getProfileName(from);
        String toName = getProfileName();

        if (TextUtils.isEmpty(toName) || fromName.equals(toName)) {
            return;
        }

        boolean isFromSharedSettingsProfile = fromName.equals(getString(SHARED_SETTINGS_PROFILE_NAME, null));

        for (String key : PROFILE_DATA_KEYS) {
            String data = getData(fromName + "_" + key);

            if (TextUtils.isEmpty(data) && isFromSharedSettingsProfile) {
                data = getData(key);
            }

            // Empty: the defaults
            setData(getProfileKey(key), data != null ? data : "");
        }

        // All its settings are its own now: the shared ones aren't kept for it anymore
        if (isSharedSettingsProfile()) {
            putString(SHARED_SETTINGS_PROFILE_NAME, "");
        }

        // The other account's settings: the ones it never saved are the defaults of an existing account, e.g. its skin
        mIsNewProfile = false;
        migrateHiddenStreams();
        mListeners.forEach(ProfileChangeListener::onProfileDataCopied);
    }

    //public String getData(String key) {
    //    // Don't sync hash here. Hashes won't match.
    //    return getString(key, null);
    //}
    //
    //public void setData(String key, String data) {
    //    if (checkData(key, data)) {
    //        putString(key, data);
    //    }
    //}

    public String getWebProxyUri() {
        return getString(WEB_PROXY_URI, "");
    }

    public void setWebProxyUri(String uri) {
        putString(WEB_PROXY_URI, uri);
    }

    public boolean isWebProxyEnabled() {
        return getBoolean(WEB_PROXY_ENABLED, false);
    }

    public void setWebProxyEnabled(boolean enabled) {
        putBoolean(WEB_PROXY_ENABLED, enabled);
    }

    private String getProfileName() {
        return getString(LAST_PROFILE_NAME, null);
    }

    private void setProfileName(String profileName) {
        putString(LAST_PROFILE_NAME, profileName);
    }

    private boolean isSharedSettingsProfile() {
        String profileName = getString(SHARED_SETTINGS_PROFILE_NAME, null);

        return !TextUtils.isEmpty(profileName) && profileName.equals(getProfileName());
    }

    /**
     * None is selected (signed out)
     */
    public boolean isAnonymousProfile() {
        return ANONYMOUS_PROFILE_NAME.equals(getProfileName());
    }

    /**
     * The settings are from SmartTube's backup or from a version before this one again (see initSharedSettingsProfile)
     */
    void resetSharedSettingsProfileForTesting() {
        putString(SHARED_SETTINGS_PROFILE_NAME, null);
    }

    /**
     * The selected profile is new (or not), as when it was picked without (or with) settings of its own (see isNewProfile)
     */
    void setNewProfileForTesting(boolean isNew) {
        mIsNewProfile = isNew;
    }

    private void selectProfile(Account account) {
        setProfileName(getProfileName(account));
    }

    private static String getProfileName(Account account) {
        String profileName = account != null ? account.getProfileName() : null;

        return profileName != null ? profileName : ANONYMOUS_PROFILE_NAME;
    }

    private void onProfileChanged() {
        mListeners.forEach(ProfileChangeListener::onProfileChanged);
    }

    /**
     * Kept weakly: the listener is the owner itself (e.g. DataSaverBase), or a field that's read outside the constructor too (e.g. by
     * removeListener, see MotherActivity). R8 removes a field only the constructor reads, and the listener is collected: in the releases
     * alone, not in a debug build nor in the tests.
     */
    public void addListener(ProfileChangeListener listener) {
        if (!mListeners.contains(listener)) {
            if (listener instanceof GeneralData) {
                mListeners.add(0, listener); // data classes should be called before regular listeners
            } else if (listener instanceof SidebarService) {
                mListeners.add(mListeners.isEmpty() ? 0 : 1, listener); // data classes should be called before regular listeners
            } else {
                mListeners.add(listener);
            }
        }
    }

    public void removeListener(ProfileChangeListener listener) {
        mListeners.remove(listener);
    }

    /**
     * Before the storage sync changes the files of the selected profile: the values waiting to be saved are saved first, so
     * the sync neither misses them nor overwrites them. On the main thread.
     */
    public void persistPendingData() {
        mListeners.forEach(ProfileChangeListener::persistPendingData);
    }

    /**
     * After the storage sync changed data keys of the selected profile: their owners read them again. On the main thread.
     */
    public void onProfileDataSynced(Set<String> keys) {
        SettingsLog.record("Synced: " + keys);
        // E.g. from a device with a version before Hide streams from Subscriptions moved
        Set<String> migrated = keys.contains(HideContentData.HIDE_CONTENT_DATA) ? migrateHiddenStreams() : Collections.emptySet();
        Set<String> changed = keys;

        if (!migrated.isEmpty()) {
            changed = new LinkedHashSet<>(keys);
            changed.addAll(migrated);
        }

        Set<String> synced = changed;
        mListeners.forEach(listener -> listener.onProfileDataSynced(synced));
    }

    /**
     * The key the given account's data is kept under, whichever account is selected (see getProfileKey)
     * @param account null: signed out
     */
    public String getAccountDataKey(@Nullable Account account, String key) {
        return getProfileKey(account, key);
    }

    /**
     * The account's profile is the selected one
     * @param account null: signed out
     */
    public boolean isSelectedProfile(@Nullable Account account) {
        String selected = getProfileName();
        return getProfileName(account).equals(selected) || (account == null && TextUtils.isEmpty(selected));
    }

    /**
     * The file a data key is kept in (see getData), read directly: no migration from the old preferences, which is done
     * on the main thread by the data's owner
     */
    public File getDataFile(String key) {
        return new File(FileHelpers.getFilesDir(getContext()), PREFS_DIR + "/" + key);
    }

    /**
     * The shared key until the first account (or none) is selected
     */
    private String getProfileKey(String key) {
        String profileName = getProfileName();
        if (!TextUtils.isEmpty(profileName)) {
            key = profileName + "_" + key;
        }

        return key;
    }

    /**
     * The selected one's is the key above: signed out, it's the shared one until an account is selected
     */
    private String getProfileKey(@Nullable Account account, String key) {
        String profileName = getProfileName(account);
        String selectedProfileName = getProfileName();

        if (profileName.equals(selectedProfileName) || (account == null && TextUtils.isEmpty(selectedProfileName))) {
            return getProfileKey(key);
        }

        return profileName + "_" + key;
    }
    
    @Override
    protected String getPrefsDir() {
        return PREFS_DIR;
    }
}
