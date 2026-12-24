package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.annotation.SuppressLint;
import android.content.Context;

import com.liskovsoft.googleapi.oauth2.impl.GoogleSignInService;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import io.reactivex.disposables.Disposable;

/**
 * Signs the YouTube account in use in to Google Drive, a sign-in of its own (see GoogleSignInService#signInObserve(Account)): its
 * backups and screenshots go to its own Drive. Signed out (None) there's no Drive. On the sign-in screen, as the YouTube and VR sign-ins.
 */
public class GoogleSignInPresenter extends SignInPresenter {
    private static final String TAG = GoogleSignInPresenter.class.getSimpleName();
    @SuppressLint("StaticFieldLeak")
    private static GoogleSignInPresenter sInstance;
    private final GoogleSignInService mSignInService;
    private Disposable mSignInAction;
    private Account mAccount;
    private Runnable mCallback;

    private GoogleSignInPresenter(Context context) {
        super(context);
        mSignInService = GoogleSignInService.instance();
    }

    public static GoogleSignInPresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new GoogleSignInPresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    public void unhold() {
        RxHelper.disposeActions(mSignInAction);
        sInstance = null;
    }

    @Override
    public void onViewDestroyed() {
        super.onViewDestroyed();
        unhold();
    }

    @Override
    public void onViewInitialized() {
        super.onViewInitialized();
        RxHelper.disposeActions(mSignInAction);
        updateUserCode();
    }

    @Override
    public void onActionClicked() {
        if (getView() != null) {
            getView().close();
        }
    }

    private void updateUserCode() {
        mSignInAction = mSignInService.signInObserve(mAccount)
                .subscribe(
                        code -> {
                            if (getView() != null) {
                                getView().showCode(code.getSignInCode(), code.getSignInUrl());
                            }
                        },
                        error -> {
                            Log.e(TAG, "Sign in error: %s", error.getMessage());
                            if (getView() != null) {
                                // E.g. "Google Drive was signed in to b@gmail.com, not a@gmail.com", or "HTTP 429 (oauth2.googleapis.com)"
                                getView().showCode(ErrorMessages.describe(error), "");
                            }
                        },
                        () -> {
                            // Success
                            if (getView() != null) {
                                getView().close();
                            }

                            if (mCallback != null) {
                                mCallback.run();
                            }
                        }
                 );
    }

    /**
     * A sign-in on its own: the success callback of an earlier start (e.g. a backup left unfinished) doesn't run after it
     */
    @Override
    public void start() {
        start(null);
    }

    /**
     * The YouTube account in use is signed in, the one selected now: switching accounts meanwhile doesn't give its Drive to another.
     * Signed out (None) there's none to sign in: said instead of the sign-in screen.<br/>
     * The request isn't disposed here: onViewInitialized replaces it. A start while the screen is on top doesn't show it
     * again, and disposing would leave that screen without a code or with one that never signs in.
     * @param onSuccess after it's signed in, on the main thread. Null for none.
     */
    public void start(Runnable onSuccess) {
        Account account = MediaServiceManager.instance().getSelectedAccount();

        if (account == null) {
            MessageHelpers.showLongMessage(getContext(), R.string.drive_needs_account);
            return;
        }

        mAccount = account;
        mCallback = onSuccess;
        super.start();
    }
}
