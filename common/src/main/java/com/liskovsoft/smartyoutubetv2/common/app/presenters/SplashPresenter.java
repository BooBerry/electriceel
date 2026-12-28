package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.view.Choreographer;

import androidx.annotation.Nullable;

import com.liskovsoft.googleapi.oauth2.impl.GoogleSignInService;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.helpers.DeviceHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.VideoStateController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.AccountSelectionPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.BootDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.BrowseView;
import com.liskovsoft.smartyoutubetv2.common.app.views.SplashView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ViewManager;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.AutoFrameRateHelper;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.AppExits;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.DataSubmitter;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStart;
import com.liskovsoft.smartyoutubetv2.common.misc.AiSListManager;
import com.liskovsoft.smartyoutubetv2.common.misc.BlockedChannelResolver;
import com.liskovsoft.smartyoutubetv2.common.misc.GDriveBackupWorker;
import com.liskovsoft.smartyoutubetv2.common.misc.LocalDriveBackupWorker;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager.AccountChangeListener;
import com.liskovsoft.smartyoutubetv2.common.misc.StreamReminderService;
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.HideContentData;
import com.liskovsoft.smartyoutubetv2.common.prefs.HomeScreenPlaylistsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.LocaleData;
import com.liskovsoft.smartyoutubetv2.common.proxy.ProxyManager;
import com.liskovsoft.smartyoutubetv2.common.utils.IntentExtractor;
import com.liskovsoft.smartyoutubetv2.common.storage.StorageSync;
import com.liskovsoft.smartyoutubetv2.common.utils.PasswordDialog;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.ArrayList;
import java.util.List;

public class SplashPresenter extends BasePresenter<SplashView> {
    private static final String TAG = SplashPresenter.class.getSimpleName();
    private static final long APP_INIT_DELAY_MS = 10_000;
    /**
     * After the start's background tasks (see APP_INIT_DELAY_MS), not with them: they don't all run at once
     */
    private static final long UPDATES_CHECK_DELAY_MS = 20_000;
    /**
     * The longest wait for the frame that lays out the player's window (see runPerViewTasksAfterLayout): it took up to 0.4 s on a
     * Shield and 0.75 s on an onn 4K Pro, while the display switched modes
     */
    private static final long LAYOUT_TIMEOUT_MS = 1_500;
    /**
     * The longest wait for the app to take the account selected (see selectAccountOf)
     */
    private static final long ACCOUNT_TIMEOUT_MS = 3_000;
    @SuppressLint("StaticFieldLeak")
    private static SplashPresenter sInstance;
    private static boolean sRunOnce;
    /**
     * The process has had an intent: the next one didn't start it
     */
    private static boolean sIsIntentApplied;
    private boolean mRunPerInstance;
    /**
     * The intent processed is the one the process was started with
     */
    private boolean mIsLaunchIntent;
    private final List<IntentProcessor> mIntentChain = new ArrayList<>();
    private String mBridgePackageName;
    private final Runnable mRunBackgroundTasks = this::runBackgroundTasks;
    private final Runnable mCheckForUpdates = this::checkForUpdates;
    private final Runnable mRunPendingPerViewTasks = this::runPendingPerViewTasks;
    /**
     * The app has taken the account selected: its settings and saved positions are in use (see selectAccountOf). After the other listeners.
     */
    private final AccountChangeListener mOnAccountSelected = account -> Utils.post(mRunPendingPerViewTasks);
    /**
     * The intent whose account was selected (see selectAccountOf): once, even if it couldn't be
     */
    @Nullable
    private Intent mAccountIntent;
    /**
     * The intent waits for its account to be selected after the master password was entered: it isn't asked again
     */
    private boolean mIsMasterPasswordEntered;
    /**
     * The intent waits for the player's window to be laid out (see runPerViewTasksAfterLayout) or its account to be selected (see
     * selectAccountOf)
     */
    private boolean mIsPerViewTasksPending;
    /**
     * Whether the app's screen was visible as the intent that waits came, null when none waits (see enablePlayerOnlyModeIfNeeded)
     */
    @Nullable
    private Boolean mWasTopViewVisible;

