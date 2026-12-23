package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.ConnectivityManager.NetworkCallback;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Tells its listeners, on the main thread, that the network came back: the device has a default network again after it had none
 * (or another one), or the one it has passed Android's check that it reaches the internet. For the images that failed without one,
 * e.g. on a TV just woken up, before its Wi-Fi is up: they're loaded again then.<br/>
 * The network of the moment the first listener is added is no return: a load that failed with it waits for the next one, so a
 * load that fails for another reason isn't tried again and again.<br/>
 * Nor is a network the app is blocked from one (the device in standby, its network kept for others): Android has no active network for
 * the app then, and reports the default one to a new callback all the same. TMGWMHG0 #1-#46: taken for a return, it ran each 30 s
 * wait's reload at once, 40-53 times a second, 588,473 failures in 3h41m. It's back once the app isn't blocked any more.<br/>
 * Registered with the system while it has listeners only. Used on the main thread only.
 */
public final class NetworkReturn {
    private static final Handler sHandler = new Handler(Looper.getMainLooper());
    private static final List<Listener> sListeners = new ArrayList<>();
    private static ConnectivityManager sManager;
    private static Callback sCallback;
    // The default network as last known (null: none), and whether it reaches the internet
    private static Network sNetwork;
    private static boolean sIsValidated;
    // The app can't use the default network, or Android hasn't told yet whether it can (see Callback#onBlockedStatusChanged)
    private static boolean sIsBlocked;

    public interface Listener {
        void onNetworkReturned();
    }

    private NetworkReturn() {
    }

    /**
     * Told on every return till removed
     */
    public static void addListener(Context context, Listener listener) {
        if (sListeners.contains(listener)) {
            return;
        }

        sListeners.add(listener);

        if (sCallback == null) {
            register(context);
        }
    }

    public static void removeListener(Listener listener) {
        sListeners.remove(listener);

        if (sListeners.isEmpty()) {
            unregister();
        }
    }

    private static void register(Context context) {
        ConnectivityManager manager = (ConnectivityManager) context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);

        if (manager == null) {
            return;
        }

        Callback callback = new Callback();

        try {
            // The network of now, which the callback reports first: no return
            Network network = manager.getActiveNetwork();
            NetworkCapabilities capabilities = network != null ? manager.getNetworkCapabilities(network) : null;
            sNetwork = capabilities != null ? network : null;
            sIsValidated = capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            sIsBlocked = false;
            manager.registerDefaultNetworkCallback(callback);
        } catch (RuntimeException e) { // e.g. a SecurityException of a vendor's build: no retries, as before
            e.printStackTrace();
            return;
        }

        sManager = manager;
        sCallback = callback;
    }

    private static void unregister() {
        if (sCallback == null) {
            return;
        }

        try {
            sManager.unregisterNetworkCallback(sCallback);
        } catch (RuntimeException e) { // e.g. not registered any more
            e.printStackTrace();
        }

        sManager = null;
        sCallback = null;
        sNetwork = null;
        sIsValidated = false;
        sIsBlocked = false;
    }

    private static void onAvailable(Callback callback, Network network) {
        if (callback != sCallback) { // posted before it was unregistered
            return;
        }

        if (!network.equals(sNetwork)) {
            sNetwork = network;
            sIsValidated = false;
            // From Android 10 on, whether the app is blocked from it always follows (see #onBlocked). Before, it has no active network
            // then, and isn't told when that ends: what waits for it is left to its own timer.
            sIsBlocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || !hasActiveNetwork();

            if (!sIsBlocked) {
                notifyListeners();
            }
        }
    }

    private static void onChanged(Callback callback, Network network, boolean isValidated) {
        if (callback != sCallback) {
            return;
        }

        boolean isReturn = !network.equals(sNetwork) || (isValidated && !sIsValidated);
        sNetwork = network;
        sIsValidated = isValidated;

        if (sIsBlocked && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // Not told when the app isn't blocked any more: looked at as the network changes
            sIsBlocked = !hasActiveNetwork();
            isReturn = !sIsBlocked;
        }

        if (isReturn && !sIsBlocked) {
            notifyListeners();
        }
    }

    /**
     * From Android 10 on: after each new default network, and as the app gets blocked from it or unblocked
     */
    private static void onBlocked(Callback callback, Network network, boolean isBlocked) {
        if (callback != sCallback || !network.equals(sNetwork)) {
            return;
        }

        boolean isReturn = sIsBlocked && !isBlocked;
        sIsBlocked = isBlocked;

        if (isReturn) {
            notifyListeners();
        }
    }

    private static void onLost(Callback callback, Network network) {
        if (callback != sCallback) {
            return;
        }

        if (network.equals(sNetwork)) {
            sNetwork = null;
            sIsValidated = false;
            sIsBlocked = false;
        }
    }

    /**
     * The app has a network it can use: none while it's blocked from the default one
     */
    private static boolean hasActiveNetwork() {
        try {
            return sManager == null || sManager.getActiveNetwork() != null;
        } catch (RuntimeException e) { // e.g. a SecurityException of a vendor's build: unknown, as before
            return true;
        }
    }

    private static void notifyListeners() {
        // A copy: a listener may remove itself
        for (Listener listener : new ArrayList<>(sListeners)) {
            listener.onNetworkReturned();
        }
    }

    /**
     * On the system's thread: the changes go to the main one, in their order
     */
    private static final class Callback extends NetworkCallback {
        /**
         * Before Android 8 not always followed by the capabilities
         */
        @Override
        public void onAvailable(@NonNull Network network) {
            sHandler.post(() -> NetworkReturn.onAvailable(this, network));
        }

        @Override
        public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities capabilities) {
            boolean isValidated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            sHandler.post(() -> onChanged(this, network, isValidated));
        }

        /**
         * Never called before Android 10
         */
        @Override
        public void onBlockedStatusChanged(@NonNull Network network, boolean blocked) {
            sHandler.post(() -> onBlocked(this, network, blocked));
        }

        @Override
        public void onLost(@NonNull Network network) {
            sHandler.post(() -> NetworkReturn.onLost(this, network));
        }
    }
}
