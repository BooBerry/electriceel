package com.liskovsoft.leanbackassistant.media;

import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * The progress of a card of a home screen channel, kept in the card's intent: YouTube's, told with the row, and the player's, told as the
 * video was left. The card shows the later one. The row is published again every 15 minutes, and YouTube may still tell the older place
 * then (or never tell the new one, e.g. with the history paused): the same place told again isn't a later one.
 */
public final class CardProgress {
    private static final String YOUTUBE_PREFIX = "ATV_YOUTUBE_";
    private static final String PLAYER_PREFIX = "ATV_PLAYER_";
    private final ClipProgress mYouTube;
    @Nullable
    private final ClipProgress mPlayer;

    private CardProgress(ClipProgress youTube, @Nullable ClipProgress player) {
        mYouTube = youTube;
        mPlayer = player;
    }

    /**
     * @return null for a card without it, e.g. one published by a version before it
     */
    @Nullable
    public static CardProgress from(@Nullable Intent intent) {
        ClipProgress youTube = intent != null ? ClipProgress.from(intent, YOUTUBE_PREFIX) : null;

        return youTube != null ? new CardProgress(youTube, ClipProgress.from(intent, PLAYER_PREFIX)) : null;
    }

    /**
     * Of a card published again
     *
     * @param shown the card's till now, null for a new card
     * @param youTube as YouTube tells it now
     */
    public static CardProgress update(@Nullable CardProgress shown, ClipProgress youTube) {
        if (shown == null) {
            return new CardProgress(youTube, null);
        }

        // The player's is kept with a new place too: the video may have been left after the row was fetched
        return new CardProgress(shown.mYouTube.isSamePlace(youTube) ? shown.mYouTube : youTube, shown.mPlayer);
    }

    /**
     * Of the card of a video just left
     */
    public CardProgress withPlayer(ClipProgress player) {
        return new CardProgress(mYouTube, player.durationMs > 0 ? player : player.withDuration(mYouTube.durationMs));
    }

    /**
     * Of the card of a video taken out of the history: no place is left, YouTube's neither. One it tells later is a new one.
     */
    public CardProgress notWatched(long timeMs) {
        return new CardProgress(new ClipProgress(0, 0, mYouTube.durationMs, timeMs), null);
    }

    public void putTo(Intent intent) {
        mYouTube.putTo(intent, YOUTUBE_PREFIX);

        if (mPlayer != null) {
            mPlayer.putTo(intent, PLAYER_PREFIX);
        } else {
            ClipProgress.removeFrom(intent, PLAYER_PREFIX);
        }
    }

    /**
     * What the video opened from the card goes with: the app has the player's itself (see VideoStateService)
     */
    @NonNull
    public ClipProgress getYouTube() {
        return mYouTube;
    }

    @NonNull
    public ClipProgress getShown() {
        return mPlayer != null && mPlayer.timeMs >= mYouTube.timeMs ? mPlayer : mYouTube;
    }
}
