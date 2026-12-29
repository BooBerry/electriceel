package com.liskovsoft.leanbackassistant.channels;

import android.app.Activity;
import android.app.Application;
import android.app.Application.ActivityLifecycleCallbacks;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.rx.RxHelper;

/**
 * Updates the home screen channels as the launcher is about to be seen (electriceel #271): the app is left, or the TV is turned on. They
 * waited for the next of the periodic updates before, up to 15 minutes later: a video added to Watch later, in the app too, wasn't there.
 */
public final class UpdateChannelsTrigger {
    /**
     * The app may be opened again at once: the update isn't made then (see UpdateChannelsWorker)
     */
    static final long LEFT_DELAY_MS = 3_000;
    /**
     * A TV just turned on mostly has its network back by then
     */
    static final long SCREEN_ON_DELAY_MS = 20_000;
    /**
     * Started, not stopped yet: on the screen, also behind a dialog or in picture-in-picture. Written on the main thread only.
     */
    private static volatile int sShownActivities;

    private UpdateChannelsTrigger() {
    }

    /**
     * When the process starts, before any activity: they are counted
     */
    public static void install(Application app) {
        app.registerActivityLifecycleCallbacks(new ShownActivities(app));

        // Not in the manifest: Android doesn't send it there. From Android 14 on a process in the background gets it late, as its next
        // update begins: that one goes on.
        app.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                update(app, SCREEN_ON_DELAY_MS, false);
            }
        }, new IntentFilter(Intent.ACTION_SCREEN_ON));
    }

    /**
     * An activity of the app is on the screen. Not told by the process's importance (see Helpers#isAppInForeground): the launcher raises it
     * while it reads the cards' pictures (see CardPictureProvider).
     */
    static boolean isAppShown() {
        return sShownActivities > 0;
    }

    /**
     * Not on the main thread: WorkManager's database is opened by its first use
     */
    private static void update(Context context, long delayMs, boolean isAsked) {
        RxHelper.runAsync(() -> UpdateChannelsWorker.scheduleSoon(context, delayMs, isAsked));
    }

    private static final class ShownActivities implements ActivityLifecycleCallbacks {
        private final Context mContext;

        ShownActivities(Context context) {
            mContext = context;
        }

        @Override
        public void onActivityStarted(@NonNull Activity activity) {
            sShownActivities++;
        }

        @Override
        public void onActivityStopped(@NonNull Activity activity) {
            sShownActivities--;

            // Not one that's made again. The next activity of the app starts before the one it covers is stopped.
            if (!isAppShown() && !activity.isChangingConfigurations()) {
                update(mContext, LEFT_DELAY_MS, true);
            }
        }

        @Override
        public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
        }

        @Override
        public void onActivityResumed(@NonNull Activity activity) {
        }

        @Override
        public void onActivityPaused(@NonNull Activity activity) {
        }

        @Override
        public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
        }

        @Override
        public void onActivityDestroyed(@NonNull Activity activity) {
        }
    }
}