    private interface IntentProcessor {
        boolean process(Intent intent);
    }

    private SplashPresenter(Context context) {
        super(context);
    }

    public static SplashPresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new SplashPresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    public static void unhold() {
        if (sInstance != null) {
            Utils.removeCallbacks(sInstance.mRunBackgroundTasks, sInstance.mCheckForUpdates, sInstance.mRunPendingPerViewTasks);
            MediaServiceManager.instance().removeAccountListener(sInstance.mOnAccountSelected);
        }
        sInstance = null;
    }

    @Override
    public void onViewInitialized() {
        if (getView() == null) {
            return;
        }

        Utils.cancelFinishTheApp(getContext());

        runOnceTasks();
        runPerInstanceTasks();

        if (mIsPerViewTasksPending) {
            // An intent waits for the player's window or its account: this one is the view's newest, and is the one opened then
            return;
        }

        if (releasePlayerDisplayMode(getView().getNewIntent())) {
            runPerViewTasksAfterLayout();
        } else {
            runPerViewTasks();
        }
    }

    /**
     * FIX: a link (a launcher card, another app, a test intent) that opens a video in a player still holding the display mode of
     * the video before. The player's window came back with that mode: the display switched to the old video's mode, then to the new
     * one's (2 mode sets on a Shield after Home, 3 with the player on screen as the link came, the screen blank for each). Released
     * here, the new video's mode is the only one asked for.
     *
     * @return true if the player's window had a mode: the link is to be opened once the window has been laid out without it
     */
    private boolean releasePlayerDisplayMode(Intent intent) {
        if (!isVideoOpenedBy(intent)) {
            return false;
        }

        PlaybackPresenter playbackPresenter = PlaybackPresenter.instance(getContext());

        if (!AutoFrameRateHelper.instance(null).releaseMode(ViewManager.getMotherActivity(playbackPresenter.getView()))) {
            return false;
        }

        // As the link came: the wait may change it
        mWasTopViewVisible = getViewManager().isTopViewVisible();

        return true;
    }

    /**
     * Whether the intent opens a video in the player: none of the processors before the video's one takes it, and it isn't queued
     * (see initIntentChain, to keep in step with it)
     */
    private boolean isVideoOpenedBy(Intent intent) {
        // In the processors' order: the one that takes an intent keeps it from the next ones
        if (IntentExtractor.extractSearchText(intent) != null || IntentExtractor.isStartVoiceCommand(intent)) {
            return false;
        }

        try {
            if (IntentExtractor.extractChannelId(intent) != null) {
                return false;
            }
        } catch (IllegalArgumentException e) {
            // Its processor tells it, and leaves the intent to the next ones
        }

        if (IntentExtractor.extractPlaylistId(intent) != null || IntentExtractor.isSignInUrl(intent)) {
            return false;
        }

        if (IntentExtractor.extractVideoId(intent) == null) {
            return false;
        }

        PlaybackPresenter playbackPresenter = PlaybackPresenter.instance(getContext());

        // Queued: the video playing goes on, in its mode
        return !(IntentExtractor.isAddToQueueIntent(intent) && playbackPresenter.getView() != null && playbackPresenter.getVideo() != null);
    }

    /**
     * FIX: the player's window takes the release of its mode (see releasePlayerDisplayMode) with its next layout. Android 11 showed
     * the window again with the old mode when the player was brought back before that: a Shield set 4 modes rather than 3 (the
     * default, the old video's, the default, the new video's). The frame's layout comes after its callbacks, so the link is
     * opened by a message posted from one: 2 mode sets.
     */
    private void runPerViewTasksAfterLayout() {
        mIsPerViewTasksPending = true;

        Choreographer.getInstance().postFrameCallback(frameTimeNanos -> Utils.post(mRunPendingPerViewTasks));
        // No frame (e.g. a display that stalls on a mode switch): the link is opened all the same
        Utils.postDelayed(mRunPendingPerViewTasks, LAYOUT_TIMEOUT_MS);
    }

