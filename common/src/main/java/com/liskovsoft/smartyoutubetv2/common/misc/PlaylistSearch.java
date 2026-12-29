package com.liskovsoft.smartyoutubetv2.common.misc;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaGroup;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Search inside a playlist (see ChannelUploadsPresenter). YouTube has none: the playlist is read whole and its videos are matched
 * here, by their title and their channel's name.<br/>
 * Each word of the query is in one of them, anywhere in a word ("craft" finds "Minecraft"), without case or accents ("cafe" finds
 * "Café"). Words are letters and digits (see KeywordFilter.getWords): "AC/DC" is "ac dc".
 */
public final class PlaylistSearch {
    private static final Pattern MARKS = Pattern.compile("\\p{Mn}+");
    // Mixes are endless: YouTube makes up their videos as they play (e.g. "RDMM", "RD" + a video id). The player tells them the same way.
    private static final String MIX_PREFIX = "RD";
    // Liked music is read its own way (see ChannelUploadsPresenter.update), not as a playlist opened as a channel
    private static final String LIKED_MUSIC = Video.PLAYLIST_LIKED_MUSIC;

    private PlaylistSearch() {
    }

    /**
     * @return the playlist that can be searched, or null: none, a mix or Liked music
     */
    @Nullable
    public static String getSearchablePlaylistId(@Nullable Video item) {
        String playlistId = item != null ? item.findPlaylistId() : null;

        if (TextUtils.isEmpty(playlistId) || playlistId.startsWith(MIX_PREFIX) || LIKED_MUSIC.equals(playlistId)) {
            return null;
        }

        return playlistId;
    }

    /**
     * @return the words of the query as they're matched, once each. Empty without words.
     */
    public static List<String> getQueryWords(@Nullable CharSequence query) {
        Set<String> words = new LinkedHashSet<>();

        for (String word : KeywordFilter.getWords(query)) {
            String folded = fold(word);

            if (!folded.isEmpty()) {
                words.add(folded);
            }
        }

        return new ArrayList<>(words);
    }

    /**
     * @return what the query words are matched in: the title and the channel's name of the video, as the words of the query are
     */
    public static String getSearchText(Video video) {
        if (video == null) {
            return "";
        }

        List<String> words = new ArrayList<>();

        for (String text : new String[] {video.getTitle(), video.getAuthor()}) {
            for (String word : KeywordFilter.getWords(text)) {
                words.add(fold(word));
            }
        }

        return TextUtils.join(" ", words);
    }

    /**
     * @param searchText see {@link #getSearchText}
     * @param queryWords see {@link #getQueryWords}
     * @return every word of the query is in the text. Never without words.
     */
    public static boolean matches(@Nullable String searchText, List<String> queryWords) {
        if (searchText == null || queryWords == null || queryWords.isEmpty()) {
            return false;
        }

        for (String word : queryWords) {
            // Never across two words: the query's have no space
            if (!searchText.contains(word)) {
                return false;
            }
        }

        return true;
    }

    /**
     * The videos a search found, as a group to look up what hides some of them before they're shown (see HiddenVideoResolver): the
     * results only, not the thousands of videos of the playlist
     * @param type the group's, as the cards' (e.g. MediaGroup.TYPE_WATCH_LATER in its section): the filters are of its section
     */
    public static MediaGroup toMediaGroup(List<Video> videos, int type) {
        YouTubeMediaGroup group = new YouTubeMediaGroup(type);
        List<MediaItem> items = new ArrayList<>();

        for (Video video : videos) {
            if (video.mediaItem != null) {
                items.add(video.mediaItem);
            }
        }

        group.setMediaItems(items);

        return group;
    }

    /**
     * A word of KeywordFilter.getWords without its accents: "café" is "cafe". The marks of other scripts go too, the same way in the
     * query and in the text, so they still match.
     */
    private static String fold(String word) {
        if (TextUtils.isEmpty(word)) {
            return "";
        }

        String withoutMarks = MARKS.matcher(Normalizer.normalize(word, Normalizer.Form.NFD)).replaceAll("");

        return Normalizer.normalize(withoutMarks, Normalizer.Form.NFC);
    }

    /**
     * The videos of a playlist read whole, each with what the words of a query are matched in (see {@link #getSearchText}). They're in
     * one group, the whole playlist, also while they're the results of a search: playback goes on with the next video of the playlist,
     * not with the next result (see SuggestionsController.findNextSectionVideo).
     */
    public static final class Videos {
        private final List<Video> mVideos = new ArrayList<>();
        private final List<String> mSearchTexts = new ArrayList<>();
        private final VideoGroup mGroup;

        /**
         * @param playlist the playlist's videos (see ContentService.getPlaylistVideosObserve), in their order
         * @param title the playlist's, for its group
         */
        public Videos(@Nullable MediaGroup playlist, @Nullable String title) {
            List<MediaItem> items = playlist != null ? playlist.getMediaItems() : null;

            if (items != null) {
                for (MediaItem item : items) {
                    Video video = item != null ? Video.from(item) : null;

                    // Without a video, a card has nothing to play (e.g. a deleted one)
                    if (video == null || video.videoId == null) {
                        continue;
                    }

                    // Before the text: the words are looked for in the title shown
                    UnlocalizedTitleManager.addKnownTitle(video);
                    mVideos.add(video);
                    mSearchTexts.add(getSearchText(video));
                }
            }

            // A list of its own: a video taken out of the group (e.g. by its card, see VideoGroupObjectAdapter) stays here until remove
            mGroup = VideoGroup.from(new ArrayList<>(mVideos));
            mGroup.setTitle(title);
            // As the playlist opened as a channel (see ChannelUploadsPresenter)
            mGroup.setType(MediaGroup.TYPE_CHANNEL_UPLOADS);
        }

        /**
         * @return the videos the query finds, in the playlist's order
         */
        public List<Video> find(List<String> queryWords) {
            List<Video> result = new ArrayList<>();

            for (int i = 0; i < mVideos.size(); i++) {
                if (matches(mSearchTexts.get(i), queryWords)) {
                    result.add(mVideos.get(i));
                }
            }

            return result;
        }

        /**
         * The whole playlist, the group of its videos
         */
        public VideoGroup getGroup() {
            return mGroup;
        }

        /**
         * The video was taken out of the playlist (e.g. Remove from playlist): it's found no more, and doesn't play next
         */
        public void remove(@Nullable String videoId) {
            if (videoId == null) {
                return;
            }

            for (int i = mVideos.size() - 1; i >= 0; i--) {
                Video video = mVideos.get(i);

                if (videoId.equals(video.videoId)) {
                    mVideos.remove(i);
                    mSearchTexts.remove(i);
                    mGroup.remove(video);
                }
            }
        }

        public int size() {
            return mVideos.size();
        }
    }
}
