package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.webkit.WebViewCompat;

import com.liskovsoft.appupdatechecker2.AppUpdateChecker;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.BusyState;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.QrCodePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.ReleaseNotesPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.AppUpdatePresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.GitHubReleases;
import com.liskovsoft.smartyoutubetv2.common.misc.GitHubReleases.Release;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import java.util.ArrayList;
import java.util.List;

import io.reactivex.disposables.Disposable;

/**
 * The Updates section of the settings (was in About)
 */
public class UpdatesSettingsPresenter extends BasePresenter<Void> {
    /**
     * Of every panel: a second press while the list loads is ignored
     */
    private static Disposable sReleasesAction;
    /**
     * The releases loading: the rows of Release notes show a spinner, as the rows of Check for updates do while it checks (see
     * AppUpdatePresenter#createCheckButton). Of every panel, as the action is: a row shown again while they load shows it too.
     */
    private static final BusyState sReleasesBusy = new BusyState();
    private final AppUpdateChecker mUpdateChecker;
    /**
     * Of the panel as the settings opened it, e.g. "Updates - Release notes": the same when it's opened again after the notes
     */
    private boolean mIsNestedTitles;
    /**
     * Where the panel is, for a page (e.g. "Settings - Updates", see AppDialogPresenter.setTitlePath): the same when it's opened
     * again after the notes
     */
    private CharSequence mTitlePath;

    private UpdatesSettingsPresenter(Context context) {
        super(context);

        mUpdateChecker = new AppUpdateChecker(getContext(), null);
    }

    public static UpdatesSettingsPresenter instance(Context context) {
        return new UpdatesSettingsPresenter(context);
    }

    public void show() {
        show(false);
    }

    /**
     * @param isReleaseNotesFocused its row has the focus, as when the list was opened from it (e.g. back from the notes)
     */
    private void show(boolean isReleaseNotesFocused) {
        AppDialogPresenter settingsPresenter = AppDialogPresenter.instance(getContext());

        settingsPresenter.showPanel(getContext().getString(R.string.settings_updates),
                rows -> appendRows(rows, isReleaseNotesFocused), UpdatesSettingsPresenter::cancelReleases);
        mIsNestedTitles = settingsPresenter.isNestedTitlesEnabled();
        mTitlePath = settingsPresenter.getTitlePath();
    }

    /**
     * The rows of the panel (see SettingsPanel)
     */
    public void appendRows(SettingsRows rows) {
        appendRows(rows, false);
    }