    /**
     * A home screen channel is its account's (see HomeScreenPlaylistsData): what's opened from it is opened as the account, whichever is
     * selected, and the account stays selected. Its progress, history and settings are the ones used then.
     * <p>
     * The video still playing (e.g. in the background) is saved first, as the account it was played as. The app takes the account's
     * settings and saved positions a moment after it's selected (see MediaServiceManager#onAccountChanged): the intent waits for that.
     *
     * @return the intent waits: it's opened by runPendingPerViewTasks
     */
    private boolean selectAccountOf(Intent intent) {
        String accountId = IntentExtractor.extractATVAccountId(intent);
        HomeScreenPlaylistsData data = HomeScreenPlaylistsData.instance(getContext());

        if (intent == mAccountIntent || !data.hasAccount(accountId) || data.isSelectedAccount(accountId)) {
            return false;
        }

        mAccountIntent = intent;
        mIsPerViewTasksPending = true;

        if (mWasTopViewVisible == null) {
            // As the intent came: the wait may change it
            mWasTopViewVisible = getViewManager().isTopViewVisible();
        }

        MediaServiceManager manager = MediaServiceManager.instance();
        VideoStateController stateController = PlaybackPresenter.instance(getContext()).getController(VideoStateController.class);

        if (stateController != null) {
            stateController.leaveVideo();
        }

        manager.runAfterHistoryUpdate(() -> {
            manager.addAccountListener(mOnAccountSelected);
            Utils.postDelayed(mRunPendingPerViewTasks, ACCOUNT_TIMEOUT_MS);
            // Not AccountSelectionPresenter's: the channels are of every account, there's nothing to update in them
            getSignInService().selectAccount(data.findAccount(accountId));
        });

        return true;
    }

    private void runPendingPerViewTasks() {
        Utils.removeCallbacks(mRunPendingPerViewTasks);
        MediaServiceManager.instance().removeAccountListener(mOnAccountSelected);

        if (!mIsPerViewTasksPending) {
            return;
        }

        mIsPerViewTasksPending = false;

        if (getView() != null) {
            runPerViewTasks();
        }

        if (!mIsPerViewTasksPending) { // it doesn't wait again, for its account
            mWasTopViewVisible = null;
            mIsMasterPasswordEntered = false;
        }
    }

    private void runOnceTasks() {
        if (!sRunOnce) {
            sRunOnce = true;
            // The first video's default formats ask for the codecs' support on the main thread: the device's codec list, slow to build,
            // is built here in the background instead (a link that opens a video at once may still wait for it, not longer)
            RxHelper.runAsync(DeviceHelpers::prefetchCodecCapabilities);
            initGlobalPrefs();
            initLocaleData();
            initHideContentData();
            initProxy();
            initVideoStateService();
            initStreamReminderService();
            initAiSList();
            startStorageSync();
        }
    }

    /**
     * Settings → System → Storage sync: from the start, so the first screens already have the settings changed on the other
     * devices meanwhile. In the background: the app never waits for the server. After initGlobalPrefs: the accounts it syncs are
     * read from there.
     */
    private void startStorageSync() {
        if (getContext() != null) {
            StorageSync.instance(getContext()).start();
        }
    }

    private void runPerInstanceTasks() {
        if (!mRunPerInstance) {
            mRunPerInstance = true;
            Utils.postDelayed(mRunBackgroundTasks, APP_INIT_DELAY_MS);
            initIntentChain();
        }
    }

    private void runPerViewTasks() {
        Intent intent = getView().getNewIntent(); // the view is finished below

        // Before anything of the account's: its password is asked for below. Not before the master password is entered.
        if (!isMasterPasswordAsked() && selectAccountOf(intent)) {
            return;
        }

        Utils.postDelayed(mCheckForUpdates, UPDATES_CHECK_DELAY_MS);
        Utils.updateRemoteControlService(getContext());

        checkMasterPassword(() -> applyNewIntent(getView().getNewIntent()));

        showAccountSelectionIfNeeded(intent); // should be placed after Intent chain
        checkAccountPassword();
    }

