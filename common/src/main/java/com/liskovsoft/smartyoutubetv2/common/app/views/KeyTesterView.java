package com.liskovsoft.smartyoutubetv2.common.app.views;

import com.liskovsoft.smartyoutubetv2.common.app.presenters.KeyTesterPresenter;

import java.util.List;

/**
 * The key tester (see KeyTesterPresenter): the last keys pressed, the newest first
 */
public interface KeyTesterView {
    void update(List<KeyTesterPresenter.Row> rows);
}
