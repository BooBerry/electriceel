package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import java.util.Map;

import io.reactivex.Observable;

/**
 * For the tests of other packages: the subscribed channels known, as if read (see SubscriptionsManager)
 */
public final class SubscriptionsManagerTesting {
    private static final String ACCOUNT = "one@example.com";

    private SubscriptionsManagerTesting() {
    }

    /**
     * @param channels the name of each subscribed channel by its id
     */
    public static void setChannels(Context context, Map<String, String> channels) {
        SubscriptionsManager manager = SubscriptionsManager.instance(context);
        manager.resetForTesting(() -> Observable.just(channels), () -> ACCOUNT);
        manager.resolve().subscribe();
    }

    /**
     * Nothing is known, and nothing can be read
     */
    public static void reset(Context context) {
        SubscriptionsManager.instance(context).resetForTesting(() -> Observable.error(new IllegalStateException("No network")), () -> ACCOUNT);
    }
}
