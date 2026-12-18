package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.annotation.SuppressLint;
import android.content.Context;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import io.reactivex.disposables.Disposable;

/**
 * Signs an account in to the YouTube VR app as well (see SignInService#vrSignInObserve): the ANDROID_VR clients go with that sign-in,
 * as they refuse the TV one's. On the sign-in screen, as the YouTube and Google sign-ins.
 */
public class VRSignInPresenter extends SignInPresenter {
    private static final String TAG = VRSignInPresenter.class.getSimpleName();
    /**
     * Google's device page, the verification URL of the VR app's codes (2026-12-18)
     */
    public static final String SIGN_IN_URL = "https://www.google.com/device";
    @SuppressLint("StaticFieldLeak")
    private static VRSignInPresenter sInstance;
    private Disposable mSignInAction;
    private Account mAccount;
    private Runnable mCallback;

    private VRSignInPresenter(Context context) {
        super(context);
    }

    public static VRSignInPresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new VRSignInPresenter(context);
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
        mSignInAction = YouTubeServiceManager.instance().getSignInService().vrSignInObserve(mAccount)
                .subscribe(
                        userCode -> {
                            if (getView() != null) {
                                getView().showCode(userCode, SIGN_IN_URL);
                            }
                        },
                        error -> {
                            Log.e(TAG, "VR sign in error: %s", error.getMessage());
                            if (getView() != null) {
                                // E.g. "The VR app was signed in to b@gmail.com, not a@gmail.com", or "HTTP 429 (www.youtube.com)"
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
     * The request isn't disposed here: onViewInitialized replaces it (see GoogleSignInPresenter#start)
     *
     * @param account the one signed in to the VR app: its Google account has to be the one the code is entered for
     * @param onSuccess after it's signed in, on the main thread
     */
    public void start(Account account, Runnable onSuccess) {
        mAccount = account;
        mCallback = onSuccess;
        super.start();
    }
}
