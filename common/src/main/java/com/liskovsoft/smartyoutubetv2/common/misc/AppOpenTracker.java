package com.liskovsoft.smartyoutubetv2.common.misc;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.smartyoutubetv2.common.app.views.AppDialogView;
import com.liskovsoft.smartyoutubetv2.common.app.views.SplashView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ViewManager;

/**
 * Whether the screen in front is the one the app was opened on (from the launcher or another app, or the TV woken up), or was gone to
 * from another screen of the app, e.g. Home after the player (see BrowsePresenter#refreshIfNeeded).<br/>
 * The app is opened by an activity started while none of its others is. Going from one screen to another, the next one starts before the
 * one left stops. The player in picture-in-picture is still started: Home shown beside it is gone to from it. On the main thread only.
 */
public final class AppOpenTracker {
    /**
     * The app's activities started, but the splash screen
     */
    private static int sStartedActivities;
    private static boolean sIsJustOpened;

    private AppOpenTracker() {
    }

    /**
     * When the process starts (see MainApplication): the activities are counted from then on
     */
    public static void init(Application app) {
        app.registerActivityLifecycleCallbacks(new ActivityCallbacks());
    }

    /**
     * The app was opened on the screen in front, and it hasn't been left since, not for a dialog either
     */
    public static boolean isJustOpened() {
        return sIsJustOpened;
    }

    @VisibleForTesting
    static void onStarted() {
        if (sStartedActivities == 0) {
            sIsJustOpened = true;
        }

        sStartedActivities++;
    }

    /**
     * @param isDialog the screen after a dialog the app was opened with (e.g. the master password's) is still the one it's opened on
     */
    @VisibleForTesting
    static void onPaused(boolean isDialog) {
        if (!isDialog) {
            sIsJustOpened = false;
        }
    }

    @VisibleForTesting
    static void onStopped() {
        sStartedActivities = Math.max(0, sStartedActivities - 1);
    }

    @VisibleForTesting
    static void resetForTesting() {
        sStartedActivities = 0;
        sIsJustOpened = false;
    }

    private static final class ActivityCallbacks implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
        }

        @Override
        public void onActivityStarted(@NonNull Activity activity) {
            if (!isSplash(activity)) {
                onStarted();
            }
        }

        @Override
        public void onActivityResumed(@NonNull Activity activity) {
        }

        @Override
        public void onActivityPaused(@NonNull Activity activity) {
            if (!isSplash(activity)) {
                onPaused(ViewManager.instance(activity).getView(activity.getClass()) == AppDialogView.class);
            }
        }

        @Override
        public void onActivityStopped(@NonNull Activity activity) {
            if (!isSplash(activity)) {
                onStopped();
            }
        }

        @Override
        public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
        }

        @Override
        public void onActivityDestroyed(@NonNull Activity activity) {
        }

        /**
         * The launcher's icon starts it, and it starts the screen shown: not one of the app's screens
         */
        private static boolean isSplash(Activity activity) {
            return activity instanceof SplashView;
        }
    }
}