    private void appendRows(SettingsRows settingsPresenter, boolean isReleaseNotesFocused) {
        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.check_updates_auto),
                optionItem -> mUpdateChecker.setUpdateCheckEnabled(optionItem.isSelected()),
                mUpdateChecker.isUpdateCheckEnabled()));

        settingsPresenter.appendSingleButton(AppUpdatePresenter.createCheckButton(getContext()));

        appendUpdateSource(settingsPresenter);

        OptionItem releaseNotesItem = UiOptionItem.menu(UiOptionItem.from(getContext().getString(R.string.release_notes), option -> loadReleases()));
        // A spinner in its row while its releases load (see loadReleases)
        releaseNotesItem.setBusyState(sReleasesBusy);
        settingsPresenter.appendSingleButton(releaseNotesItem);

        if (isReleaseNotesFocused) {
            settingsPresenter.setFocusedItem(releaseNotesItem);
        }
    }

    /**
     * Which of the update sources (see update_urls) the check asks first: GitHub, or the proxy for a network that can't reach it. The
     * other is still tried after it (see AppVersionChecker). The proxy picked, the APK is downloaded through it first too: the manifest
     * it serves lists its own APK links after GitHub's, and the links of the source's host go first (see
     * AppUpdateChecker#processDownloadUrls). Not shown with one source (the beta flavor has none).<br/>
     * Nothing is saved till one is picked, as the settings search reads these rows too (see SettingsCatalog): till then the first, GitHub,
     * is the one checked, and the order is the array's.
     */
    private void appendUpdateSource(SettingsRows settingsPresenter) {
        String[] updateUrls = getContext().getResources().getStringArray(R.array.update_urls);

        if (updateUrls.length <= 1) {
            return;
        }

        List<String> hosts = new ArrayList<>();

        for (String url : updateUrls) {
            hosts.add(Helpers.getHost(url));
        }

        // One saved of a source that's no longer listed (e.g. an older build's) sorts nothing first: the first one is in effect
        String preferredHost = mUpdateChecker.getPreferredHost();
        String checkedHost = hosts.contains(preferredHost) ? preferredHost : hosts.get(0);
        // Shown by whose servers they are, e.g. GitHub, Cloudflare: its host for one without a name
        String[] names = getContext().getResources().getStringArray(R.array.update_url_names);
        List<OptionItem> options = new ArrayList<>();

        for (int i = 0; i < hosts.size(); i++) {
            String host = hosts.get(i);
            String name = i < names.length && !TextUtils.isEmpty(names[i]) ? names[i] : host;
            options.add(UiOptionItem.from(name, optionItem -> mUpdateChecker.setPreferredHost(host), Helpers.equals(host, checkedHost)));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.preferred_update_source), options);
    }

    private void loadReleases() {
        if (RxHelper.isAnyActionRunning(sReleasesAction)) {
            return;
        }

        sReleasesAction = RxHelper.execute(GitHubReleases.latestObserve(getContext()),
                releases -> {
                    sReleasesBusy.setBusy(false);
                    showReleases(releases, null);
                },
                error -> {
                    sReleasesBusy.setBusy(false);
                    Context context = getContext();

                    if (context != null) {
                        // Why, and the server's host, e.g. "timed out (api.github.com)" (see ErrorMessages#describe)
                        String reason = ErrorMessages.describe(error);
                        MessageHelpers.showLongMessage(context, context.getString(R.string.release_notes_failed, reason));
                    }
                });
        // The spinner of the button's row, until they're shown, the load failed or the panel closed (see cancelReleases). Once
        // the load is started: its answer comes later, on the main thread, never before this.
        sReleasesBusy.setBusy(true);
    }

    /**
     * The panel closed while the releases load (see loadReleases): they aren't asked for anymore, and the spinner of the button
     * isn't left on for the next panel. Loaded later, they opened over whatever dialog was shown by then, e.g. the page of another
     * card.
     */
    private static void cancelReleases() {
        RxHelper.disposeActions(sReleasesAction);
        sReleasesBusy.setBusy(false);
    }

    /**
     * Over the Updates panel: Back goes to it
     *
     * @param focused its row has the focus, e.g. the release whose notes were open: null for the first one
     */
    private void showReleases(List<Release> releases, @Nullable Release focused) {
        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());

        // Closed while loading
        if (!dialogPresenter.isDialogShown()) {
            return;
        }

        if (releases.isEmpty()) {
            MessageHelpers.showMessage(getContext(), R.string.release_notes_none);
            return;
        }

        for (Release release : releases) {
            OptionItem item = UiOptionItem.menu(UiOptionItem.from(release.version, option -> showNotes(release, releases)));
            dialogPresenter.appendSingleButton(item);

            if (release == focused) {
                dialogPresenter.setFocusedItem(item);
            }
        }

        dialogPresenter.showDialog(getContext().getString(R.string.release_notes));
    }

    private void showNotes(Release release, List<Release> releases) {
        // The notes are a web page: without a WebView, the release's page on a phone
        if (WebViewCompat.getCurrentWebViewPackage(getContext()) == null) {
            AppDialogPresenter.instance(getContext()).closeDialog();
            QrCodePresenter.instance(getContext()).show(release.pageUrl);
            return;
        }

        // The panel closes as the notes open (a dialog doesn't stay under another screen, see AppDialogActivity.onUserLeaveHint):
        // a page of the modern skins is opened again as one, not as their side panel
        boolean isPage = AppDialogPresenter.instance(getContext()).isPage();

        // Back to the list on this release, over the Updates panel
        ReleaseNotesPresenter.instance(getContext()).show(release, () -> showOverMenu(() -> showReleases(releases, release), isPage));
    }

    /**
     * @param isPage the panel was a page (see AppDialogPresenter.isPage): opened again as one, where it was
     */
    private void showOverMenu(Runnable showList, boolean isPage) {
        AppDialogPresenter presenter = AppDialogPresenter.instance(getContext());

        if (presenter.isDialogShown()) {
            showList.run();
            return;
        }

        // Before the menu is shown: a dialog that's still there shows it right away.
        // Posted: the menu is added to the stack first.
        presenter.setOnStart(() -> Utils.post(showList));
        presenter.enableNestedTitles(mIsNestedTitles);
        presenter.setTitlePath(mTitlePath);
        presenter.enablePage(isPage);
        try {
            show(true);
        } finally {
            // Only the panel opened right away
            presenter.enableNestedTitles(false);
            presenter.setTitlePath(null);
            presenter.enablePage(false);
        }
    }
}