    private void runBackgroundTasks() {
        YouTubeServiceManager.instance().refreshCacheIfNeeded(); // warm up player engine
        Utils.updateChannels(getContext());
        GDriveBackupWorker.schedule(getContext());
        // The Drive sign-in of before each account had its own goes to its accounts now, on a thread of its own (see
        // OAuth2AccountManager#moveSharedSignIns): not once Settings are opened, which would show those accounts not signed in to Drive
        GoogleSignInService.instance();
        LocalDriveBackupWorker.schedule(getContext());
        if (getContext() != null) {
            Context context = getContext().getApplicationContext();
            // The ANRs and native crashes since the last start, before the data is submitted
            RxHelper.execute(RxHelper.fromRunnable(() -> AppExits.recordNew(context)),
                    () -> DataSubmitter.autoSubmit(context)); // Settings → Debugging → Submit data on startup
            // The blocked channels without an id (e.g. blocked by a version before the ids) get it, the avatars are found
            BlockedChannelResolver.instance(context).resolve();
        }
    }

    private void showAccountSelectionIfNeeded(Intent intent) {
        if (HomeScreenPlaylistsData.instance(getContext()).hasAccount(IntentExtractor.extractATVAccountId(intent))) {
            return; // a home screen channel's: opened as its account (see selectAccountOf)
        }

        AccountSelectionPresenter.instance(getContext()).show();
    }

    private void checkAccountPassword() {
        AccountsData data = AccountsData.instance(getContext());
        // Block even if the password was accepted before
        if (data.getAccountPassword() != null) {
            data.setPasswordAccepted(false);
            PlaybackPresenter.instance(getContext()).forceFinish();
            BrowsePresenter.instance(getContext()).updateSections();
        }
    }

    private void checkForUpdates() {
        BootDialogPresenter updatePresenter = BootDialogPresenter.instance(getContext());
        updatePresenter.start();
    }

    private void initVideoStateService() {
        if (getContext() != null) {
            VideoStateService.instance(getContext());
        }
    }

    private void initAiSList() {
        // Load cached lists early so the first Home rows are filtered
        AiSListManager.instance(getContext());
    }

    private void initStreamReminderService() {
        if (getContext() != null) {
            StreamReminderService.instance(getContext()).startStop();
        }
    }

    /**
     * Need to be the first line and executed on earliest stage once.<br/>
     * Do init media service language and context.<br/>
     * NOTE: this command should run before using any of the media service api.
     */
    private void initGlobalPrefs() {
        Log.d(TAG, "initGlobalData called...");

        if (getContext() != null) {
            // 1) Auth token storage init
            // 2) Media service language setup (I assume that context has proper language)
            GlobalPreferences.instance(getContext());
        }
    }

    /**
     * Before an account change: it puts the account's language and country in use
     */
    private void initLocaleData() {
        if (getContext() != null) {
            LocaleData.instance(getContext());
        }
    }

    /**
     * Before an account change: it puts the account's hidden content and Shorts quick toggle in use
     */
    private void initHideContentData() {
        if (getContext() != null) {
            HideContentData.instance(getContext());
        }
    }

    private void initProxy() {
        if (getContext() != null) {
            // Apply proxy config after global prefs but before starting networking.
            if (GeneralData.instance(getContext()).isProxyEnabled()) {
                new ProxyManager(getContext()).configureSystemProxy();
            }
        }
    }

    public String getBridgePackageName() {
        return mBridgePackageName;
    }

