package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Intent;
import android.net.Uri;

import com.liskovsoft.leanbackassistant.media.CardProgress;
import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.leanbackassistant.utils.AppUtil;
import com.liskovsoft.sharedutils.helpers.GlobalConstants;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Links other apps and browsers open the app with: vnd.youtube videos and the tabs of a channel's @handle page
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class IntentExtractorLinksTest {
    /**
     * The form other apps hand YouTube's videos over in (e.g. trailers): no host, the id is all there is
     */
    @Test
    public void aVndLinkWithoutSlashesIsAVideo() {
        Intent intent = view("vnd.youtube:9bZkp7q19f0");

        assertEquals("9bZkp7q19f0", IntentExtractor.extractVideoId(intent));
        // The processors before the video's one leave it (see SplashPresenter.initIntentChain)
        assertNull(IntentExtractor.extractSearchText(intent));
        assertNull(IntentExtractor.extractChannelId(intent));
        assertNull(IntentExtractor.extractPlaylistId(intent));
    }

    @Test
    public void aVndLinkWithSlashesIsStillAVideo() {
        assertEquals("9bZkp7q19f0", IntentExtractor.extractVideoId(view("vnd.youtube://9bZkp7q19f0")));
    }

    @Test
    public void aVndLinkWithoutSlashesKeepsItsTime() {
        Intent intent = view("vnd.youtube:9bZkp7q19f0?t=30");

        assertEquals("9bZkp7q19f0", IntentExtractor.extractVideoId(intent));
        assertEquals(30_000, IntentExtractor.extractVideoTimeMs(intent));
    }

    @Test
    public void aVndLinkWithSlashesKeepsItsTime() {
        Intent intent = view("vnd.youtube://9bZkp7q19f0?t=1m5s");

        assertEquals("9bZkp7q19f0", IntentExtractor.extractVideoId(intent));
        assertEquals(65_000, IntentExtractor.extractVideoTimeMs(intent));
    }

    @Test
    public void aChannelPageIsTheChannel() {
        assertEquals("@LofiGirl", IntentExtractor.extractChannelId(view("https://www.youtube.com/@LofiGirl")));
    }

    @Test
    public void aTabOfAChannelIsTheChannel() {
        assertEquals("@LofiGirl", IntentExtractor.extractChannelId(view("https://www.youtube.com/@LofiGirl/live")));
        assertEquals("@LofiGirl", IntentExtractor.extractChannelId(view("https://www.youtube.com/@LofiGirl/videos")));
        assertEquals("@LofiGirl", IntentExtractor.extractChannelId(view("https://m.youtube.com/@LofiGirl/streams")));
        assertNull(IntentExtractor.extractVideoId(view("https://www.youtube.com/@LofiGirl/live")));
    }

    /**
     * The channel's processor goes before the video's one (see SplashPresenter.initIntentChain): a video of the channel isn't the channel
     */
    @Test
    public void aShortOfAChannelIsAVideo() {
        Intent intent = view("https://www.youtube.com/@LofiGirl/shorts/jfKfPfyJRdk");

        assertNull(IntentExtractor.extractChannelId(intent));
        assertEquals("jfKfPfyJRdk", IntentExtractor.extractVideoId(intent));
    }

    @Test
    public void aWatchLinkIsAVideo() {
        Intent intent = view("https://www.youtube.com/watch?v=dQw4w9WgXcQ");

        assertNull(IntentExtractor.extractChannelId(intent));
        assertEquals("dQw4w9WgXcQ", IntentExtractor.extractVideoId(intent));
    }

    @Test
    public void aShareLinkIsAVideo() {
        Intent intent = view("https://youtu.be/lBeMDqcWTG8");

        assertNull(IntentExtractor.extractChannelId(intent));
        assertEquals("lBeMDqcWTG8", IntentExtractor.extractVideoId(intent));
    }

    /**
     * A home screen card tells whose it is and how far its video was watched (electriceel #260). Another app's link can't.
     */
    @Test
    public void aHomeScreenCardsExtras() {
        Intent card = view("https://www.youtube.com/watch?v=9bZkp7q19f0")
                .putExtra(GlobalConstants.ATV_INTENT, true)
                .putExtra(AppUtil.ATV_ACCOUNT_ID, "First");
        CardProgress.update(null, ClipProgress.from(30_000, 60_000, 5_000)).withPlayer(ClipProgress.from(45_000, 60_000, 6_000)).putTo(card);

        assertEquals("First", IntentExtractor.extractATVAccountId(card));
        assertEquals("YouTube's: the player's is in the app", 30, IntentExtractor.extractATVProgress(card).startTimeSeconds);

        card.removeExtra(GlobalConstants.ATV_INTENT);

        assertNull(IntentExtractor.extractATVAccountId(card));
        assertNull(IntentExtractor.extractATVProgress(card));
        assertNull(IntentExtractor.extractATVAccountId(null));
        assertNull(IntentExtractor.extractATVProgress(null));
    }

    private static Intent view(String url) {
        return new Intent(Intent.ACTION_VIEW, Uri.parse(url));
    }
}
