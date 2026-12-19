package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

/**
 * The presenter's package-private helpers, for the tests of other packages
 */
public final class ModernCardPresenterAccess {
    private ModernCardPresenterAccess() {
    }

    public static int[] bucketSize(int width, int height) {
        return ModernCardPresenter.bucketSize(width, height);
    }
}