    private void initIntentChain() {
        mIntentChain.add(intent -> {
            String accountName = IntentExtractor.extractAccountName(intent);

            if (accountName != null) {
                List<Account> accounts = getSignInService().getAccounts();
                for (Account account : accounts) {
                    if (Helpers.equals(account.getName(), accountName)) {
                        AccountSelectionPresenter.instance(getContext()).selectAccount(account);
                        break;
                    }
                }
            }

            return false;
        });

        mIntentChain.add(intent -> {
            String searchText = IntentExtractor.extractSearchText(intent);

            if (searchText != null || IntentExtractor.isStartVoiceCommand(intent)) {
                SearchPresenter searchPresenter = SearchPresenter.instance(getContext());
                if (IntentExtractor.isInstantPlayCommand(intent)) {
                    searchPresenter.startPlay(searchText);
                } else {
                    searchPresenter.startSearch(searchText);
                }
                return true;
            }

            return false;
        });

        mIntentChain.add(intent -> {
            String channelId = null;

            try {
                channelId = IntentExtractor.extractChannelId(intent);
            } catch (IllegalArgumentException e) {
                MessageHelpers.showLongMessage(getContext(), e.getMessage());
            }

            if (channelId != null) {
                ChannelPresenter channelPresenter = ChannelPresenter.instance(getContext());
                channelPresenter.openChannel(channelId);
                return true;
            }

            return false;
        });

        mIntentChain.add(intent -> {
            String playlistId = IntentExtractor.extractPlaylistId(intent);

            if (playlistId != null) {
                Video video = new Video();
                video.playlistId = playlistId;
                ChannelUploadsPresenter.instance(getContext()).openChannel(video);
                return true;
            }

            return false;
        });

        // A sign-in page with its code (e.g. the app's own sign-in QR code, opened on this device): the code is entered or approved on
        // another device, the sign-in screen shows a new one to do it with (4Z0TV6X2 #1, #2: two codes were played as videos)
        mIntentChain.add(intent -> {
            if (IntentExtractor.isSignInUrl(intent)) {
                YTSignInPresenter.instance(getContext()).start();
                return true;
            }

            return false;
        });

        // Should come after playlist
        mIntentChain.add(intent -> {
            String videoId = IntentExtractor.extractVideoId(intent);

            if (videoId != null) {
                long timeMs = IntentExtractor.extractVideoTimeMs(intent);
                PlaybackPresenter playbackPresenter = PlaybackPresenter.instance(getContext());

                // Something is playing (or paused) in the player: queue it instead of replacing it
                if (IntentExtractor.isAddToQueueIntent(intent) && playbackPresenter.getView() != null && playbackPresenter.getVideo() != null) {
                    addToPlaybackQueue(videoId, timeMs);
                    return true;
                }

                // What the video's fetch waits for (the TV poToken, the player's data) is got ready from now, not once the player
                // screen is up (see MediaServiceManager#warmUpPlaybackForLink)
                MediaServiceManager.instance().warmUpPlaybackForLink(videoId);
                boolean finishOnEnded = IntentExtractor.hasFinishOnEndedFlag(intent);
                boolean incognito = IntentExtractor.isIncognitoIntent(intent);
                // The intent the app was started with: the video's start is timed from the start of the process (see VideoStarts)
                playbackPresenter.openVideo(videoId, finishOnEnded, timeMs, incognito, IntentExtractor.extractATVProgress(intent),
                        mIsLaunchIntent ? VideoStart.TRIGGER_COLD_INTENT : VideoStart.TRIGGER_INTENT);

                enablePlayerOnlyModeIfNeeded(intent);

                return true;
            }

            return false;
        });

        // NOTE: doesn't work very well. E.g. there's problems with focus or conflicts with 'boot to' section option.
        mIntentChain.add(intent -> {
            if (!GeneralData.instance(getContext()).isSelectChannelSectionEnabled()) {
                return false;
            }

            int sectionId = -1;

            // ATV channel icon clicked
            if (IntentExtractor.isSubscriptionsUrl(intent)) {
                sectionId = MediaGroup.TYPE_SUBSCRIPTIONS;
            } else if (IntentExtractor.isHistoryUrl(intent)) {
                sectionId = MediaGroup.TYPE_HISTORY;
            } else if (IntentExtractor.isRecommendedUrl(intent)) {
                sectionId = MediaGroup.TYPE_HOME;
            } else if (IntentExtractor.isMyVideosUrl(intent)) {
                sectionId = MediaGroup.TYPE_MY_VIDEOS;
            }

            if (sectionId != -1) {
                getViewManager().startDefaultView(); // Nvidia Shield fix
                BrowsePresenter.instance(getContext()).selectSection(sectionId);

                return true;
            }

            return false;
        });

        // Should come last
        mIntentChain.add(intent -> {
            ViewManager viewManager = getViewManager();
            viewManager.startDefaultView();

            // For debug purpose when using ATV bridge.
            if (IntentExtractor.hasData(intent) && !IntentExtractor.isATVChannelUrl(intent) && !IntentExtractor.isRootUrl(intent)) {
                MessageHelpers.showLongMessage(getContext(), String.format("Can't process intent: %s", Helpers.toString(intent)));
            }

            return true;
        });
    }

