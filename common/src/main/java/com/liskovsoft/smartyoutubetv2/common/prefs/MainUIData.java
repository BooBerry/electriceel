package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.annotation.SuppressLint;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.PendingSave;
import android.content.Context;
import android.os.Build;
import android.text.TextUtils;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.providers.ContextMenuManager;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.providers.ContextMenuProvider;
import com.liskovsoft.smartyoutubetv2.common.misc.Skins;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataChangeBase;
import com.liskovsoft.smartyoutubetv2.common.utils.ClickbaitRemover;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainUIData extends DataChangeBase implements ProfileChangeListener {
    static final String MAIN_UI_DATA = "main_ui_data2";
    /**
     * The badges on the cards (see #isCardBadgesEnabled), Electric Eel's: kept apart from {@link #MAIN_UI_DATA}, where SmartTube adds
     * its values at the end. The account's, synced as the other settings of the cards (see SyncedSettings).
     */
    static final String CARD_BADGES_DATA = "card_badges_data";
    public static final int CARD_PREVIEW_DISABLED = 0;
    public static final int CARD_PREVIEW_MUTED = 1;
    public static final int CARD_PREVIEW_FULL = 2;
    public static final int CHANNEL_SORTING_NEW_CONTENT = 0;
    public static final int CHANNEL_SORTING_NAME = 1;
    public static final int CHANNEL_SORTING_DEFAULT = 2;
    public static final int CHANNEL_SORTING_MOST_RELEVANT = 3;
    public static final int CHANNEL_SORTING_NAME2 = 4;
    /**
     * The playlists of Add/Remove from playlist by title, so that they don't move around
     */
    public static final int ADD_TO_PLAYLIST_SORTING_NAME = 0;
    /**
     * The playlists of Add/Remove from playlist as YouTube gives them, the latest edited first
     */
    public static final int ADD_TO_PLAYLIST_SORTING_LAST_EDITED = 1;
    /**
     * The Playlists section by title, so that they don't move around
     */
    public static final int PLAYLISTS_SORTING_NAME = 0;
    /**
     * The Playlists section as YouTube gives it, the latest edited first
     */
    public static final int PLAYLISTS_SORTING_LAST_EDITED = 1;
    /**
     * A playlist's videos in the order YouTube saved for it: the one picked with Sort playlist is sent once, and a change made in another
     * app stays (see PlaylistOrderKeeper)
     */
    public static final int PLAYLIST_ORDER_YOUTUBE = 0;
    /**
     * A playlist's videos in the order last picked for it with Sort playlist, sent to YouTube again also after YouTube lost it or
     * another app changed it (see PlaylistOrderKeeper)
     */
    public static final int PLAYLIST_ORDER_LOCAL = 1;
    public static final int PLAYLISTS_STYLE_GRID = 0;
    public static final int PLAYLISTS_STYLE_ROWS = 1;
    public static final long MENU_ITEM_RECENT_PLAYLIST = 1;
    public static final long MENU_ITEM_ADD_TO_QUEUE = 1 << 1;
    public static final long MENU_ITEM_PIN_TO_SIDEBAR = 1 << 2;
    public static final long MENU_ITEM_SHARE_LINK = 1 << 3;
    public static final long MENU_ITEM_SELECT_ACCOUNT = 1 << 4;
    public static final long MENU_ITEM_NOT_INTERESTED = 1 << 5;
    public static final long MENU_ITEM_REMOVE_FROM_HISTORY = 1 << 6;
    public static final long MENU_ITEM_MOVE_SECTION_UP = 1 << 7;
    public static final long MENU_ITEM_MOVE_SECTION_DOWN = 1 << 8;
    public static final long MENU_ITEM_OPEN_DESCRIPTION = 1 << 9;
    public static final long MENU_ITEM_RENAME_SECTION = 1 << 10;
    public static final long MENU_ITEM_PLAY_VIDEO = 1 << 11;
    public static final long MENU_ITEM_SAVE_REMOVE_PLAYLIST = 1 << 12;
    public static final long MENU_ITEM_ADD_TO_PLAYLIST = 1 << 13;
    public static final long MENU_ITEM_SUBSCRIBE = 1 << 14;
    public static final long MENU_ITEM_CREATE_PLAYLIST = 1 << 15;
    public static final long MENU_ITEM_STREAM_REMINDER = 1 << 16;
    public static final long MENU_ITEM_ADD_TO_NEW_PLAYLIST = 1 << 17;
    public static final long MENU_ITEM_SHARE_EMBED_LINK = 1 << 18;
    public static final long MENU_ITEM_SHOW_QUEUE = 1 << 19;
    public static final long MENU_ITEM_PLAYLIST_ORDER = 1 << 20;
    public static final long MENU_ITEM_TOGGLE_HISTORY = 1 << 21;
    public static final long MENU_ITEM_CLEAR_HISTORY = 1 << 22;
    public static final long MENU_ITEM_UPDATE_CHECK = 1 << 23;
    public static final long MENU_ITEM_OPEN_CHANNEL = 1 << 24;
    // Hide (local), the app's own (see HiddenVideosData). Was the Hide of Subscriptions and Notifications only: saved by its bit, as it was.
    public static final long MENU_ITEM_HIDE = 1 << 25;
    public static final long MENU_ITEM_PLAY_VIDEO_INCOGNITO = 1 << 26;
    public static final long MENU_ITEM_MARK_AS_WATCHED = 1 << 27;
    public static final long MENU_ITEM_EXCLUDE_FROM_CONTENT_BLOCK = 1 << 28;
    public static final long MENU_ITEM_OPEN_PLAYLIST = 1 << 29;
    public static final long MENU_ITEM_EXIT_FROM_PIP = 1 << 30;
    public static final long MENU_ITEM_OPEN_COMMENTS = 1L << 31;
    public static final long MENU_ITEM_SHARE_QR_LINK = 1L << 32;
    public static final long MENU_ITEM_PLAY_NEXT = 1L << 33;
    public static final long MENU_ITEM_RENAME_PLAYLIST = 1L << 34;
    public static final long MENU_ITEM_NOT_RECOMMEND_CHANNEL = 1L << 35;
    public static final long MENU_ITEM_PLAY_FROM_START = 1L << 36;
    public static final long MENU_ITEM_BLOCK_CHANNEL = 1L << 37;
    public static final long MENU_ITEM_ADD_TO_WATCH_LATER = 1L << 38;
    public static final long MENU_ITEM_HIDE_KEYWORDS = 1L << 39;
    public static final long MENU_ITEM_COPY_PLAYLIST_TO_YOUTUBE = 1L << 40;
    public static final long MENU_ITEM_CREATE_LOCAL_PLAYLIST = 1L << 41;
    public static final long MENU_ITEM_ADD_TO_HOME_SCREEN = 1L << 42;
    public static final long MENU_ITEM_REPORT_AI_CHANNEL = 1L << 43;
    public static final long MENU_ITEM_ADD_TO_HOME_ROWS = 1L << 44;
    public static final long MENU_ITEM_LIKE = 1L << 45;
    public static final long MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING = 1L << 46;
    // Refresh section, of a card. The one of a section of the sidebar is always there (see SectionMenuPresenter).
    public static final long MENU_ITEM_REFRESH_SECTION = 1L << 47;
    // Play as regular video, of a Short's card (see VideoMenuPresenter.appendPlayAsRegularVideoButton). Not on by default.
    public static final long MENU_ITEM_PLAY_AS_REGULAR_VIDEO = 1L << 48;
    public static final long MENU_ITEM_MERGE_PLAYLIST = 1L << 49;
    // The id of ChannelGroupMenuProvider (see ContextMenuManager), not an item of its own
    public static final long MENU_ITEM_SUBSCRIPTION_GROUP = 1L << 50;
    // Search in playlist, of a card of a playlist (see VideoMenuPresenter.appendSearchPlaylistButton). From the top down: the bits from
    // 1L << 50 up are the ids of the menu providers (see ContextMenuProvider), the bits below it all taken.
    public static final long MENU_ITEM_SEARCH_PLAYLIST = 1L << 62;
    // Search history, of a card of the History section (see VideoMenuPresenter.appendSearchHistoryButton). The next bit down from
    // Search in playlist's.
    public static final long MENU_ITEM_SEARCH_HISTORY = 1L << 61;
    // Search subscriptions, of a card of the Subscriptions section (see VideoMenuPresenter.appendSearchSubscriptionsButton). The next
    // bit down from Search history's.
    public static final long MENU_ITEM_SEARCH_SUBSCRIPTIONS = 1L << 60;
    // Search My videos, of a card of the My videos section (see VideoMenuPresenter.appendSearchMyVideosButton). The next bit down from
    // Search subscriptions'.
    public static final long MENU_ITEM_SEARCH_MY_VIDEOS = 1L << 59;
    // Reset progress (see VideoMenuPresenter.appendResetProgressButton), the fork's: away from the next bits down, upstream's to take
    public static final long MENU_ITEM_RESET_PROGRESS = 1L << 56;
    public static final int TOP_BUTTON_BROWSE_ACCOUNTS = 1;
    public static final int TOP_BUTTON_CHANGE_LANGUAGE = 1 << 1;
    public static final int TOP_BUTTON_SEARCH = 1 << 2;
    public static final int TOP_BUTTON_DEFAULT = TOP_BUTTON_SEARCH | TOP_BUTTON_BROWSE_ACCOUNTS;
    public static final long UI_TWEAK_ROUNDED_CORNERS = 1;
    public static final long MENU_ITEM_DEFAULT = MENU_ITEM_PIN_TO_SIDEBAR | MENU_ITEM_NOT_INTERESTED | MENU_ITEM_NOT_RECOMMEND_CHANNEL
            | MENU_ITEM_REMOVE_FROM_HISTORY | MENU_ITEM_BLOCK_CHANNEL | MENU_ITEM_MOVE_SECTION_UP | MENU_ITEM_MOVE_SECTION_DOWN
            | MENU_ITEM_RENAME_SECTION | MENU_ITEM_SAVE_REMOVE_PLAYLIST | MENU_ITEM_ADD_TO_PLAYLIST | MENU_ITEM_CREATE_PLAYLIST
            | MENU_ITEM_RENAME_PLAYLIST | MENU_ITEM_ADD_TO_NEW_PLAYLIST | MENU_ITEM_STREAM_REMINDER | MENU_ITEM_PLAYLIST_ORDER
            | MENU_ITEM_OPEN_CHANNEL | MENU_ITEM_HIDE | MENU_ITEM_PLAY_NEXT | MENU_ITEM_OPEN_PLAYLIST
            | MENU_ITEM_SUBSCRIBE | MENU_ITEM_CLEAR_HISTORY | MENU_ITEM_HIDE_KEYWORDS | MENU_ITEM_COPY_PLAYLIST_TO_YOUTUBE
            | MENU_ITEM_CREATE_LOCAL_PLAYLIST | MENU_ITEM_ADD_TO_HOME_SCREEN | MENU_ITEM_REPORT_AI_CHANNEL | MENU_ITEM_ADD_TO_HOME_ROWS
            | MENU_ITEM_SHARE_QR_LINK | MENU_ITEM_MARK_AS_WATCHED | MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING | MENU_ITEM_SUBSCRIPTION_GROUP
            | MENU_ITEM_REFRESH_SECTION | MENU_ITEM_MERGE_PLAYLIST | MENU_ITEM_SEARCH_PLAYLIST | MENU_ITEM_SEARCH_HISTORY
            | MENU_ITEM_SEARCH_SUBSCRIPTIONS | MENU_ITEM_SEARCH_MY_VIDEOS | MENU_ITEM_RESET_PROGRESS;
    // Refresh section is the second item of each card menu (see CARD_MENU_ITEMS): Return to background video isn't one of theirs
    private static final Long[] MENU_ITEM_DEFAULT_ORDER = {
            MENU_ITEM_EXIT_FROM_PIP, MENU_ITEM_PLAY_VIDEO, MENU_ITEM_REFRESH_SECTION, MENU_ITEM_PLAY_VIDEO_INCOGNITO, MENU_ITEM_PLAY_FROM_START,
            MENU_ITEM_PLAY_AS_REGULAR_VIDEO, MENU_ITEM_REMOVE_FROM_HISTORY,
            MENU_ITEM_STREAM_REMINDER, MENU_ITEM_RECENT_PLAYLIST, MENU_ITEM_ADD_TO_WATCH_LATER, MENU_ITEM_LIKE, MENU_ITEM_ADD_TO_PLAYLIST, MENU_ITEM_CREATE_PLAYLIST,
            MENU_ITEM_CREATE_LOCAL_PLAYLIST, MENU_ITEM_RENAME_PLAYLIST, MENU_ITEM_SAVE_REMOVE_PLAYLIST, MENU_ITEM_COPY_PLAYLIST_TO_YOUTUBE, MENU_ITEM_MERGE_PLAYLIST, MENU_ITEM_ADD_TO_NEW_PLAYLIST, MENU_ITEM_NOT_INTERESTED, MENU_ITEM_NOT_RECOMMEND_CHANNEL, MENU_ITEM_BLOCK_CHANNEL, MENU_ITEM_REPORT_AI_CHANNEL, MENU_ITEM_HIDE_KEYWORDS,
            MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING, MENU_ITEM_HIDE, MENU_ITEM_MARK_AS_WATCHED, MENU_ITEM_RESET_PROGRESS, MENU_ITEM_PLAYLIST_ORDER, MENU_ITEM_PLAY_NEXT, MENU_ITEM_ADD_TO_QUEUE,
            MENU_ITEM_SHOW_QUEUE, MENU_ITEM_OPEN_CHANNEL, MENU_ITEM_OPEN_PLAYLIST, MENU_ITEM_SEARCH_PLAYLIST, MENU_ITEM_SEARCH_HISTORY,
            MENU_ITEM_SEARCH_SUBSCRIPTIONS, MENU_ITEM_SEARCH_MY_VIDEOS, MENU_ITEM_SUBSCRIBE,
            MENU_ITEM_EXCLUDE_FROM_CONTENT_BLOCK, MENU_ITEM_SUBSCRIPTION_GROUP, MENU_ITEM_PIN_TO_SIDEBAR, MENU_ITEM_ADD_TO_HOME_ROWS, MENU_ITEM_ADD_TO_HOME_SCREEN, MENU_ITEM_OPEN_DESCRIPTION, MENU_ITEM_OPEN_COMMENTS, MENU_ITEM_SHARE_LINK,
            MENU_ITEM_SHARE_EMBED_LINK, MENU_ITEM_SHARE_QR_LINK, MENU_ITEM_SELECT_ACCOUNT, MENU_ITEM_TOGGLE_HISTORY, MENU_ITEM_CLEAR_HISTORY,
            MENU_ITEM_MOVE_SECTION_UP, MENU_ITEM_MOVE_SECTION_DOWN, MENU_ITEM_RENAME_SECTION, MENU_ITEM_UPDATE_CHECK
    };
    // The context menus, each with its own items and their order. The one of a card is by where it is (see VideoMenuPresenter.getCardMenu).
    public static final int MENU_VIDEOS = 0; // the cards of the other places: Home, Search, the channels, the player...
    public static final int MENU_SUBSCRIPTIONS = 1; // Subscriptions, the subscription groups (sections or rows of Home) and Notifications
    public static final int MENU_HISTORY = 2;
    public static final int MENU_PLAYLISTS = 3;
    public static final int MENU_SIDEBAR = 4; // a section of the sidebar
    public static final int MENU_COUNT = 5;
    // The items of the menu of any card. Not Return to background video: it's always there.
    private static final long CARD_MENU_ITEMS = MENU_ITEM_PLAY_VIDEO | MENU_ITEM_REFRESH_SECTION | MENU_ITEM_PLAY_VIDEO_INCOGNITO | MENU_ITEM_PLAY_FROM_START
            | MENU_ITEM_PLAY_AS_REGULAR_VIDEO | MENU_ITEM_STREAM_REMINDER | MENU_ITEM_RECENT_PLAYLIST | MENU_ITEM_ADD_TO_WATCH_LATER | MENU_ITEM_LIKE | MENU_ITEM_ADD_TO_PLAYLIST
            | MENU_ITEM_ADD_TO_NEW_PLAYLIST | MENU_ITEM_BLOCK_CHANNEL | MENU_ITEM_REPORT_AI_CHANNEL | MENU_ITEM_HIDE_KEYWORDS
            | MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING | MENU_ITEM_HIDE | MENU_ITEM_MARK_AS_WATCHED | MENU_ITEM_RESET_PROGRESS | MENU_ITEM_PLAY_NEXT | MENU_ITEM_ADD_TO_QUEUE
            | MENU_ITEM_SHOW_QUEUE | MENU_ITEM_OPEN_CHANNEL | MENU_ITEM_OPEN_PLAYLIST | MENU_ITEM_SEARCH_PLAYLIST | MENU_ITEM_SUBSCRIBE
            | MENU_ITEM_EXCLUDE_FROM_CONTENT_BLOCK
            | MENU_ITEM_SUBSCRIPTION_GROUP
            | MENU_ITEM_PIN_TO_SIDEBAR | MENU_ITEM_ADD_TO_HOME_ROWS | MENU_ITEM_ADD_TO_HOME_SCREEN | MENU_ITEM_SAVE_REMOVE_PLAYLIST | MENU_ITEM_OPEN_DESCRIPTION
            | MENU_ITEM_OPEN_COMMENTS | MENU_ITEM_SHARE_LINK | MENU_ITEM_SHARE_EMBED_LINK | MENU_ITEM_SHARE_QR_LINK
            | MENU_ITEM_SELECT_ACCOUNT | MENU_ITEM_TOGGLE_HISTORY;
    // In the order the menu of a section had before it followed one
    private static final Long[] SIDEBAR_MENU_DEFAULT_ORDER = {
            MENU_ITEM_PIN_TO_SIDEBAR, MENU_ITEM_ADD_TO_HOME_SCREEN, MENU_ITEM_ADD_TO_HOME_ROWS, MENU_ITEM_SELECT_ACCOUNT,
            MENU_ITEM_MOVE_SECTION_UP, MENU_ITEM_MOVE_SECTION_DOWN, MENU_ITEM_RENAME_SECTION, MENU_ITEM_CREATE_PLAYLIST,
            MENU_ITEM_CREATE_LOCAL_PLAYLIST, MENU_ITEM_TOGGLE_HISTORY, MENU_ITEM_CLEAR_HISTORY, MENU_ITEM_UPDATE_CHECK
    };
    public static final long UI_TWEAK_DEFAULT = UI_TWEAK_ROUNDED_CORNERS;
    /**
     * The look and navigation of the app (User interface > Skin, see SkinRegistry of the app). Persisted: never change or reuse one.
     */
    public static final int SKIN_CLASSIC = 0;
    public static final int SKIN_MODERN = 1;
    public static final int SKIN_HYBRID = 2;
    public static final int SKIN_HYBRID_CLASSIC_PLAYER = 3;
    /**
     * The default color scheme of the classic skin, and Electric Blue Gradient's there (see getColorScheme)
     */
    public static final int COLOR_SCHEME_ELECTRIC_BLUE = 8;
    /**
     * Electric Blue's colors as a gradient (GradientThemes): the default color scheme of the modern and hybrid skins
     */
    public static final int COLOR_SCHEME_ELECTRIC_BLUE_GRADIENT = 46;
    /**
     * The modern theme's own dark grey, flat, with its red accent: the modern skin's Dark Grey before it took Black / Dark Grey's
     * classic colors (#296). Only in the modern and hybrid skins (see ColorScheme#isModernOnly).
     */
    public static final int COLOR_SCHEME_GRAPHITE = 49;
    @SuppressLint("StaticFieldLeak")
    private static MainUIData sInstance;
    private final Context mContext;
    private final AppPrefs mPrefs;
    private boolean mIsCardMultilineTitleEnabled;
    private boolean mIsCardMultilineSubtitleEnabled;
    private boolean mIsCardTextAutoScrollEnabled;
    private int mCardTitleLinesNum;
    private float mUIScale;
    private float mVideoGridScale;
    private final List<ColorScheme> mColorSchemes = new ArrayList<>();
    private int mColorSchemeId;
    private CustomTheme mCustomTheme = CustomTheme.defaultTheme();
    private boolean mHasCustomTheme;
    private int mChannelCategorySorting;
    private int mAddToPlaylistSorting;
    private int mPlaylistsSorting;
    private int mPlaylistOrderSource;
    private int mPlaylistsStyle;
    private boolean mIsUploadsOldLookEnabled;
    private boolean mIsUploadsAutoLoadEnabled;
    private float mCardTextScrollSpeed;
    // The items of all the menus, from before each had its own (see restoreMenus)
    private long mMenuItems;
    private int mTopButtons;
    private int mThumbQuality;
    private List<Long> mMenuItemsOrdered;
    // By the menu (see MENU_VIDEOS...): the items on, and all of its items in their order
    private final long[] mMenuItemsByMenu = new long[MENU_COUNT];
    private final List<List<Long>> mMenuItemsOrderedByMenu = new ArrayList<>();
    private boolean mIsChannelsFilterEnabled;
    private boolean mIsChannelSearchBarEnabled;
    private boolean mIsPinnedChannelRowsEnabled;
    private int mCardPreviewType;
    private final PendingSave mPersistStateInt = new PendingSave(this::persistStateInt);
    private boolean mIsUnlocalizedTitlesEnabled;
    private long mUiTweaks;
    private boolean mIsShortsDateEnabled;
    private final UnreadGuard mUnreadGuard;
    private final SettingsRecord mCardBadges; // YouTube's, HDR
    private int mSkinId;

    private MainUIData(Context context) {
        mContext = context;
        mPrefs = AppPrefs.instance(context);
        mUnreadGuard = new UnreadGuard(mPrefs, MAIN_UI_DATA, this::getState, () -> restoreAgain(true))
                .withBits(12, 13, 23, 25); // the menus' items, the top buttons, the tweaks
        mCardBadges = new SettingsRecord(mPrefs, CARD_BADGES_DATA, true, false);
        mPrefs.addListener(this);
        initColorSchemes();
        restoreState(false);
    }

    public static MainUIData instance(Context context) {
        if (sInstance == null) {
            sInstance = new MainUIData(context.getApplicationContext());
        }

        return sInstance;
    }

    public boolean isCardMultilineTitleEnabled() {
        return mIsCardMultilineTitleEnabled;
    }

    public void setCardMultilineTitleEnabled(boolean enable) {
        mIsCardMultilineTitleEnabled = enable;
        persistState();
    }

    public boolean isCardMultilineSubtitleEnabled() {
        return mIsCardMultilineSubtitleEnabled;
    }

    public void setCardMultilineSubtitleEnabled(boolean enable) {
        mIsCardMultilineSubtitleEnabled = enable;
        persistState();
    }

    public boolean isCardTextAutoScrollEnabled() {
        return mIsCardTextAutoScrollEnabled;
    }

    public void setCardTextAutoScrollEnabled(boolean enable) {
        mIsCardTextAutoScrollEnabled = enable;
        persistState();
    }

    public int getCardTitleLinesNum() {
        return mCardTitleLinesNum;
    }

    public void setCartTitleLinesNum(int lines) {
        mCardTitleLinesNum = lines;
        persistState();
    }

    public int getThumbQuality() {
        return mThumbQuality;
    }

    public void setThumbQuality(int quality) {
        mThumbQuality = quality;
        persistState();
    }

    public float getVideoGridScale() {
        // Fixing the bug with chaotic cards positioning on Android 4.4 devices.
        return Build.VERSION.SDK_INT <= 19 ? 1.2f : mVideoGridScale;
    }

    public void setVideoGridScale(float scale) {
        mVideoGridScale = scale;

        persistState();
    }

    public float getUIScale() {
        return mUIScale;
    }

    public void setUIScale(float scale) {
        mUIScale = scale;

        persistState();
    }

    public List<ColorScheme> getColorSchemes() {
        return mColorSchemes;
    }

    /**
     * The one picked, as the app shows it: Electric Blue Gradient is Electric Blue while the classic skin is applied (it has no
     * gradients, the others are Dark Grey there). The one picked stays, so the gradient is back in the other skins.
     */
    public ColorScheme getColorScheme() {
        int schemeId = mColorSchemeId == COLOR_SCHEME_ELECTRIC_BLUE_GRADIENT && Skins.getAppliedSkinId() == SKIN_CLASSIC
                ? COLOR_SCHEME_ELECTRIC_BLUE : mColorSchemeId;

        for (ColorScheme scheme : mColorSchemes) {
            if (scheme.id == schemeId) {
                return scheme;
            }
        }

        return mColorSchemes.get(0);
    }

    public void setColorScheme(ColorScheme scheme) {
        mColorSchemeId = scheme.id;
        persistState();
    }

    public CustomTheme getCustomTheme() {
        return mCustomTheme;
    }

    public boolean hasCustomTheme() {
        return mHasCustomTheme;
    }

    public void setCustomTheme(CustomTheme customTheme) {
        if (customTheme == null) {
            return;
        }
        mCustomTheme = customTheme;
        mHasCustomTheme = true;
        persistState();
    }

    public boolean applyCustomThemeCode(String code) {
        CustomTheme parsed = CustomTheme.decode(code);
        if (parsed == null) {
            return false;
        }
        mCustomTheme = parsed;
        mHasCustomTheme = true;
        mColorSchemeId = CustomTheme.CUSTOM_SCHEME_ID;
        persistState();
        return true;
    }

    public int getChannelCategorySorting() {
        return mChannelCategorySorting;
    }

    public void setChannelCategorySorting(int type) {
        mChannelCategorySorting = type;
        persistState();
    }

    public int getAddToPlaylistSorting() {
        return mAddToPlaylistSorting;
    }

    public void setAddToPlaylistSorting(int type) {
        mAddToPlaylistSorting = type;
        persistState();
    }

    public int getPlaylistsSorting() {
        return mPlaylistsSorting;
    }

    public void setPlaylistsSorting(int type) {
        mPlaylistsSorting = type;
        persistState();
    }

    /**
     * @return whose order a playlist's videos are in: {@link #PLAYLIST_ORDER_YOUTUBE} or {@link #PLAYLIST_ORDER_LOCAL}
     */
    public int getPlaylistOrderSource() {
        return mPlaylistOrderSource;
    }

    public void setPlaylistOrderSource(int source) {
        mPlaylistOrderSource = source;
        persistState();
    }

    public int getPlaylistsStyle() {
        return mPlaylistsStyle;
    }

    public void setPlaylistsStyle(int type) {
        mPlaylistsStyle = type;
        persistState();
    }

    public boolean isUploadsOldLookEnabled() {
        return mIsUploadsOldLookEnabled;
    }

    public void setUploadsOldLookEnabled(boolean enable) {
        mIsUploadsOldLookEnabled = enable;
        persistState();
    }

    public boolean isChannelsFilterEnabled() {
        return mIsChannelsFilterEnabled;
    }

    public void setChannelsFilterEnabled(boolean enable) {
        mIsChannelsFilterEnabled = enable;
        persistState();
    }

    public boolean isPinnedChannelRowsEnabled() {
        return mIsPinnedChannelRowsEnabled;
    }

    public void setPinnedChannelRowsEnabled(boolean enable) {
        mIsPinnedChannelRowsEnabled = enable;
        persistState();
    }

    public boolean isChannelSearchBarEnabled() {
        return mIsChannelSearchBarEnabled;
    }

    public void setChannelSearchBarEnabled(boolean enable) {
        mIsChannelSearchBarEnabled = enable;
        persistState();
    }

    public boolean isUploadsAutoLoadEnabled() {
        return mIsUploadsAutoLoadEnabled;
    }

    public void setUploadsAutoLoadEnabled(boolean enable) {
        mIsUploadsAutoLoadEnabled = enable;
        persistState();
    }

    public float getCardTextScrollSpeed() {
        return mCardTextScrollSpeed;
    }

    public void setCardTextScrollSpeed(float factor) {
        mCardTextScrollSpeed = factor;

        setCardTextAutoScrollEnabled(true);

        persistState();
    }

    /**
     * In the menu (see MENU_VIDEOS...). One it doesn't have isn't.
     */
    public boolean isMenuItemEnabled(int menu, long menuItems) {
        return (mMenuItemsByMenu[menu] & menuItems) == menuItems;
    }

    /**
     * In the menu, the ones it has
     */
    public void setMenuItemEnabled(int menu, long menuItems) {
        mMenuItemsByMenu[menu] |= menuItems & getMenuItems(menu);
        persistState();
    }

    public void setMenuItemDisabled(int menu, long menuItems) {
        mMenuItemsByMenu[menu] &= ~menuItems;
        persistState();
    }

    /**
     * In each menu that has them, e.g. for Child mode
     */
    public void setMenuItemsEnabled(long menuItems) {
        for (int menu = 0; menu < MENU_COUNT; menu++) {
            mMenuItemsByMenu[menu] |= menuItems & getMenuItems(menu);
        }
        persistState();
    }

    /**
     * In each menu
     */
    public void setMenuItemsDisabled(long menuItems) {
        for (int menu = 0; menu < MENU_COUNT; menu++) {
            mMenuItemsByMenu[menu] &= ~menuItems;
        }
        persistState();
    }

    /**
     * Every item of each menu, e.g. for Child mode. The ones past the int bits too (see MENU_ITEM_SUBSCRIPTION_GROUP).
     */
    public void setAllMenuItemsDisabled() {
        setMenuItemsDisabled(~0L);
    }

    /**
     * The ones each menu has on by default (see getDefaultMenuItems)
     */
    public void setDefaultMenuItemsEnabled() {
        for (int menu = 0; menu < MENU_COUNT; menu++) {
            mMenuItemsByMenu[menu] |= getDefaultMenuItems(menu) & getMenuItems(menu);
        }
        persistState();
    }

    /**
     * All the items of the menu, the ones off too
     */
    public List<Long> getMenuItemsOrdered(int menu) {
        return Collections.unmodifiableList(mMenuItemsOrderedByMenu.get(menu));
    }

    public int getMenuItemIndex(int menu, long menuItem) {
        return mMenuItemsOrderedByMenu.get(menu).indexOf(menuItem);
    }

    /**
     * Items of the menu in a new order, e.g. the enabled ones. The others come after them, in their order.
     * Left as they are when one isn't an item of the menu or one is there twice.
     */
    public void setMenuItemsOrder(int menu, List<Long> menuItems) {
        List<Long> menuItemsOrdered = mMenuItemsOrderedByMenu.get(menu);

        if (menuItems == null || !menuItemsOrdered.containsAll(menuItems) || new HashSet<>(menuItems).size() != menuItems.size()) {
            return;
        }

        List<Long> result = new ArrayList<>(menuItems);

        for (Long menuItem : menuItemsOrdered) {
            if (!result.contains(menuItem)) {
                result.add(menuItem);
            }
        }

        if (result.equals(menuItemsOrdered)) {
            return;
        }

        menuItemsOrdered.clear();
        menuItemsOrdered.addAll(result);

        persistState();
    }

    /**
     * All the items of the menu, at once
     */
    private long getMenuItems(int menu) {
        long result = 0;

        for (Long menuItem : mMenuItemsOrderedByMenu.get(menu)) {
            result |= menuItem;
        }

        return result;
    }

    public boolean isTopButtonEnabled(int button) {
        return (mTopButtons & button) == button;
    }

    public void setTopButtonEnabled(int button) {
        mTopButtons |= button;
        persistState();
    }

    public void setTopButtonDisabled(int button) {
        mTopButtons &= ~button;
        persistState();
    }

    public int getCardPreviewType() {
        return mCardPreviewType;
    }

    public void setCardPreviewType(int type) {
        mCardPreviewType = type;
        persistState();
    }

    public boolean isUnlocalizedTitlesEnabled() {
        return mIsUnlocalizedTitlesEnabled;
    }

    public void setUnlocalizedTitlesEnabled(boolean enabled) {
        mIsUnlocalizedTitlesEnabled = enabled;
        persistState();
    }

    /**
     * The cards of shorts show the date, looked up since they come without it (see ShortsDateManager)
     */
    public boolean isShortsDateEnabled() {
        return mIsShortsDateEnabled;
    }

    public void setShortsDateEnabled(boolean enabled) {
        mIsShortsDateEnabled = enabled;
        persistState();
    }

    /**
     * YouTube's badges as chips on the cards ("New", "4K"), in the skins that have them (see SkinTraits#hasCardBadges)
     */
    public boolean isCardBadgesEnabled() {
        return mCardBadges.getBoolean(0);
    }

    public void setCardBadgesEnabled(boolean enabled) {
        mCardBadges.set(0, enabled);
        persistState();
    }

    /**
     * An "HDR" chip on the cards of HDR videos the device plays in HDR (see HdrBadges): told once their formats are fetched, e.g. a
     * second after the card is focused. Off by default.
     */
    public boolean isCardHdrBadgeEnabled() {
        return mCardBadges.getBoolean(1);
    }

    public void setCardHdrBadgeEnabled(boolean enabled) {
        mCardBadges.set(1, enabled);
        persistState();
    }

    /**
     * The skin picked, of this account. The one the app shows can lag behind it (see Skins.getAppliedSkinId).
     */
    public int getSkinId() {
        return mSkinId;
    }

    public void setSkinId(int skinId) {
        mSkinId = skinId;
        persistState();
    }

    public boolean isUiTweakEnabled(long uiTweaks) {
        return (mUiTweaks & uiTweaks) == uiTweaks;
    }

    public void setUiTweakEnabled(long uiTweaks) {
        mUiTweaks |= uiTweaks;
        persistState();
    }

    public void setUiTweakDisabled(long uiTweaks) {
        mUiTweaks &= ~uiTweaks;
        persistState();
    }

    // Listed in display order. The id is what gets persisted, so never change or reuse one.
    private void initColorSchemes() {
        mColorSchemes.add(new ColorScheme(
                8,
                R.string.color_scheme_electric_blue,
                R.string.color_scheme_electric_blue_desc,
                "App.Theme.ElectricBlue.Player",
                "App.Theme.ElectricBlue.Browse",
                "App.Theme.ElectricBlue.Preferences",
                mContext));
        mColorSchemes.add(new ColorScheme(
                2,
                R.string.color_scheme_red,
                R.string.color_scheme_red_desc,
                "App.Theme.Red.Player",
                "App.Theme.Red.Browse",
                "App.Theme.Red.Preferences",
                mContext));
        mColorSchemes.add(new ColorScheme(
                1,
                R.string.color_scheme_dark_grey,
                R.string.color_scheme_dark_grey_desc,
                "App.Theme.DarkGrey.Player",
                "App.Theme.DarkGrey.Browse",
                "App.Theme.DarkGrey.Preferences",
                mContext));
        // Black / Dark Grey in the classic skin, as the gradients (see ColorScheme#isModernOnly)
        mColorSchemes.add(new ColorScheme(
                COLOR_SCHEME_GRAPHITE,
                R.string.color_scheme_graphite,
                R.string.color_scheme_graphite_desc,
                "App.Theme.DarkGrey.Player",
                "App.Theme.DarkGrey.Browse",
                "App.Theme.DarkGrey.Preferences",
                mContext));
        mColorSchemes.add(new ColorScheme(
                0,
                R.string.color_scheme_teal,
                R.string.color_scheme_teal_desc,
                null,
                null,
                null,
                mContext));
        mColorSchemes.add(new ColorScheme(
                6,
                R.string.color_scheme_dark_blue,
                R.string.color_scheme_dark_blue_desc,
                "App.Theme.Leanback.Blue.Player",
                "App.Theme.Leanback.Blue.Browse",
                "App.Theme.Leanback.Blue.Preferences",
                mContext));
        mColorSchemes.add(new ColorScheme(
                5,
                R.string.color_scheme_dark_grey_monochrome,
                R.string.color_scheme_dark_grey_monochrome_desc,
                "App.Theme.DarkGrey2.OLED.Player",
                "App.Theme.DarkGrey2.OLED.Browse",
                "App.Theme.DarkGrey2.Preferences",
                mContext));
        mColorSchemes.add(new ColorScheme(
                48,
                R.string.color_scheme_black,
                R.string.color_scheme_black_desc,
                "App.Theme.Black.Player",
                "App.Theme.Black.Browse",
                "App.Theme.Black.Preferences",
                mContext));
        mColorSchemes.add(new ColorScheme(
                47,
                R.string.color_scheme_black_monochrome,
                R.string.color_scheme_black_monochrome_desc,
                "App.Theme.Black.Monochrome.Player",
                "App.Theme.Black.Monochrome.Browse",
                "App.Theme.Black.Monochrome.Preferences",
                mContext));
        mColorSchemes.add(new ColorScheme(
                3,
                R.string.color_scheme_dark_grey_oled,
                R.string.color_scheme_dark_grey_oled_desc,
                "App.Theme.DarkGrey.OLED.Player",
                "App.Theme.DarkGrey.OLED.Browse",
                "App.Theme.DarkGrey.Preferences",
                mContext));
        mColorSchemes.add(new ColorScheme(
                4,
                R.string.color_scheme_teal_oled,
                R.string.color_scheme_teal_oled_desc,
                "App.Theme.Leanback.OLED.Player",
                "App.Theme.Leanback.OLED.Browse",
                null,
                mContext));
        mColorSchemes.add(new ColorScheme(
                7,
                R.string.color_scheme_dark_blue_oled,
                R.string.color_scheme_dark_blue_oled_desc,
                "App.Theme.Leanback.Blue.OLED.Player",
                "App.Theme.Leanback.Blue.OLED.Browse",
                "App.Theme.Leanback.Blue.Preferences",
                mContext));

        // The gradients of the modern and hybrid skins, Dark Grey in the classic one (see GradientThemes)
        for (GradientThemes.GradientTheme theme : GradientThemes.getAll()) {
            mColorSchemes.add(new ColorScheme(
                    theme.id,
                    theme.nameResId,
                    theme.descriptionResId,
                    "App.Theme.DarkGrey.Player",
                    "App.Theme.DarkGrey.Browse",
                    "App.Theme.DarkGrey.Preferences",
                    mContext));
        }

        // User-created custom gradient theme (CustomTheme)
        mColorSchemes.add(new ColorScheme(
                CustomTheme.CUSTOM_SCHEME_ID,
                R.string.color_scheme_custom,
                R.string.color_scheme_custom_desc,
                "App.Theme.DarkGrey.Player",
                "App.Theme.DarkGrey.Browse",
                "App.Theme.DarkGrey.Preferences",
                mContext));
    }

    /**
     * @param isSameAccount see SettingsRecord#read
     */
    private void restoreState(boolean isSameAccount) {
        String data = mUnreadGuard.read(isSameAccount);

        String[] split = Helpers.splitData(data);

        //mIsCardAnimatedPreviewsEnabled = Helpers.parseBoolean(split, 0, true);
        mVideoGridScale = Helpers.parseFloat(split, 1, 1.0f); // 4 cards in a row
        mUIScale = Helpers.parseFloat(split, 2, 1.0f);
        // 3: below, its default is the skin's
        mIsCardMultilineTitleEnabled = Helpers.parseBoolean(split, 4, true);
        mChannelCategorySorting = Helpers.parseInt(split, 5, CHANNEL_SORTING_MOST_RELEVANT);
        mPlaylistsStyle = Helpers.parseInt(split, 6, PLAYLISTS_STYLE_GRID);
        mCardTitleLinesNum = Helpers.parseInt(split, 7, 1);
        mIsCardTextAutoScrollEnabled = Helpers.parseBoolean(split, 8, true);
        mIsUploadsOldLookEnabled = Helpers.parseBoolean(split, 9, false);
        mIsUploadsAutoLoadEnabled = Helpers.parseBoolean(split, 10, true);
        mCardTextScrollSpeed = Helpers.parseFloat(split, 11, 2);
        mMenuItems = Helpers.parseLong(split, 12, MENU_ITEM_DEFAULT);
        mTopButtons = Helpers.parseInt(split, 13, TOP_BUTTON_DEFAULT);
        // 14
        mThumbQuality = Helpers.parseInt(split, 15, ClickbaitRemover.THUMB_QUALITY_DEFAULT);
        mIsCardMultilineSubtitleEnabled = Helpers.parseBoolean(split, 16, true);
        mMenuItemsOrdered = Helpers.parseLongList(split, 17);
        mIsChannelsFilterEnabled = Helpers.parseBoolean(split, 18, true);
        mIsChannelSearchBarEnabled = Helpers.parseBoolean(split, 19, true);
        mIsPinnedChannelRowsEnabled = Helpers.parseBoolean(split, 20, true);
        mCardPreviewType = Helpers.parseInt(split, 21, CARD_PREVIEW_DISABLED);
        mIsUnlocalizedTitlesEnabled = Helpers.parseBoolean(split, 22, false);
        mUiTweaks = Helpers.parseLong(split, 23, UI_TWEAK_DEFAULT);
        mIsShortsDateEnabled = Helpers.parseBoolean(split, 24, false);
        // 25 - 31: restoreMenus
        // New users get the hybrid skin: a new account, or a first start, without settings of its own (saved at once below, so an
        // update keeps it). An existing account keeps its look: classic for settings saved before there were skins and for the
        // ones never saved (the defaults of an account that changed none). An account signed in from None has None's look
        // (see AppPrefs.isNewProfile).
        boolean isNewUser = TextUtils.isEmpty(data) && mPrefs.isNewProfile();
        mSkinId = Helpers.parseInt(split, 32, isNewUser ? SKIN_HYBRID : SKIN_CLASSIC);
        mColorSchemeId = Helpers.parseInt(split, 3, getDefaultColorSchemeId(mSkinId));
        // 33: restoreMenus
        mAddToPlaylistSorting = Helpers.parseInt(split, 34, ADD_TO_PLAYLIST_SORTING_NAME);
        mPlaylistsSorting = Helpers.parseInt(split, 35, PLAYLISTS_SORTING_NAME);
        String savedCustomTheme = Helpers.parseStr(split, 36);
        CustomTheme decodedCustomTheme = CustomTheme.decode(savedCustomTheme);
        mHasCustomTheme = decodedCustomTheme != null;
        mCustomTheme = decodedCustomTheme != null ? decodedCustomTheme : CustomTheme.defaultTheme();
        // YouTube's, also in settings saved before there was a choice: a change made in another app stays (#290)
        mPlaylistOrderSource = Helpers.parseInt(split, 37, PLAYLIST_ORDER_YOUTUBE);

        int idx = -1;
        for (Long menuItem : MENU_ITEM_DEFAULT_ORDER) {
            idx++;
            if (!mMenuItemsOrdered.contains(menuItem)) {
                if (idx < mMenuItemsOrdered.size()) {
                    mMenuItemsOrdered.add(idx, menuItem);
                } else {
                    mMenuItemsOrdered.add(menuItem);
                }

                boolean isEnabled = (MENU_ITEM_DEFAULT & menuItem) == menuItem;
                if (isEnabled) {
                    mMenuItems |= menuItem;
                }
            }
        }

        for (ContextMenuProvider provider : new ContextMenuManager(mContext).getProviders()) {
            if (!mMenuItemsOrdered.contains(provider.getId())) {
                mMenuItemsOrdered.add(provider.getId());
            }
        }

        mCardBadges.read(isSameAccount);
        mCardBadges.saveEdits();

        updateDefaultValues();

        restoreMenus(split);
        mUnreadGuard.onRestored();

        if (isNewUser) {
            mPersistStateInt.post();
        }
    }

    /**
     * Of an account that never saved one: Electric Blue Gradient in the modern and hybrid skins, Electric Blue in the classic one
     */
    private static int getDefaultColorSchemeId(int skinId) {
        return skinId == SKIN_CLASSIC ? COLOR_SCHEME_ELECTRIC_BLUE : COLOR_SCHEME_ELECTRIC_BLUE_GRADIENT;
    }

    /**
     * The items of each menu and their order. Saved before each menu had its own: the ones of all of them, as far as the menu
     * has them, in their order. The sidebar one had a fixed order: it keeps it. Not interested is new to Subscriptions: it's off there.
     * The subscription group one was last and off: it's put above the sidebar one and on, once, where it's still like that.
     * Hide was only in Subscriptions: it's new to the other card menus, so it's on there as by default.
     * Add to Playlists/Delete playlist was down by Add/Remove from the home screen: it's put right below its default neighbour,
     * once, where it's still below it.
     */
    private void restoreMenus(String[] split) {
        List<Long> menuItems = Helpers.parseLongList(split, 25);
        boolean isSubscriptionGroupPlaced = Helpers.parseBoolean(split, 31, false);
        boolean isSaveRemovePlaylistPlaced = Helpers.parseBoolean(split, 33, false);
        List<ContextMenuProvider> providers = new ContextMenuManager(mContext).getProviders();

        mMenuItemsOrderedByMenu.clear();

        for (int menu = 0; menu < MENU_COUNT; menu++) {
            List<Long> defaultOrder = getDefaultMenuItemsOrder(menu);
            List<Long> order;

            if (menu < menuItems.size()) {
                order = Helpers.parseLongList(split, 26 + menu);
                mMenuItemsByMenu[menu] = menuItems.get(menu);
            } else {
                order = new ArrayList<>(menu == MENU_SIDEBAR ? defaultOrder : mMenuItemsOrdered);
                mMenuItemsByMenu[menu] = menu == MENU_SUBSCRIPTIONS ? mMenuItems & ~MENU_ITEM_NOT_INTERESTED : mMenuItems;
            }

            List<Long> items = new ArrayList<>(defaultOrder);

            for (ContextMenuProvider provider : providers) {
                if (provider.getMenuType() == getProviderMenuType(menu) && !items.contains(provider.getId())) {
                    items.add(provider.getId());
                }
            }

            order.retainAll(items);

            boolean isSubscriptionGroupMoved = !isSubscriptionGroupPlaced && !order.isEmpty()
                    && order.get(order.size() - 1) == MENU_ITEM_SUBSCRIPTION_GROUP
                    && (mMenuItemsByMenu[menu] & MENU_ITEM_SUBSCRIPTION_GROUP) == 0;

            // The ones new to the menu
            int idx = -1;
            for (Long menuItem : defaultOrder) {
                idx++;
                if (!order.contains(menuItem)) {
                    if (idx < order.size()) {
                        order.add(idx, menuItem);
                    } else {
                        order.add(menuItem);
                    }

                    mMenuItemsByMenu[menu] |= getDefaultMenuItems(menu) & menuItem;
                }
            }

            for (Long menuItem : items) {
                if (!order.contains(menuItem)) {
                    order.add(menuItem);
                }
            }

            if (isSubscriptionGroupMoved) {
                order.remove((Long) MENU_ITEM_SUBSCRIPTION_GROUP);
                order.add(order.indexOf(MENU_ITEM_PIN_TO_SIDEBAR), MENU_ITEM_SUBSCRIPTION_GROUP);
                mMenuItemsByMenu[menu] |= MENU_ITEM_SUBSCRIPTION_GROUP;
            }

            if (!isSaveRemovePlaylistPlaced) {
                placeAfterDefaultNeighbour(order, defaultOrder, MENU_ITEM_SAVE_REMOVE_PLAYLIST);
            }

            mMenuItemsOrderedByMenu.add(order);
            mMenuItemsByMenu[menu] &= getMenuItems(menu);
        }
    }

    /**
     * Right below the item above it in the default order, where it's below that one
     */
    private static void placeAfterDefaultNeighbour(List<Long> order, List<Long> defaultOrder, long menuItem) {
        int defaultIdx = defaultOrder.indexOf(menuItem);

        if (defaultIdx < 1) {
            return;
        }

        int neighbourIdx = order.indexOf(defaultOrder.get(defaultIdx - 1));

        if (neighbourIdx == -1 || order.indexOf(menuItem) <= neighbourIdx) {
            return;
        }

        order.remove((Long) menuItem);
        order.add(neighbourIdx + 1, menuItem);
    }

    /**
     * The items the menu can have, the ones of the providers aside (see ContextMenuManager)
     */
    private static List<Long> getDefaultMenuItemsOrder(int menu) {
        if (menu == MENU_SIDEBAR) {
            return Arrays.asList(SIDEBAR_MENU_DEFAULT_ORDER);
        }

        long menuItems = CARD_MENU_ITEMS;

        switch (menu) {
            case MENU_SUBSCRIPTIONS:
                menuItems |= MENU_ITEM_NOT_INTERESTED | MENU_ITEM_SEARCH_SUBSCRIPTIONS;
                break;
            case MENU_HISTORY:
                menuItems |= MENU_ITEM_REMOVE_FROM_HISTORY | MENU_ITEM_CLEAR_HISTORY | MENU_ITEM_SEARCH_HISTORY;
                break;
            case MENU_PLAYLISTS:
                menuItems |= MENU_ITEM_CREATE_PLAYLIST | MENU_ITEM_CREATE_LOCAL_PLAYLIST | MENU_ITEM_RENAME_PLAYLIST
                        | MENU_ITEM_COPY_PLAYLIST_TO_YOUTUBE | MENU_ITEM_MERGE_PLAYLIST | MENU_ITEM_PLAYLIST_ORDER;
                // The playlists keep the hidden videos: nothing is hidden there (see HiddenVideosData.isSupportedSection)
                menuItems &= ~MENU_ITEM_HIDE;
                break;
            default:
                // Search My videos: My videos' cards have this menu
                menuItems |= MENU_ITEM_NOT_INTERESTED | MENU_ITEM_NOT_RECOMMEND_CHANNEL | MENU_ITEM_SEARCH_MY_VIDEOS;
                break;
        }

        List<Long> result = new ArrayList<>();

        for (Long menuItem : MENU_ITEM_DEFAULT_ORDER) {
            if ((menuItems & menuItem) == menuItem) {
                result.add(menuItem);
            }
        }

        return result;
    }

    private static long getDefaultMenuItems(int menu) {
        return menu == MENU_SUBSCRIPTIONS ? MENU_ITEM_DEFAULT & ~MENU_ITEM_NOT_INTERESTED : MENU_ITEM_DEFAULT;
    }

    private static int getProviderMenuType(int menu) {
        return menu == MENU_SIDEBAR ? ContextMenuProvider.MENU_TYPE_SECTION : ContextMenuProvider.MENU_TYPE_VIDEO;
    }

    public void persistNow() {
        mPersistStateInt.post();
    }

    private void persistState() {
        onDataChange();
        // Saved right away: a save still pending when the account changes is dropped (see onProfileChanged),
        // so e.g. a color scheme picked just before switching the account was lost
        mPersistStateInt.post();
    }

    private void persistStateInt() {
        if (mUnreadGuard.readBeforeSave()) {
            mPrefs.setProfileData(MAIN_UI_DATA, getState());
        }

        mCardBadges.save();
    }

    private String getState() {
        List<Long> menuItems = new ArrayList<>();

        for (long items : mMenuItemsByMenu) {
            menuItems.add(items);
        }

        return Helpers.mergeData(null,
                mVideoGridScale, mUIScale, mColorSchemeId, mIsCardMultilineTitleEnabled,
                mChannelCategorySorting, mPlaylistsStyle, mCardTitleLinesNum, mIsCardTextAutoScrollEnabled,
                mIsUploadsOldLookEnabled, mIsUploadsAutoLoadEnabled, mCardTextScrollSpeed, mMenuItems, mTopButtons,
                null, mThumbQuality, mIsCardMultilineSubtitleEnabled, Helpers.mergeList(mMenuItemsOrdered),
                mIsChannelsFilterEnabled, mIsChannelSearchBarEnabled, mIsPinnedChannelRowsEnabled, mCardPreviewType,
                mIsUnlocalizedTitlesEnabled, mUiTweaks, mIsShortsDateEnabled, Helpers.mergeList(menuItems),
                Helpers.mergeList(mMenuItemsOrderedByMenu.get(MENU_VIDEOS)),
                Helpers.mergeList(mMenuItemsOrderedByMenu.get(MENU_SUBSCRIPTIONS)),
                Helpers.mergeList(mMenuItemsOrderedByMenu.get(MENU_HISTORY)),
                Helpers.mergeList(mMenuItemsOrderedByMenu.get(MENU_PLAYLISTS)),
                Helpers.mergeList(mMenuItemsOrderedByMenu.get(MENU_SIDEBAR)),
                true, // the subscription group item placed (see restoreMenus)
                mSkinId,
                true, // the Add to Playlists/Delete playlist item placed (see restoreMenus)
                mAddToPlaylistSorting, mPlaylistsSorting,
                mHasCustomTheme ? mCustomTheme.encode() : null,
                mPlaylistOrderSource);
    }

    public static class ColorScheme {
        public final int id;
        public final int nameResId;
        private final int mDescriptionResId;
        public final int playerThemeResId;
        public final int browseThemeResId;
        public final int settingsThemeResId;

        public ColorScheme(int id,
                           int nameResId,
                           int descriptionResId,
                           String playerTheme,
                           String browseTheme,
                           String settingsTheme,
                           Context context) {
            this.id = id;
            this.nameResId = nameResId;
            mDescriptionResId = descriptionResId;
            this.playerThemeResId = Helpers.getResourceId(playerTheme, "style", context);
            this.browseThemeResId = Helpers.getResourceId(browseTheme, "style", context);
            this.settingsThemeResId = Helpers.getResourceId(settingsTheme, "style", context);
        }

        /**
         * A gradient behind the screens of the modern and hybrid skins (see GradientThemes, CustomTheme)
         */
        public boolean isGradient() {
            return id == CustomTheme.CUSTOM_SCHEME_ID || GradientThemes.find(id) != null;
        }

        /**
         * Without a look of its own in the classic skin, which shows it as Black / Dark Grey (its classic themes are Dark
         * Grey's): the gradients, Custom and Graphite
         */
        public boolean isModernOnly() {
            return isGradient() || id == COLOR_SCHEME_GRAPHITE;
        }

        /**
         * Its colors in a skin, in a few words: the same in each, but a modern-only one's, which is Black / Dark Grey in the
         * classic one
         */
        public int getDescriptionResId(int skinId) {
            return skinId == SKIN_CLASSIC && isModernOnly() ? R.string.color_scheme_dark_grey_desc : mDescriptionResId;
        }
    }

    private void updateDefaultValues() {
        // Enable only certain items (not all, like it was)
        if (mMenuItems >>> 30 == 0b1) { // check leftmost bit (old format)
            int bits = 32 - 27;
            mMenuItems = mMenuItems << bits >>> bits; // remove auto enabled bits
        }

        if (mChannelCategorySorting == CHANNEL_SORTING_NAME2) {
            mChannelCategorySorting = CHANNEL_SORTING_NAME;
        }

        if (mChannelCategorySorting == CHANNEL_SORTING_DEFAULT) {
            mChannelCategorySorting = CHANNEL_SORTING_MOST_RELEVANT;
        }
    }

    @Override
    public void onProfileChanged() {
        restoreAgain(false);
    }

    @Override
    public void onProfileSelectedAgain() {
        restoreAgain(true);
    }

    private void restoreAgain(boolean isSameAccount) {
        // Already the new account: a pending save would put the old account's values there
        mPersistStateInt.cancel();
        restoreState(isSameAccount);
        onDataChange();
    }

    @Override
    public void persistPendingData() {
        mPersistStateInt.flush();
        mUnreadGuard.readBeforeSave();
        mCardBadges.saveEdits();
    }

    @Override
    public void onProfileDataSynced(Set<String> keys) {
        if (keys.contains(MAIN_UI_DATA) || keys.contains(CARD_BADGES_DATA)) {
            restoreAgain(true);
        }
    }

    /**
     * The next instance reads the saved values again. This one stops following the profiles: it would read them again on each
     * change and save its values into them before the account changes (see AppPrefs.persistPendingData).
     */
    static void resetInstanceForTesting() {
        if (sInstance != null) {
            sInstance.mPrefs.removeListener(sInstance);
        }

        sInstance = null;
    }
}
