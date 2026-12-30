package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.annotation.SuppressLint;
import android.content.Context;

import androidx.webkit.WebViewCompat;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.WebSignInView;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.youtubeapi.websignin.WebSignIn;
import com.liskovsoft.youtubeapi.websignin.WebSignInPage;
import com.liskovsoft.youtubeapi.websignin.WebSignInService;

import io.reactivex.disposables.Disposable;

/**
 * Signs an account in on YouTube's website as well (see WebSignInService), for what its TV sign-in can't do: Hype. On Google's own page,
 * as in a browser: the website has no code to enter on a phone.
 */
public class WebSignInPresenter extends BasePresenter<WebSignInView> {
    private static final String TAG = WebSignInPresenter.class.getSimpleName();
    @SuppressLint("StaticFieldLeak")
    private static WebSignInPresenter sInstance;
    private Disposable mSignInAction;
    private Account mAccount;
    private Runnable mOnSuccess;

    private WebSignInPresenter(Context context) {
        super(context);
    }

    public static WebSignInPresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new WebSignInPresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    /**
     * @param account the one signed in on the web: it has to be the one the page is signed in to
     * @param onSuccess after it's signed in, on the main thread
     */
    public void start(Account account, Runnable onSuccess) {
        if (WebViewCompat.getCurrentWebViewPackage(getContext()) == null) {
            MessageHelpers.showLongMessage(getContext(), R.string.web_sign_in_no_webview);
            return;
        }

        mAccount = account;
        mOnSuccess = onSuccess;

        // Still open (e.g. the activity is reused)
        if (getView() != null) {
            load();
        }

        getViewManager().startView(WebSignInView.class);
    }

    @Override
    public void onViewInitialized() {
        super.onViewInitialized();
        load();
    }

    /**
     * The page is signed in: kept once YouTube says it's the account's own
     */
    public void onSignedIn(WebSignIn signIn) {
        if (mAccount == null) {
            return;
        }

        MessageHelpers.showMessage(getContext(), R.string.wait_data_loading);
        RxHelper.disposeActions(mSignInAction);

        Runnable onSuccess = mOnSuccess;

        mSignInAction = RxHelper.execute(WebSignInService.signInObserve(mAccount, signIn),
                error -> {
                    Log.e(TAG, "Web sign in error: %s", error.getMessage());
                    close();
                    // E.g. "The web was signed in to b@gmail.com, not a@gmail.com", or "timed out (www.youtube.com)"
                    MessageHelpers.showLongMessage(getContext(), ErrorMessages.describe(error));
                },
                () -> {
                    close();

                    if (onSuccess != null) {
                        onSuccess.run();
                    }
                });
    }

    /**
     * The page couldn't be loaded
     */
    public void onLoadError(String reason) {
        close();
        MessageHelpers.showLongMessage(getContext(), reason);
    }

    /**
     * Closed, done or not: one closed while YouTube is asked isn't signed in
     */
    @Override
    public void onFinish() {
        super.onFinish();
        RxHelper.disposeActions(mSignInAction);
        mAccount = null;
        mOnSuccess = null;
    }

    private void load() {
        if (getView() == null) {
            return;
        }

        // Opened again by Android after the app was stopped: whose sign-in it was isn't known
        if (mAccount == null) {
            getView().close();
            return;
        }

        RxHelper.disposeActions(mSignInAction);
        getView().load(WebSignInPage.getUrl(mAccount.getEmail()));
    }

    private void close() {
        if (getView() != null) {
            getView().close();
        }
    }
}
