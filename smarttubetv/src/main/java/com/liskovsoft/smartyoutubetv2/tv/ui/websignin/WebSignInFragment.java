package com.liskovsoft.smartyoutubetv2.tv.ui.websignin;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.fragment.app.Fragment;

import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.WebSignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.WebSignInView;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.websignin.WebSignIn;
import com.liskovsoft.youtubeapi.websignin.WebSignInPage;

import java.util.HashSet;
import java.util.Set;

/**
 * Google's own sign-in page (see WebSignInPage). The remote moves between its fields and buttons. Once it ends on YouTube, signed in, its
 * cookies are taken and the browser is emptied: the app's other WebViews have the same one, and stay a guest's.
 */
public class WebSignInFragment extends Fragment implements WebSignInView {
    private WebSignInPresenter mPresenter;
    private WebView mWebView;
    /**
     * The sign-in was taken off the page
     */
    private boolean mIsRead;
    /**
     * Closed while the screen was in the background: it closes when it's back
     */
    private boolean mIsClosePending;
    /**
     * Told once each: a page asks the same server many times
     */
    private final Set<String> mToldErrors = new HashSet<>();

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mPresenter = WebSignInPresenter.instance(getContext());
        mPresenter.setView(this);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.web_sign_in, container, false);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        mWebView = view.findViewById(R.id.web_sign_in_webview);

        // The WebView's own user agent: the page is told what it runs in
        WebSettings webSettings = mWebView.getSettings();
        webSettings.setJavaScriptEnabled(true);
        webSettings.setDomStorageEnabled(true);
        webSettings.setAllowFileAccess(false);
        webSettings.setAllowContentAccess(false);

        mWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !WebSignInPage.isAllowed(request.getUrl().toString());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                readSignIn(view, url);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame() && !mIsRead) {
                    CharSequence description = error.getDescription();
                    mPresenter.onLoadError(WebSignInPage.describeError(description != null ? description.toString() : null,
                            request.getUrl().toString()));
                }
            }

            /**
             * Google's answer with its own page, which stays
             */
            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {
                if (request.isForMainFrame()) {
                    tellError(ErrorMessages.describe(null, request.getUrl().toString(), errorResponse.getStatusCode()));
                }
            }

            /**
             * Never gone on with: something else answers for the server
             */
            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
                tellError(RetrofitHelper.withHost(ConnectionErrors.TLS_FAILED, ErrorMessages.hostOf(error.getUrl())));
            }

            /**
             * E.g. out of memory on a TV: the screen closes, not the app
             */
            @RequiresApi(api = Build.VERSION_CODES.O)
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                onWebViewGone(view);
                return true;
            }
        });
    }

    @Override
    public void onActivityCreated(@Nullable Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);

        mPresenter.onViewInitialized();
    }

    @Override
    public void onResume() {
        super.onResume();

        if (mIsClosePending) {
            mIsClosePending = false;
            close();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();

        if (mWebView != null) {
            clearBrowser(null);
            mWebView.destroy();
            mWebView = null;
        }
    }

    public void onFinish() {
        mPresenter.onFinish();
    }

    /**
     * @return the page before is shown
     */
    public boolean goBack() {
        if (mIsRead || mWebView == null || !mWebView.canGoBack()) {
            return false;
        }

        mWebView.goBack();

        return true;
    }

    /**
     * With an empty browser: else the page could be signed in already, to another account
     */
    @Override
    public void load(String url) {
        if (mWebView == null) {
            return;
        }

        mIsRead = false;
        mIsClosePending = false;
        mToldErrors.clear();
        clearBrowser(() -> {
            if (mWebView != null) {
                mWebView.loadUrl(url);
                mWebView.requestFocus();
            }
        });
    }

    /**
     * In the background only once it's back: closing starts the screen under it, which would bring the app to the front
     */
    @Override
    public void close() {
        if (!isResumed()) {
            mIsClosePending = true;
            return;
        }

        Activity activity = getActivity();

        // Once: each finish goes back a screen
        if (!Utils.checkActivity(activity)) {
            return;
        }

        if (mWebView == null && !mIsRead) {
            MessageHelpers.showLongMessage(activity, R.string.web_sign_in_gone);
        }

        activity.finish();
    }

    private void readSignIn(WebView webView, String url) {
        if (mIsRead || !WebSignInPage.isSignedInPage(url)) {
            return;
        }

        webView.evaluateJavascript(WebSignInPage.SCRIPT, result -> {
            if (mIsRead || webView != mWebView) {
                return;
            }

            WebSignIn signIn = WebSignInPage.read(result, CookieManager.getInstance().getCookie(WebSignInPage.COOKIES_URL),
                    webView.getSettings().getUserAgentString());

            // A guest's page: the user goes on from it
            if (signIn == null) {
                return;
            }

            mIsRead = true;
            // At once: the page changes the cookies as it goes on, and the ones taken may end
            webView.loadUrl("about:blank");
            clearBrowser(null);
            mPresenter.onSignedIn(signIn);
        });
    }

    private void clearBrowser(@Nullable Runnable onCleared) {
        mWebView.clearCache(true);
        mWebView.clearFormData();
        mWebView.clearHistory();
        clearCookies(onCleared);
    }

    /**
     * Without the WebView, which can't be used once its renderer is gone
     */
    private static void clearCookies(@Nullable Runnable onCleared) {
        WebStorage.getInstance().deleteAllData();

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.removeAllCookies(isRemoved -> {
            cookieManager.flush();

            if (onCleared != null) {
                onCleared.run();
            }
        });
    }

    private void tellError(String error) {
        if (!mIsRead && mToldErrors.add(error)) {
            MessageHelpers.showLongMessage(getActivity(), error);
        }
    }

    private void onWebViewGone(WebView webView) {
        if (webView.getParent() instanceof ViewGroup) {
            ((ViewGroup) webView.getParent()).removeView(webView);
        }

        if (webView == mWebView) {
            clearCookies(null);
            mWebView = null;
        }

        webView.destroy();

        // The sign-in goes on without the page, once it's taken
        if (!mIsRead) {
            close();
        }
    }
}
