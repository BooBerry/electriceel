package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.providers.channelgroup.ChannelGroupServiceWrapper;
import com.liskovsoft.smartyoutubetv2.common.prefs.ChannelGroupFilterData;

/**
 * Hides the videos of the channels in any subscription group from the areas picked (see ChannelGroupFilterData), and the videos of
 * every subscribed channel from the areas picked for them (see SubscriptionsManager).<br/>
 * A channel is known by its id, or by its name when the card has none (most TV cards): the name it had when it was added to the group,
 * or the one it has now among the subscriptions.
 * A collaboration ("X and Y") by the name of each of its channels too, unless it's known to be one channel (see CollaborationManager).
 */
public final class ChannelGroupFilter {
    private ChannelGroupFilter() {
    }

    private interface Channels {
        /**
         * By the id when there's one, otherwise by the name
         */
        boolean contains(String channelId, String name);
    }

    /**
     * A channel of a subscription group, in the areas picked for them
     *
     * @param area a section id or ChannelGroupFilterData.AREA_HOME_SUBSCRIPTIONS_ROW
     */
    public static boolean isHidden(Context context, int area, String channelId, String author) {
        if (!ChannelGroupFilterData.instance(context).isHidden(area)) {
            return false;
        }

        return isChannelOf(context, ChannelGroupServiceWrapper.instance(context)::containsChannel, channelId, author);
    }

    /**
     * A subscribed channel, in the areas picked for every subscribed channel
     *
     * @param area a section id (see ChannelGroupFilterData.isSupportedSubscribedArea)
     */
    public static boolean isSubscribedHidden(Context context, int area, String channelId, String author) {
        if (!ChannelGroupFilterData.instance(context).isSubscribedHidden(area)) {
            return false;
        }

        return isChannelOf(context, SubscriptionsManager.instance(context)::contains, channelId, author);
    }

    private static boolean isChannelOf(Context context, Channels channels, String channelId, String author) {
        if (channels.contains(channelId, author)) {
            return true;
        }

        if (!CollaborationManager.isCandidate(author) || Boolean.FALSE.equals(CollaborationManager.instance(context).getCachedResult(author))) {
            return false;
        }

        for (String name : CollaborationManager.getChannelNames(author)) {
            if (channels.contains(null, name)) {
                return true;
            }
        }

        return false;
    }
}
