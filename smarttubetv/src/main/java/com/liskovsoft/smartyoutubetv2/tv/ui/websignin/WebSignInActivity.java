package com.liskovsoft.smartyoutubetv2.tv.ui.websignin;

import android.os.Bundle;
import android.view.KeyEvent;

import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.common.LeanbackActivity;

public class WebSignInActivity extends LeanbackActivity {
    private WebSignInFragment mFragment;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // The fragment can't be made without a WebView (see WebBrowserActivity)
        try {
            setContentView(R.layout.fragment_web_sign_in);
        } catch (Exception e) {
            e.printStackTrace();
            MessageHelpers.showMessage(this, e.getMessage());
            finish();
            return;
        }

        mFragment = (WebSignInFragment) getSupportFragmentManager().findFragmentById(R.id.web_sign_in_fragment);
    }

    /**
     * What's typed on a keyboard goes to the page only: it may be the password, and the app writes the keys to its log and shows them
     * (see KeyTrace). Nor is it a shortcut here.
     */
    @SuppressWarnings("deprecation")
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getUnicodeChar() != 0 || event.getAction() == KeyEvent.ACTION_MULTIPLE) {
            getScreensaverManager().enable();
            return getWindow().superDispatchKeyEvent(event);
        }

        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        // The page before first, e.g. from the password to the email
        if (mFragment != null && mFragment.goBack()) {
            return;
        }

        super.onBackPressed();
    }

    @Override
    public void finishReally() {
        super.finishReally();

        if (mFragment != null) {
            mFragment.onFinish();
        }
    }
}
