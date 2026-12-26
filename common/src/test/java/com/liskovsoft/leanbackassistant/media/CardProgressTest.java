package com.liskovsoft.leanbackassistant.media;

import android.content.Intent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * electriceel #260: which progress a home screen card shows, YouTube's or the player's
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CardProgressTest {
    private static final long DURATION_MS = 600_000;

    @Test
    public void aNewCardShowsYouTubes() {
        CardProgress card = CardProgress.update(null, youTube(50, 300, 1_000));

        assertEquals(300_000, card.getShown().getPositionMs());
    }

    @Test
    public void aVideoLeftShowsThePlayers() {
        CardProgress card = CardProgress.update(null, youTube(50, 300, 1_000)).withPlayer(player(400_000, 2_000));

        assertEquals(400_000, card.getShown().getPositionMs());
        assertEquals("what it's opened with", 300, card.getYouTube().startTimeSeconds);
    }

    /**
     * YouTube still tells the place of before (it lags, or the history is paused): the same place told again isn't a later one
     */
    @Test
    public void theSamePlaceToldAgainKeepsThePlayers() {
        CardProgress card = CardProgress.update(null, youTube(50, 300, 1_000)).withPlayer(player(400_000, 2_000));

        CardProgress published = CardProgress.update(card, youTube(50, 300, 3_000));

        assertEquals(400_000, published.getShown().getPositionMs());
        assertEquals("as old as it was first told", 1_000, published.getYouTube().timeMs);
    }

    /**
     * Watched on another device since
     */
    @Test
    public void aNewPlaceIsShown() {
        CardProgress card = CardProgress.update(null, youTube(50, 300, 1_000)).withPlayer(player(400_000, 2_000));

        CardProgress published = CardProgress.update(card, youTube(80, 480, 3_000));

        assertEquals(480_000, published.getShown().getPositionMs());
        assertEquals(3_000, published.getYouTube().timeMs);
    }

    /**
     * The row was fetched, the video left, and only then the row published
     */
    @Test
    public void aNewPlaceToldBeforeTheVideoWasLeftIsNotShown() {
        CardProgress card = CardProgress.update(null, youTube(50, 300, 1_000)).withPlayer(player(400_000, 3_000));

        CardProgress published = CardProgress.update(card, youTube(55, 330, 2_000));

        assertEquals(400_000, published.getShown().getPositionMs());
    }

    @Test
    public void keptInTheIntent() {
        Intent intent = new Intent();
        CardProgress.update(null, youTube(50, 300, 1_000)).withPlayer(player(400_000, 2_000)).putTo(intent);

        CardProgress card = CardProgress.from(intent);

        assertEquals(400_000, card.getShown().getPositionMs());
        assertEquals(2_000, card.getShown().timeMs);
        assertEquals(50, card.getYouTube().percentWatched);
        assertEquals(300, card.getYouTube().startTimeSeconds);
        assertEquals(DURATION_MS, card.getYouTube().durationMs);
        assertEquals(1_000, card.getYouTube().timeMs);
    }

    @Test
    public void thePlayersIsGoneFromTheIntentWithIt() {
        Intent intent = new Intent();
        CardProgress.update(null, youTube(50, 300, 1_000)).withPlayer(player(400_000, 2_000)).putTo(intent);
        CardProgress.update(null, youTube(50, 300, 1_000)).putTo(intent);

        assertEquals(300_000, CardProgress.from(intent).getShown().getPositionMs());
    }

    /**
     * Published by a version before it
     */
    @Test
    public void noneInAnOlderCard() {
        assertNull(CardProgress.from(new Intent().putExtra("other", 1)));
        assertNull(CardProgress.from(null));
    }

    /**
     * Of a video the player doesn't know the length of, over the card's
     */
    @Test
    public void thePlayersTakesTheCardsDuration() {
        ClipProgress left = new ClipProgress(-1, 150, -1, 2_000);

        assertEquals(DURATION_MS, CardProgress.update(null, youTube(-1, 0, 1_000)).withPlayer(left).getShown().durationMs);
        ClipProgress withDuration = player(400_000, 2_000);
        assertSame(withDuration, CardProgress.update(null, youTube(-1, 0, 1_000)).withPlayer(withDuration).getShown());
    }

    @Test
    public void theEndOfTheBar() {
        assertEquals("not told", 0, youTube(-1, 0, 0).getPositionMs());
        assertEquals("not started", 0, youTube(0, 0, 0).getPositionMs());
        assertEquals("the percent alone", 180_000, youTube(30, 0, 0).getPositionMs());
        assertEquals("the exact place first", 200_000, youTube(30, 200, 0).getPositionMs());
        assertEquals("watched to the end", DURATION_MS, youTube(100, 0, 0).getPositionMs());
        assertEquals("not past the end", DURATION_MS, youTube(99, 700, 0).getPositionMs());
        assertEquals("a live stream has no length", 0, new ClipProgress(50, 300, -1, 0).getPositionMs());
    }

    @Test
    public void asThePlayerLeftIt() {
        ClipProgress half = ClipProgress.from(300_000, DURATION_MS, 5_000);
        ClipProgress ended = ClipProgress.from(DURATION_MS, DURATION_MS, 5_000);

        assertEquals(50, half.percentWatched);
        assertEquals(300, half.startTimeSeconds);
        assertEquals(5_000, half.timeMs);
        assertEquals(100, ended.percentWatched);
        assertEquals("starts again", 0, ended.startTimeSeconds);
        assertEquals(DURATION_MS, ended.getPositionMs());
        assertEquals("back at the start", 0, ClipProgress.from(0, DURATION_MS, 5_000).getPositionMs());
    }

    private static ClipProgress youTube(int percentWatched, int startTimeSeconds, long timeMs) {
        return new ClipProgress(percentWatched, startTimeSeconds, DURATION_MS, timeMs);
    }

    private static ClipProgress player(long positionMs, long timeMs) {
        return ClipProgress.from(positionMs, DURATION_MS, timeMs);
    }
}
