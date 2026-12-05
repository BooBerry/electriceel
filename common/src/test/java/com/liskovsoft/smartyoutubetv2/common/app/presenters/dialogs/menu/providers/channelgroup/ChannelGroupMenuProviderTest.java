package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.providers.channelgroup;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.misc.SubscriptionsManagerTesting;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * The name a channel is added to a group under: its own, not the "X and Y" of the collaboration it's added from
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ChannelGroupMenuProviderTest {
    private static final String COLLABORATION = "Forgotten Weapons and Jackson Crawford";
    private final Context mContext = RuntimeEnvironment.getApplication();
    private ChannelGroupMenuProvider mProvider;

    @Before
    public void setUp() {
        GlobalPreferences.instance(mContext);
        SubscriptionsManagerTesting.reset(mContext);
        mProvider = new ChannelGroupMenuProvider(mContext, 0);
    }

    @After
    public void tearDown() {
        SubscriptionsManagerTesting.reset(mContext);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void channelOfOneCardHasTheCardsName() {
        assertEquals("Forgotten Weapons", mProvider.getChannelName(createVideo("UCfw", "Forgotten Weapons")));
    }

    /**
     * The video's metadata tells the channels of a collaboration (see Video.sync)
     */
    @Test
    public void collaborationHasTheNameOfTheChannelOfTheId() {
        Video video = createVideo("UCjc", COLLABORATION);
        video.collaborators = Arrays.asList(createChannel("UCfw", "Forgotten Weapons"), createChannel("UCjc", "Jackson Crawford"));

        assertEquals("Jackson Crawford", mProvider.getChannelName(video));
    }

    /**
     * Or the subscribed channel of the id
     */
    @Test
    public void collaborationHasTheNameOfTheSubscribedChannel() {
        SubscriptionsManagerTesting.setChannels(mContext, Collections.singletonMap("UCfw", "Forgotten Weapons"));

        assertEquals("Forgotten Weapons", mProvider.getChannelName(createVideo("UCfw", COLLABORATION)));
    }

    /**
     * Unknown: the metadata is read first (see showGroupDialogAndFetchChannel)
     */
    @Test
    public void collaborationOfAnUnknownChannelHasNoNameYet() {
        assertNull(mProvider.getChannelName(createVideo("UCfw", COLLABORATION)));
    }

    private static Video createVideo(String channelId, String author) {
        Video video = new Video();
        video.itemType = MediaItem.TYPE_VIDEO;
        video.videoId = "video1";
        video.title = "Video";
        video.channelId = channelId;
        video.author = author;
        return video;
    }

    private static Video createChannel(String channelId, String name) {
        Video channel = new Video();
        channel.channelId = channelId;
        channel.title = name;
        channel.author = name;
        return channel;
    }
}