    public void applyNewIntent(Intent intent) {
        if (intent != null) {
            String oldBridgeName = mBridgePackageName;
            mBridgePackageName = intent.getStringExtra("bridge_package_name");
            if (!Helpers.equals(oldBridgeName, mBridgePackageName)) {
                updateBadgeIcon();
            }
        }

        mIsLaunchIntent = !sIsIntentApplied;
        sIsIntentApplied = true;

        for (IntentProcessor processor : mIntentChain) {
            if (processor.process(intent)) {
                break;
            }
        }

        mIsLaunchIntent = false;
    }

    private void checkMasterPassword(Runnable onSuccess) {
        String password = GeneralData.instance(getContext()).getMasterPassword();

        if (!isMasterPasswordAsked()) {
            onSuccess.run();
            finishView();
        } else {
            PasswordDialog.showCheck(
                    getContext(),
                    getContext().getString(R.string.enter_master_password),
                    password,
                    newValue -> {
                        // Asked for twice (an intent came meanwhile) and entered already: the view is finished, or waits for the account
                        if (getView() == null || mIsPerViewTasksPending) {
                            return true;
                        }

                        if (Utils.passwordMatch(password, newValue)) {
                            if (selectAccountOf(getView().getNewIntent())) {
                                mIsMasterPasswordEntered = true;
                            } else {
                                onSuccess.run();
                            }

                            return true;
                        }

                        return false;
                    },
                    () -> {
                        if (!mIsPerViewTasksPending) { // the intent still opens from it once its account is selected
                            finishView();
                        }
                    }
            );
        }
    }

    /**
     * Critical part, fix black screen on app exit
     */
    private void finishView() {
        SplashView view = getView();

        if (view != null) {
            view.finishView();
        }
    }

    /**
     * Not without one, nor once the app already started
     */
    private boolean isMasterPasswordAsked() {
        return GeneralData.instance(getContext()).getMasterPassword() != null && getViewManager().getTopView() == null
                && !mIsMasterPasswordEntered;
    }

    /**
     * Appends the video to the playback queue. Title and author are fetched in the background so the queue dialog can show them.
     */
    private void addToPlaybackQueue(String videoId, long timeMs) {
        Video video = Video.from(videoId);
        video.fromQueue = true;
        video.isQueued = true;
        video.pendingPosMs = timeMs;
        Playlist.instance().add(video);

        Context context = getContext();
        String added = context.getString(R.string.added_to_playback_queue);

        RxHelper.execute(
                YouTubeServiceManager.instance().getMediaItemService().getMetadataObserve(videoId),
                metadata -> {
                    video.title = metadata.getTitle();
                    video.author = metadata.getAuthor();
                    MessageHelpers.showMessage(context, String.format("%s: %s", video.getTitle(), added));
                },
                error -> MessageHelpers.showMessage(context, added)
        );
    }

    private void enablePlayerOnlyModeIfNeeded(Intent intent) {
        ViewManager viewManager = getViewManager();

        boolean isATVIntent = IntentExtractor.isATVIntent(intent);
        // An intent that waited for the player's window: as it came (see releasePlayerDisplayMode)
        boolean isTopViewVisible = mWasTopViewVisible != null ? mWasTopViewVisible : viewManager.isTopViewVisible();
        boolean isExternalIntent = !isATVIntent && !isTopViewVisible;

        viewManager.enablePlayerOnlyMode((isATVIntent && GeneralData.instance(getContext()).isReturnToLauncherEnabled()) || isExternalIntent);
    }

    private void updateBadgeIcon() {
        BrowseView browseView = BrowsePresenter.instance(getContext()).getView();

        if (browseView != null) {
            browseView.updateBadge();
        }
    }
}
