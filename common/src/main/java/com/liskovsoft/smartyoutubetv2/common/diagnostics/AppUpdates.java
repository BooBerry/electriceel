package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Whether a video start is the first since the app was installed or updated (see VideoStart#afterUpdate): its code isn't compiled
 * yet then, and everything it runs is slow once. KWBGDHPX's first start after an update took 21.5 s (4.9 s parsing a 31 KB answer,
 * 5.4 s to hand the formats to the player), and only the build of the start before told it was that one. The system's time of the
 * install or update a start was last recorded with is kept: another one since is an install or an update since.
 * Used on the main thread.
 */
final class AppUpdates {
    static final String KIND_INSTALL = "install";
    static final String KIND_UPDATE = "update";
    private static final String PREFS = "app_updates";
    private static final String KEY_STARTED_UPDATE_TIME = "started_update_time";

    private AppUpdates() {
    }

    /**
     * For a start that's recorded: {"kind": "install" or "update", "agoMs": how long ago it was} when it's the first since, null
     * otherwise. The next ones aren't.
     */
    @Nullable
    static JSONObject takeFirstStart(Context context) {
        PackageInfo info;

        try {
            info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null; // recorded without it
        }

        return takeFirstStart(context, info.firstInstallTime, info.lastUpdateTime, System.currentTimeMillis());
    }

    /**
     * @param firstInstallTime when the app was first installed, as the system tells it (see PackageInfo#firstInstallTime)
     * @param lastUpdateTime when it was last installed or updated (see PackageInfo#lastUpdateTime)
     */
    @VisibleForTesting
    @Nullable
    static JSONObject takeFirstStart(Context context, long firstInstallTime, long lastUpdateTime, long nowMs) {
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);

        if (lastUpdateTime <= 0 || prefs.getLong(KEY_STARTED_UPDATE_TIME, -1) == lastUpdateTime) {
            return null;
        }

        prefs.edit().putLong(KEY_STARTED_UPDATE_TIME, lastUpdateTime).apply();
        JSONObject result = new JSONObject();

        try {
            result.put("kind", firstInstallTime == lastUpdateTime ? KIND_INSTALL : KIND_UPDATE);
            result.put("agoMs", Math.max(0, nowMs - lastUpdateTime));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }
}
