package com.liskovsoft.smartyoutubetv2.tv.ui.modern.dialogs;

import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;

import androidx.annotation.NonNull;


import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;
import com.liskovsoft.smartyoutubetv2.common.app.views.AppDialogView;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.dialogs.AppDialogActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernEdgeFade;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernStyle;

/**
 * Dialogs of the modern interface.<br/>
 * Opened from the settings page they are rendered as full pages, otherwise as the side panel
 * (same fragment and presenters, modern theme).
 */
public class ModernDialogActivity extends AppDialogActivity {
    private static final long PAGE_REQUEST_TTL_MS = 3_000;
    private static long sPageRequestedAt;
    private static CharSequence sRequestedPath;
    /**
     * A page made again in a skin or a color scheme picked on it (see onThemePickedHere): what it showed, for the new one
     */
    private static ModernDialogPageView.State sRecreatedState;
    private static final String KEY_PAGE = "modern_dialog_page";
    private static final String KEY_PAGE_PATH = "modern_dialog_page_path";
    private ModernDialogPageView mPage;
    /**
     * Made again as a page (see onSaveInstanceState), where it was opened from
     */
    private boolean mIsRecreatedPage;
    private CharSequence mRecreatedPath;

    /**
     * The next dialog (shown within a short time) is rendered as a page.
     */
    public static void requestPage() {
        requestPage(null);
    }

    /**
     * @param path where it's opened from, e.g. "Settings - Accounts": its title's start when the dialog is shown later than the
     *             opener's own title path is set (see AppDialogPresenter.setTitlePath), e.g. Accounts once the accounts are loaded
     */
    public static void requestPage(CharSequence path) {
        sPageRequestedAt = SystemClock.uptimeMillis();
        sRequestedPath = path;
    }

    /**
     * @return the page asked for, null for none
     */
    private static PageRequest consumePageRequest() {
        boolean requested = sPageRequestedAt != 0 && SystemClock.uptimeMillis() - sPageRequestedAt < PAGE_REQUEST_TTL_MS;
        PageRequest request = requested ? new PageRequest(sRequestedPath) : null;
        sPageRequestedAt = 0;
        sRequestedPath = null;
        return request;
    }

    /**
     * Of a dialog shown on the page that's there already (see ModernDialogPageView)
     *
     * @return where it was asked from, null for none
     */
    static CharSequence consumeRequestedPath() {
        PageRequest request = consumePageRequest();
        return request != null ? request.path : null;
    }

    private static final class PageRequest {
        final CharSequence path;

        PageRequest(CharSequence path) {
            this.path = path;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Before the dialog view is made (in super.onCreate)
        mIsRecreatedPage = savedInstanceState != null && savedInstanceState.getBoolean(KEY_PAGE);
        mRecreatedPath = savedInstanceState != null ? savedInstanceState.getCharSequence(KEY_PAGE_PATH) : null;
        super.onCreate(savedInstanceState);

        // Lists of the panels (added by fragments at any time) fade at the edges instead of cutting rows
        View decor = getWindow().getDecorView();
        int length = getResources().getDimensionPixelSize(R.dimen.modern_panel_fading_edge);
        decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> ModernEdgeFade.attachAll(decor, length));
    }

    @Override
    protected void initTheme() {
        setTheme(R.style.Theme_Modern_Preferences);
        ModernColorScheme.applyPreferences(this);

        // The hybrid skin: the checkboxes of the panels in the accent of the scheme (the pages draw their own rows)
        if (ModernStyle.isHybrid()) {
            getTheme().applyStyle(R.style.ThemeOverlay_Modern_HybridPanels, true);
        }
    }

    @Override
    protected AppDialogView onCreateDialogView() {
        PageRequest request = mIsRecreatedPage ? new PageRequest(mRecreatedPath) : consumePageRequest();
        AppDialogPresenter presenter = AppDialogPresenter.instance(this);

        // Asked by the dialog itself, where it is: a page opened again as it was, e.g. Updates, back from the notes of a release
        // (see AppDialogPresenter.enablePage)
        if (request == null && presenter.isPageEnabled()) {
            request = new PageRequest(presenter.getTitlePath());
        }

        if (request == null) {
            return super.onCreateDialogView();
        }

        overridePendingTransition(android.R.anim.fade_in, 0);
        mPage = new ModernDialogPageView(this, request.path);
        setContentView(mPage);

        presenter.setView(mPage);
        ModernDialogPageView.State state = mIsRecreatedPage ? sRecreatedState : null;
        sRecreatedState = null;

        if (state != null) {
            // Made again in a picked skin or color scheme: its pages as they were (the dialog was kept, see onDestroy)
            mPage.restoreState(state);
        } else {
            presenter.onViewInitialized();
        }

        return mPage;
    }

    /**
     * A skin or a color scheme picked on the page (e.g. Skins, Theme): it's made again in it at once, its pages
     * as they were, the list the pick was made in included. Not a panel's: its dialog's data goes with it (see
     * AppDialogActivity.isRecreatedOnThemeOrLocaleChange).
     */
    @Override
    protected void onThemePickedHere() {
        if (mPage == null) {
            return;
        }

        // After the pick's own callback, which runs on the page
        getWindow().getDecorView().post(() -> {
            if (isFinishing() || isDestroyed() || mPage == null) {
                return;
            }

            sRecreatedState = mPage.saveState();
            recreate();
        });
    }

    /**
     * A skin with other screens picked on the page (Classic, which has side panels): the page goes, and its dialog opens again in
     * that skin's panel over its screens, once they're back (when it can be built again, see AppDialogPresenter.getRebuild)
     */
    @Override
    protected void onOtherScreensSkinPicked() {
        if (mPage == null) {
            return;
        }

        Runnable reopen = AppDialogPresenter.instance(this).getRebuild();

        // After the pick's own callback, which runs on the page
        getWindow().getDecorView().post(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }

            if (reopen != null) {
                MotherActivity.runWhenScreenBack(reopen);
            }

            finish();
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);

        if (mPage != null) {
            outState.putBoolean(KEY_PAGE, true);
            outState.putCharSequence(KEY_PAGE_PATH, mPage.getRequestedPath());
        }
    }

    @Override
    protected boolean handleNavigation(KeyEvent event) {
        if (mPage == null) {
            return super.handleNavigation(event);
        }

        // Pages are navigated with all the keys, back first leaves the details
        if (event == null || event.getKeyCode() != KeyEvent.KEYCODE_BACK || !mPage.onBackKey(event)) {
            return false;
        }

        wakeOnKey(event);

        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mPage != null) {
            mPage.setPaused(false);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (mPage != null) {
            mPage.setPaused(true);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Made again (a picked theme, see onThemePickedHere): the dialog stays for the new one
        if (mPage != null && !isChangingConfigurations()) {
            AppDialogPresenter presenter = AppDialogPresenter.instance(this);
            if (presenter.getView() == mPage) {
                presenter.onViewDestroyed();
            }
        }
    }

    @Override
    public void finish() {
        super.finish();
        if (mPage != null) {
            overridePendingTransition(0, android.R.anim.fade_out);
        }
    }
}
