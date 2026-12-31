package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.source.sabr.ValidatedNetwork;

/**
 * Tells the player's requests whether the device has a network that reaches the internet (see ValidatedNetwork): the active one,
 * validated by Android's check. Asked when a request fails, so no callback is kept.
 */
public final class ValidatedNetworkState {
    private ValidatedNetworkState() {
    }

    static void install(Context context) {
        ConnectivityManager manager = getManager(context);

        if (manager != null) {
            ValidatedNetwork.setSupplier(() -> isValidated(manager));
        }
    }

    /**
     * Whether the device has one now, for what isn't the player's (e.g. a page that says why it can't load). True when it isn't known.
     */
    public static boolean isValidated(@Nullable Context context) {
        ConnectivityManager manager = context != null ? getManager(context) : null;

        return manager == null || isValidated(manager);
    }

    @Nullable
    private static ConnectivityManager getManager(Context context) {
        return (ConnectivityManager) context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    private static boolean isValidated(ConnectivityManager manager) {
        try {
            Network network = manager.getActiveNetwork();
            NetworkCapabilities capabilities = network != null ? manager.getNetworkCapabilities(network) : null;

            return capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (RuntimeException e) { // e.g. a SecurityException of a vendor's build: unknown, as before
            return true;
        }
    }
}
