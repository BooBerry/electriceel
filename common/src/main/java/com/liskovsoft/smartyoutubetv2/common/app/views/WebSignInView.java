package com.liskovsoft.smartyoutubetv2.common.app.views;

/**
 * Google's own sign-in page on the whole screen (see WebSignInPresenter)
 */
public interface WebSignInView {
    void load(String url);
    void close();
}
