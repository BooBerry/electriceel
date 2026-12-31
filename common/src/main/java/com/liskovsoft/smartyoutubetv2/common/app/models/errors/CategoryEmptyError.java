package com.liskovsoft.smartyoutubetv2.common.app.models.errors;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.YTSignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.GeneralSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.ValidatedNetworkState;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

public class CategoryEmptyError implements ErrorFragmentData {
    private final Context mContext;
    private final Throwable mError;
    /**
     * See #isDnsFailure. As the page was made: its text and its button go together, whatever the network does meanwhile.
     */
    private final boolean mIsDnsFailure;

    public CategoryEmptyError(Context context, @Nullable Throwable error) {
        mContext = context;
        mError = error;
        mIsDnsFailure = isDnsFailure(context, error);
    }

    /**
     * The DNS gave no address for the server while the network reaches the internet (Android's check of it passed): what to change is the
     * DNS, not the network, the account or the date. 2G9BKN2J #1: a box whose DNS had no address for www.youtube.com, and a page
     * that told the exception's stack trace, with nothing to do about it.
     */
    public static boolean isDnsFailure(@Nullable Context context, @Nullable Throwable error) {
        return context != null && ErrorMessages.isNoAddress(error) && ValidatedNetworkState.isValidated(context);
    }

    /**
     * What to check, in place of the tips of msg_cant_load_content, null for those
     */
    @Nullable
    public String getAdvice() {
        return mIsDnsFailure ? mContext.getString(R.string.msg_dns_no_address) : null;
    }

    @Nullable
    public Throwable getError() {
        return mError;
    }

    @Override
    public void onAction() {
        if (mIsDnsFailure) {
            // With the DNS chosen at once, not at the page's retry, up to 30 s on
            GeneralSettingsPresenter.instance(mContext).showDnsMenu(() -> BrowsePresenter.instance(mContext).refreshIfEmpty());
            return;
        }

        YTSignInPresenter.instance(mContext).start();
    }

    @Override
    public String getMessage() {
        String result = mContext.getString(R.string.msg_cant_load_content);

        // "Can't load content. name not resolved (www.youtube.com)", then what to do about it
        if (mIsDnsFailure) {
            return result.split("\n", 2)[0] + " " + ErrorMessages.describe(mError) + "\n" + getAdvice();
        }

        // Its request failed: why, and the server's host, e.g. "HTTP 429 (www.youtube.com)" (see ErrorMessages#describe), after the
        // first line ("Can't load content. refused (www.youtube.com)"). A line of its own cut the last of what to check (the classic
        // skin shows 7 lines under the image, see ErrorDialogFragment) and moved the centered image up.
        if (ErrorMessages.isNullResult(mError)) {
            if (ErrorMessages.isEmptyResult(mError)) {
                return result;
            }

            String reason = ErrorMessages.describe(mError);
            int firstLineEnd = result.indexOf('\n');

            return firstLineEnd >= 0 ? result.substring(0, firstLineEnd) + " " + reason + result.substring(firstLineEnd)
                    : result + " " + reason;
        }

        if (mError != null) {
            String className = mError.getClass().getSimpleName();
            // Why and from which host first: the stack trace named a host only when a message had its URL
            result = String.format("%s\n%s: %s", ErrorMessages.describe(mError), className, Utils.getStackTraceAsString(mError));
            //result = mError.getMessage();
        }
        return result;
    }

    @Override
    public String getActionText() {
        if (mIsDnsFailure) {
            return mContext.getString(R.string.settings_dns);
        }

        return mError != null && Helpers.startsWith(mError.getMessage(), "AuthError") ? mContext.getString(R.string.action_signin) : null;
    }
}
