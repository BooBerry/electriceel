package com.liskovsoft.smartyoutubetv2.common.app.presenters.service;

/**
 * For the tests of other packages that make the sidebar (e.g. by building the settings panels): drops it when they're done, so it
 * doesn't write its sidebar into the profiles of the tests run after them (see SidebarService.resetInstanceForTesting)
 */
public final class SidebarServiceTesting {
    private SidebarServiceTesting() {
    }

    public static void reset() {
        SidebarService.resetInstanceForTesting();
    }
}
