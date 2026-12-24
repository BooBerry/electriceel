package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.VisibleForTesting;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.AppDialogView;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AppDialogPresenter extends BasePresenter<AppDialogView> implements SettingsRows {
    @SuppressLint("StaticFieldLeak")
    private static AppDialogPresenter sInstance;
    private final Handler mHandler;
    private final Runnable mCloseDialog = this::closeDialog;
    private final Set<Runnable> mOnStart = new HashSet<>();
    private final Set<Runnable> mOnFinish = new HashSet<>();
    private CharSequence mTitle;
    private long mTimeoutMs;
    private boolean mIsTransparent;
    private boolean mIsOverlay;
    private List<OptionCategory> mCategories;
    private boolean mIsExpandable = true;
    private int mId;
    private CharSequence mTitlePrefix;
    private CharSequence mTitlePath;
    private boolean mIsNestedTitlesEnabled;
    private OptionItem mFocusedItem;
    private boolean mIsReplace;
    private boolean mIsPage;
    private ItemMatcher mFocusedItemMatcher;

    /**
     * A row of a dialog built by someone else, e.g. a setting the settings search opens
     */
    public interface ItemMatcher {
        boolean matches(OptionCategory category, OptionItem item);
    }

    private CharSequence mBackupTitle;
    private List<OptionCategory> mBackupCategories;
    private int mBackupId;
    private boolean mBackupIsTransparent;
    private boolean mBackupIsOverlay;
    private boolean mBackupIsExpandable;
    private CharSequence mBackupTitlePrefix;
    private CharSequence mBackupTitlePath;
    private boolean mBackupIsNestedTitlesEnabled;
    private OptionItem mBackupFocusedItem;
    private boolean mBackupIsReplace;
    private boolean mBackupIsPage;
    /**
     * Builds the next dialog again (see setRebuild), and the shown one's
     */
    private Runnable mRebuild;
    private Runnable mBackupRebuild;
    /**
     * While a rebuild runs unseen: the dialog it builds is kept here instead of shown (see onSettingsSynced)
     */
    private boolean mIsCapturing;
    private List<OptionCategory> mCaptured;

    public AppDialogPresenter(Context context) {
        super(context);
        mCategories = new ArrayList<>();
        mHandler = new Handler(Looper.getMainLooper());
    }

    public static AppDialogPresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new AppDialogPresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    /**
     * Called when user pressed back button.
     */
    @Override
    public void onFinish() {
        super.onFinish();
        Utils.runMyCallbacks(mOnFinish);
        clear();
    }

    private void clear() {
        mTimeoutMs = 0;
        mHandler.removeCallbacks(mCloseDialog);
        resetData();
        mBackupCategories = null; // Mem leak fix (UiOption callback holds PlaybackActivity)
        mBackupFocusedItem = null; // Same
        mBackupRebuild = null; // Same
        mOnStart.clear();
        mOnFinish.clear();
        mFocusedItemMatcher = null;
    }

    /**
     * Doubled items fix / Empty dialog fix (multiple overlapped dialogs)
     */
    private void backupData() {
        mBackupCategories = mCategories;
        mBackupTitle = mTitle;
        mBackupId = mId;
        mBackupIsExpandable = mIsExpandable;
        mBackupIsTransparent = mIsTransparent;
        mBackupIsOverlay = mIsOverlay;
        mBackupTitlePrefix = mTitlePrefix;
        mBackupTitlePath = mTitlePath;
        mBackupIsNestedTitlesEnabled = mIsNestedTitlesEnabled;
        mBackupFocusedItem = mFocusedItem;
        mBackupIsReplace = mIsReplace;
        mBackupIsPage = mIsPage;
        mBackupRebuild = mRebuild;
    }

    private void resetData() {
        mCategories = new ArrayList<>();
        mIsExpandable = true;
        mIsTransparent = false;
        mIsOverlay = false;
        mId = 0;
        mTitle = null;
        mFocusedItem = null;
        mIsReplace = false;
        mIsPage = false;
        mRebuild = null;
    }

    @Override
    public void onViewInitialized() {
        getView().show(mBackupCategories, mBackupTitle, mBackupIsExpandable, mBackupIsTransparent, mBackupIsOverlay, mBackupId);
        Utils.runMyCallbacks(mOnStart);
    }

    /**
     * Called after {@link #onFinish}
     */
    @Override
    public void onViewDestroyed() {
        super.onViewDestroyed();
        clear();
    }

    public void showDialog() {
        showDialog(null, null);
    }

    public void showDialog(CharSequence dialogTitle) {
        showDialog(dialogTitle, null);
    }

    public void showDialog(Runnable onFinish) {
        showDialog(null, onFinish);
    }

    /**
     * The rows of the panel, then the panel shown (see SettingsPanel)
     */
    public void showPanel(CharSequence dialogTitle, SettingsPanel panel, Runnable onFinish) {
        panel.appendRows(this);
        showDialog(dialogTitle, onFinish);
    }

    public void showDialog(CharSequence dialogTitle, Runnable onFinish) {
        if (mIsCapturing) {
            // Built again unseen: its rows only (see onSettingsSynced). Neither shown nor its onFinish kept.
            mCaptured = mCategories;
            resetData();
            return;
        }

        // Shown: the row the matcher was set for (after the capture above, which leaves it to the dialog it was set for)
        if (mFocusedItem == null && mFocusedItemMatcher != null) {
            mFocusedItem = findItem(mCategories, mFocusedItemMatcher);
        }

        // Of this dialog only
        mFocusedItemMatcher = null;

        mTitle = dialogTitle;
        mOnFinish.add(onFinish);
        
        backupData(); // overlapped dialog fix
        resetData(); // prepare to new call

        if (getView() != null) {
            onViewInitialized();
        }

        getViewManager().startView(AppDialogView.class, true);

        setupTimeout();
    }

    /**
     * The next dialog is titled "<prefix> - <title>", e.g. "Player - Video" for the Video card of the Player settings.
     * Null stops it.
     */
    public void setTitlePrefix(CharSequence prefix) {
        mTitlePrefix = prefix;
    }

    /**
     * Where the next dialog is opened from, e.g. "Settings - Player - General" for the Misc options card: a page shows it before
     * its own title (see ModernDialogPageView). Null for none.
     */
    public void setTitlePath(CharSequence path) {
        mTitlePath = path;
    }

    /**
     * The lists opened inside the next dialog are titled "<parent> - <title>", e.g. "General - Playback mode".
     * The rows that open them keep their own title.
     */
    public void enableNestedTitles(boolean enable) {
        mIsNestedTitlesEnabled = enable;
    }

    /**
     * The row of the next dialog that has the focus when it opens, instead of the first one: e.g. the one opened last,
     * when the dialog is opened again after it. Of the items appended to it.
     */
    @Override
    public void setFocusedItem(OptionItem item) {
        mFocusedItem = item;
    }

    /**
     * The row of the next dialog that has the focus when it opens: the first item it matches, of the ones appended to it.
     * For a dialog built by someone else (e.g. a setting the settings search opens), whose items are made when it's shown.
     */
    public void setFocusedItemMatcher(ItemMatcher matcher) {
        mFocusedItemMatcher = matcher;
    }

    /**
     * Forgets what was appended for a dialog that wasn't shown (e.g. a panel that failed while the settings search looked it
     * through): the next dialog starts empty
     */
    public void clearPending() {
        resetData();
        mFocusedItemMatcher = null;
    }

    /**
     * @return the first item it matches, null for none
     */
    public static OptionItem findItem(List<OptionCategory> categories, ItemMatcher matcher) {
        for (OptionCategory category : categories) {
            if (category.options == null) {
                continue;
            }

            for (OptionItem item : category.options) {
                if (matcher.matches(category, item)) {
                    return item;
                }
            }
        }

        return null;
    }

    /**
     * Of the dialog shown: null for the first row
     */
    public OptionItem getFocusedItem() {
        return mBackupFocusedItem;
    }

    /**
     * What builds the next dialog (a settings card's action that does nothing else, see SettingsItem.setRebuildable): while the
     * dialog is shown, settings changed under it are shown in it (see onSettingsSynced). Null for a dialog that can't be built
     * again unseen.
     */
    public void setRebuild(Runnable rebuild) {
        mRebuild = rebuild;
    }

    /**
     * The storage sync changed saved settings (see StorageSync.applyWrites). A dialog built from a settings card shows the states
     * they had when it opened: the card's dialog is built again, unseen, and the shown rows take the states of the new rows of the
     * same category and title, in place (the focus and the scroll don't move). Other dialogs are left as they are.
     */
    public static void onSettingsSynced() {
        if (sInstance != null) {
            sInstance.refreshFromSettings();
        }
    }

    private void refreshFromSettings() {
        Runnable rebuild = mBackupRebuild;

        if (rebuild == null || mBackupCategories == null || mIsCapturing || !isDialogShown()) {
            return;
        }

        List<OptionCategory> fresh = buildUnseen(rebuild);

        if (fresh != null && copyStates(fresh, mBackupCategories) && getView() != null) {
            getView().refreshStates();
        }
    }

    /**
     * The rows the rebuild makes, nothing shown: the dialog shown stays as it is, with its callbacks
     */
    @VisibleForTesting
    List<OptionCategory> buildUnseen(Runnable rebuild) {
        mIsCapturing = true;

        try {
            rebuild.run();
            return mCaptured;
        } finally {
            mIsCapturing = false;

            // It threw, or returned without a dialog: its rows aren't left for the next dialog
            if (mCaptured == null) {
                resetData();
            }

            mCaptured = null;
        }
    }

    /**
     * Of the dialog shown (see setRebuild): what opens it again, null when it can't be
     */
    public Runnable getRebuild() {
        return mBackupRebuild;
    }

    /**
     * Each shown item takes the state of the new one in the same place: the same category title and item title (both lists are
     * built by the same code, so in the same order). Returns true when a state changed.
     */
    @VisibleForTesting
    static boolean copyStates(List<OptionCategory> from, List<OptionCategory> to) {
        boolean isChanged = false;

        for (int i = 0; i < to.size() && i < from.size(); i++) {
            OptionCategory shown = to.get(i);
            OptionCategory built = from.get(i);

            if (shown.options == null || built.options == null || shown.options.size() != built.options.size()
                    || !sameText(shown.title, built.title)) {
                continue;
            }

            for (int j = 0; j < shown.options.size(); j++) {
                OptionItem shownItem = shown.options.get(j);
                OptionItem builtItem = built.options.get(j);

                if (sameText(shownItem.getTitle(), builtItem.getTitle()) && shownItem.isSelected() != builtItem.isSelected()) {
                    shownItem.setSelected(builtItem.isSelected());
                    isChanged = true;
                }
            }
        }

        return isChanged;
    }

    private static boolean sameText(CharSequence a, CharSequence b) {
        return a == null ? b == null : b != null && a.toString().equals(b.toString());
    }

    /**
     * The next dialog takes the place of the lists shown, the ones Back goes to included, instead of opening over them:
     * e.g. a list built again after a change in it. Of a list (not of a single category opened right away).
     */
    public void enableReplace(boolean enable) {
        mIsReplace = enable;
    }

    /**
     * Of the dialog shown
     */
    public boolean isReplaceEnabled() {
        return mBackupIsReplace;
    }

    /**
     * The next dialog opens as a page in a skin that has them (see ModernDialogPageView), not as its side panel: e.g. a page
     * opened again as it was, after another screen was over it (a dialog doesn't stay under one, see
     * AppDialogActivity.onUserLeaveHint). The settings' own cards ask the page themselves (see ModernDialogActivity.requestPage).
     * Of a dialog that opens a screen: one shown in the dialog that's there is shown as that one is.
     */
    public void enablePage(boolean enable) {
        mIsPage = enable;
    }

    /**
     * Of the dialog shown, see {@link #enablePage}
     */
    public boolean isPageEnabled() {
        return mBackupIsPage;
    }

    /**
     * The dialog shown is a page (see ModernDialogPageView), not a side panel
     */
    public boolean isPage() {
        AppDialogView view = getView();

        return view != null && view.isPage();
    }

    /**
     * Of the dialog shown: its rows
     */
    @VisibleForTesting
    public List<OptionCategory> getCategories() {
        return mBackupCategories;
    }

    /**
     * Of the dialog shown
     */
    public CharSequence getTitlePrefix() {
        return mBackupTitlePrefix;
    }

    /**
     * Of the dialog shown, see {@link #setTitlePath}
     */
    public CharSequence getTitlePath() {
        return mBackupTitlePath;
    }

    /**
     * Of the dialog shown
     */
    public boolean isNestedTitlesEnabled() {
        return mBackupIsNestedTitlesEnabled;
    }

    public void closeDialog() {
        if (getView() != null) {
            getView().finish();
        }
    }

    public void goBack() {
        if (getView() != null) {
            getView().goBack();
        }
    }

    public void clearBackstack() {
        if (getView() != null) {
            getView().clearBackstack();
        }
    }

    public boolean isDialogShown() {
        // Also check that current dialog almost closed (new view start is pending from a menu item)
        // Hmm. Maybe current dialog is pending. Check that view is null.
        // Also check that we aren't started the same view (nested dialog).
        AppDialogView view = getView();

        return (view != null && isVisible(view) && !view.isPaused()) ||
                getViewManager().isViewPending(AppDialogView.class);
    }

    /**
     * A side panel is a fragment: ViewManager tells by its lifecycle. A page is a view, which ViewManager doesn't know (see
     * ModernDialogPageView): it says so itself. Not counted, a page was shown only while its screen was pending, and what
     * opens over it once it's loaded (e.g. the releases of Release notes) was dropped without a word.
     */
    private boolean isVisible(AppDialogView view) {
        return getViewManager().isVisible(view) || (view.isPage() && view.isShown());
    }

    /**
     * The list of the category is shown, on top (see AppDialogView#isListShown)
     */
    public boolean isListShown(OptionCategory category) {
        AppDialogView view = getView();

        return category != null && view != null && isDialogShown() && view.isListShown(category);
    }

    public boolean isCommentsDialogShown() {
        return isDialogShown() && isTypeComments();
    }

    @Override
    public void appendCategory(OptionCategory category) {
        mCategories.add(category);
    }

    public void showDialogMessage(String dialogTitle, Runnable onClose, int timeoutMs) {
        showDialog(dialogTitle, onClose);

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (getView() != null) {
                getView().finish();
            }
        }, timeoutMs);
    }

    public void setCloseTimeoutMs(long timeoutMs) {
        mTimeoutMs = timeoutMs;
    }

    public void setOnStart(Runnable onStart) {
        Utils.addMyCallback(mOnStart, onStart);
    }

    public void setOnFinish(Runnable onFinish) {
        Utils.addMyCallback(mOnFinish, onFinish);
    }

    public void enableTransparent(boolean enable) {
        mIsTransparent = enable;
    }

    /**
     * Close the dialog on movements keys
     */
    public void enableOverlay(boolean enable) {
        mIsOverlay = enable;
    }

    public boolean isTransparent() {
        return getView() != null && getView().isTransparent();
    }

    public boolean isOverlay() {
        return getView() != null && getView().isOverlay();
    }

    public boolean isComments() {
        if (mBackupCategories == null || mBackupCategories.isEmpty()) {
            return false;
        }

        OptionCategory optionCategory = mBackupCategories.get(0);

        return optionCategory.type == OptionCategory.TYPE_COMMENTS;
    }

    /**
     * Show a category contents instead of title if a single category has been added
     */
    public void enableExpandable(boolean enable) {
        mIsExpandable = enable;
    }

    public void setId(int id) {
        mId = id;
    }

    public int getId() {
        return getView() != null ? getView().getViewId() : mId;
    }

    public boolean isEmpty() {
        return mCategories == null || mCategories.isEmpty();
    }

    private void setupTimeout() {
        mHandler.removeCallbacks(mCloseDialog);

        if (mTimeoutMs > 0) {
            mHandler.postDelayed(mCloseDialog, mTimeoutMs);
        }
    }

    private boolean isTypeComments() {
        if (mBackupCategories == null) {
            return false;
        }

        boolean isComments = false;

        for (OptionCategory category : mBackupCategories) {
            if (category.type == OptionCategory.TYPE_COMMENTS) {
                isComments = true;
                break;
            }
        }

        return isComments;
    }
}
