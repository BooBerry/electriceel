package com.liskovsoft.smartyoutubetv2.common.misc;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.misc.ChannelUploadsResolver.Result;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The channel of a card of the Channels section, told by the videos of its row of uploads (see ChannelUploadsResolver)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ChannelUploadsResolverTest {
    private static final String CHANNEL = "World of Drives";
    private static final String OTHER = "World of Drives Europe";
    private static final String COLLABORATION = OTHER + " and " + CHANNEL;

    /**
     * #147: the other channel's collaboration starts with the channel's name, its upload of the channel alone comes after
     */
    @Test
    public void aVideoOfTheChannelAloneIsPickedOverACollaborationThatStartsWithItsName() {
        MediaItem collaboration = item("spain", COLLABORATION);
        MediaItem own = item("saguaro", CHANNEL);

        assertSame(own, ChannelUploadsResolver.findVideo(Arrays.asList(collaboration, own), CHANNEL));
    }

    @Test
    public void theChannelAloneIsToldWithoutCaseAndSpaces() {
        MediaItem collaboration = item("spain", COLLABORATION);
        MediaItem own = item("saguaro", " world of drives ");

        assertSame(own, ChannelUploadsResolver.findVideo(Arrays.asList(collaboration, own), CHANNEL));
    }

    @Test
    public void aCollaborationTheChannelIsInIsPickedWhenItHasNoVideoAlone() {
        MediaItem unrelated = item("first", "Somebody Else");
        MediaItem collaboration = item("spain", COLLABORATION);

        assertSame(collaboration, ChannelUploadsResolver.findVideo(Arrays.asList(unrelated, collaboration), CHANNEL));
    }

    @Test
    public void aChannelLikeTheNameIsNotTheChannelOfACollaboration() {
        MediaItem first = item("first", "Somebody Else");
        MediaItem like = item("like", "World of Drives Europe and Somebody Else");

        assertSame(first, ChannelUploadsResolver.findVideo(Arrays.asList(first, like), CHANNEL));
    }

    @Test
    public void theFirstVideoIsPickedWhenNoneHasTheName() {
        MediaItem first = item("first", "Somebody Else");
        MediaItem second = item("second", "Another One");

        assertSame(first, ChannelUploadsResolver.findVideo(Arrays.asList(null, first, second), CHANNEL));
        assertSame(first, ChannelUploadsResolver.findVideo(Arrays.asList(first, second), null));
    }

    @Test
    public void noVideoIsPickedFromAnEmptyRow() {
        assertNull(ChannelUploadsResolver.findVideo(null, CHANNEL));
        assertNull(ChannelUploadsResolver.findVideo(Collections.emptyList(), CHANNEL));
    }

    @Test
    public void theUploaderIsTheChannelOfAVideoOfOneChannel() {
        Result result = ChannelUploadsResolver.toResult(Collections.emptyList(), "UCown", CHANNEL);

        assertEquals("UCown", result.channelId);
        assertTrue(result.collaborators.isEmpty());
    }

    /**
     * The collaboration was uploaded by the other channel: the channel is the collaborator of its name, not the uploader
     */
    @Test
    public void theCollaboratorOfTheNameIsTheChannelOfACollaboration() {
        List<Video> collaborators = Arrays.asList(channel("UCeurope", OTHER), channel("UCdrives", CHANNEL));

        Result result = ChannelUploadsResolver.toResult(collaborators, "UCeurope", CHANNEL);

        assertEquals("UCdrives", result.channelId);
        assertTrue(result.collaborators.isEmpty());
    }

    @Test
    public void theChannelsOfACollaborationArePickedFromWhenNoneHasTheName() {
        List<Video> collaborators = Arrays.asList(channel("UCeurope", OTHER), channel("UCelse", "Somebody Else"));

        Result result = ChannelUploadsResolver.toResult(collaborators, "UCeurope", "Renamed Drives");

        assertNull(result.channelId);
        assertEquals(collaborators, result.collaborators);
    }

    /**
     * Unsubscribe picks among the channels of the collaborations the channel is in: one video of each pair is read
     */
    @Test
    public void theCollaborationsTheChannelIsInAreReadOnceAPair() {
        MediaItem own = item("saguaro", CHANNEL);
        MediaItem spain = item("spain", COLLABORATION);
        MediaItem switzerland = item("switzerland", COLLABORATION.toUpperCase());
        MediaItem other = item("other", "Somebody Else and World of Drives");
        MediaItem unrelated = item("unrelated", "World of Drives Europe and Somebody Else");

        assertEquals(Arrays.asList(spain, other),
                ChannelUploadsResolver.findCollaborations(Arrays.asList(own, spain, null, switzerland, unrelated, other), CHANNEL));
    }

    @Test
    public void noCollaborationIsReadWithoutAName() {
        assertTrue(ChannelUploadsResolver.findCollaborations(Collections.singletonList(item("spain", COLLABORATION)), null).isEmpty());
        assertTrue(ChannelUploadsResolver.findCollaborations(null, CHANNEL).isEmpty());
    }

    @Test
    public void atMostFiveCollaborationsAreRead() {
        List<MediaItem> videos = new java.util.ArrayList<>();

        for (int i = 0; i < 7; i++) {
            videos.add(item("video" + i, "Partner " + i + " and " + CHANNEL));
        }

        assertEquals(videos.subList(0, 5), ChannelUploadsResolver.findCollaborations(videos, CHANNEL));
    }

    /**
     * The channel of the card first, then each other channel once, as the collaborations had them
     */
    @Test
    public void theChannelOfTheCardComesFirstAndEachChannelOnce() {
        Video europe = channel("UCeurope", OTHER);
        Video drives = channel("UCdrives", CHANNEL);
        Video somebody = channel("UCelse", "Somebody Else");

        List<Video> channels = ChannelUploadsResolver.mergeChannels(Arrays.asList(
                Arrays.asList(europe, drives),
                Arrays.asList(channel("UCeurope", OTHER), channel("UCdrives", CHANNEL)),
                Arrays.asList(somebody, channel("UCdrives", CHANNEL))), CHANNEL);

        assertEquals(Arrays.asList(drives, europe, somebody), channels);
    }

    @Test
    public void onlyTheOneSubscriptionOfTheNameTellsTheChannel() {
        assertEquals("UCdrives", ChannelUploadsResolver.findSubscribedId(Collections.singleton("UCdrives")));
        assertNull(ChannelUploadsResolver.findSubscribedId(Collections.emptySet()));
        assertNull(ChannelUploadsResolver.findSubscribedId(new HashSet<>(Arrays.asList("UCone", "UCtwo"))));
    }

    private static MediaItem item(String videoId, String author) {
        Video video = new Video();
        video.videoId = videoId;
        video.author = author;
        return SimpleMediaItem.from(video);
    }

    private static Video channel(String channelId, String name) {
        Video video = new Video();
        video.channelId = channelId;
        video.title = name;
        video.author = name;
        return video;
    }
}
