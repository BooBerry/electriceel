package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.annotation.SuppressLint;
import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.hype.HypeOffer;
import com.liskovsoft.youtubeapi.hype.HypeService;
import com.liskovsoft.youtubeapi.hype.HypeUnknownException;
import com.liskovsoft.youtubeapi.websignin.WebSignInService;

import io.reactivex.disposables.Disposable;

/**
 * Hypes a video (see HypeService): asks YouTube whether it can be, then the user, who has a few a week and can't take one back
 */
public class HypePresenter extends BasePresenter<Void> {
    private static final String TAG = HypePresenter.class.getSimpleName();
    @SuppressLint("StaticFieldLeak")
    private static HypePresenter sInstance;
    private Disposable mOfferAction;
    private Disposable mSendAction;

    private HypePresenter(Context context) {
        super(context);
    }

    public static HypePresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new HypePresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    /**
     * From the player's button, which may be on without the web sign-in Hype needs (see PlayerTweaksData#PLAYER_BUTTON_HYPE). Whether
     * the video can be hyped only YouTube knows.
     */
    public void start(Video video) {
        if (video == null || !video.hasVideo()) {
            return;
        }

        Account account = getSignInService().getSelectedAccount();

        if (account == null) {
            MessageHelpers.showMessage(getContext(), R.string.msg_signed_users_only);
            return;
        }

        if (!WebSignInService.isSignedIn(account)) {
            MessageHelpers.showLongMessage(getContext(), R.string.hype_needs_sign_in);
            return;
        }

        MessageHelpers.showMessage(getContext(), R.string.wait_data_loading);

        // One at a time: the answer of the one being sent tells whether it counted
        if (RxHelper.isAnyActionRunning(mSendAction)) {
            return;
        }

        RxHelper.disposeActions(mOfferAction);

        mOfferAction = RxHelper.execute(HypeService.getOfferObserve(account, video.videoId),
                offer -> confirm(video, offer),
                error -> {
                    Log.e(TAG, "Hype offer error: %s", error.getMessage());
                    MessageHelpers.showLongMessage(getContext(), ErrorMessages.describe(error));
                });
    }

    /**
     * Names the video: another one may be on the screen once YouTube has answered. Not once the user left the app: a dialog would bring it
     * back to the front. A player in PIP counts as the app in the foreground, over another app too.
     */
    private void confirm(Video video, HypeOffer offer) {
        if (!Utils.isAppInForegroundFixed() || PlaybackPresenter.instance(getContext()).isInPipMode()) {
            return;
        }

        String title = video.getTitle() != null ? video.getTitle() : video.videoId;

        AppDialogUtil.showConfirmationDialog(getContext(), getContext().getString(R.string.hype_confirm, title), () -> send(offer));
    }

    /**
     * Never disposed: it would be cancelled on its way, with no way to tell whether it counted
     */
    private void send(HypeOffer offer) {
        mSendAction = RxHelper.execute(HypeService.sendObserve(offer),
                answer -> MessageHelpers.showLongMessage(getContext(), getContext().getString(R.string.hype_sent, answer)),
                error -> {
                    Log.e(TAG, "Hype error: %s", error.getMessage());
                    String reason = ErrorMessages.describe(error);
                    MessageHelpers.showLongMessage(getContext(),
                            error instanceof HypeUnknownException ? getContext().getString(R.string.hype_unknown, reason) : reason);
                });
    }
}
