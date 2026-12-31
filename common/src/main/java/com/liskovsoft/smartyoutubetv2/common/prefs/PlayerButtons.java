package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.smartyoutubetv2.common.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The player buttons (Player > General > Button options, see {@link PlayerTweaksData#isPlayerButtonEnabled}) as each player lays
 * them out: its rows, each with its buttons in their default order. The buttons that are on are put in order in each row (see
 * {@link PlayerTweaksData#getPlayerButtonsOrder}). Not previous, play/pause, next and the live indicator: they're in no row, each
 * player puts them in the same place always.
 */
public final class PlayerButtons {
    /**
     * The player of the classic skin and of Hybrid (Classic player): two rows of buttons, under the progress bar
     */
    public static final int PLAYER_CLASSIC = 0;
    /**
     * The player of the modern skin and of Hybrid: one row, previous, play/pause and next in the middle and the others in groups
     * on both sides (see SkinTraits#hasModernPlayer)
     */
    public static final int PLAYER_MODERN = 1;
    static final int PLAYER_COUNT = 2;
    /**
     * The classic player's top row, after play/pause, previous and next. The clocks are here: the default buttons fill the other
     * row, whose bar shows 12 at most (see ControlBarPresenter.MAX_CONTROLS).
     */
    public static final int CLASSIC_TOP_ROW = 0;
    public static final int CLASSIC_BOTTOM_ROW = 1;
    /**
     * The modern player's start pill: avatar, description, subscription, timestamps, video links, auto-play, next frame. At the
     * right in a right-to-left language, where the two sides are mirrored (see {@link Row#getTitleResId}).
     */
    public static final int MODERN_LEFT = 0;
    /**
     * The modern player's social buttons: in the pill of the side that keeps the two pills closest in width (see ModernControlBar)
     */
    public static final int MODERN_SOCIAL = 1;
    /**
     * The modern player's end pill: everything else. At the left in a right-to-left language.
     */
    public static final int MODERN_RIGHT = 2;

    /**
     * Buttons of a row of a player, in their default order
     */
    public static final class Row {
        private final int titleResId;
        public final List<Long> buttons;

        private Row(int titleResId, long... buttons) {
            this.titleResId = titleResId;
            List<Long> list = new ArrayList<>();

            for (long button : buttons) {
                list.add(button);
            }

            this.buttons = Collections.unmodifiableList(list);
        }

        /**
         * The row's name in the settings: the side it's shown on, the other one in a right-to-left language
         */
        public int getTitleResId(boolean isRtl) {
            if (isRtl && titleResId == R.string.player_buttons_left) {
                return R.string.player_buttons_right;
            }

            if (isRtl && titleResId == R.string.player_buttons_right) {
                return R.string.player_buttons_left;
            }

            return titleResId;
        }
    }

    private static final List<List<Row>> ROWS = Arrays.asList(
            Collections.unmodifiableList(Arrays.asList(
                    new Row(R.string.player_buttons_top_row, PlayerTweaksData.PLAYER_BUTTON_NEXT_FRAME, PlayerTweaksData.PLAYER_BUTTON_REPEAT_MODE,
                            PlayerTweaksData.PLAYER_BUTTON_VIDEO_SPEED, PlayerTweaksData.PLAYER_BUTTON_PIP, PlayerTweaksData.PLAYER_BUTTON_SCREEN_DIMMING,
                            PlayerTweaksData.PLAYER_BUTTON_CHAT, PlayerTweaksData.PLAYER_BUTTON_SEARCH, PlayerTweaksData.PLAYER_BUTTON_HYPE,
                            PlayerTweaksData.PLAYER_BUTTON_SHARE,
                            PlayerTweaksData.PLAYER_BUTTON_SEEK_INTERVAL, PlayerTweaksData.PLAYER_BUTTON_VIDEO_ZOOM, PlayerTweaksData.PLAYER_BUTTON_VIDEO_ROTATE,
                            PlayerTweaksData.PLAYER_BUTTON_VIDEO_FLIP, PlayerTweaksData.PLAYER_BUTTON_AUDIO,
                            PlayerTweaksData.PLAYER_BUTTON_SOUND_OFF, PlayerTweaksData.PLAYER_BUTTON_AUDIO_ONLY,
                            PlayerTweaksData.PLAYER_BUTTON_AFR, PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE,
                            PlayerTweaksData.PLAYER_BUTTON_CLOCKS),
                    new Row(R.string.player_buttons_bottom_row, PlayerTweaksData.PLAYER_BUTTON_HIGH_QUALITY, PlayerTweaksData.PLAYER_BUTTON_OPEN_CHANNEL,
                            PlayerTweaksData.PLAYER_BUTTON_LIKE, PlayerTweaksData.PLAYER_BUTTON_DISLIKE, PlayerTweaksData.PLAYER_BUTTON_SUBTITLES,
                            PlayerTweaksData.PLAYER_BUTTON_ADD_TO_PLAYLIST, PlayerTweaksData.PLAYER_BUTTON_SUBSCRIBE, PlayerTweaksData.PLAYER_BUTTON_VIDEO_INFO,
                            PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS, PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS, PlayerTweaksData.PLAYER_BUTTON_PLAYBACK_QUEUE,
                            PlayerTweaksData.PLAYER_BUTTON_CONTENT_BLOCK, PlayerTweaksData.PLAYER_BUTTON_VIDEO_STATS))),
            Collections.unmodifiableList(Arrays.asList(
                    new Row(R.string.player_buttons_left, PlayerTweaksData.PLAYER_BUTTON_OPEN_CHANNEL, PlayerTweaksData.PLAYER_BUTTON_VIDEO_INFO,
                            PlayerTweaksData.PLAYER_BUTTON_SUBSCRIBE, PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS, PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS,
                            PlayerTweaksData.PLAYER_BUTTON_REPEAT_MODE, PlayerTweaksData.PLAYER_BUTTON_NEXT_FRAME),
                    new Row(R.string.player_buttons_social, PlayerTweaksData.PLAYER_BUTTON_LIKE, PlayerTweaksData.PLAYER_BUTTON_DISLIKE,
                            PlayerTweaksData.PLAYER_BUTTON_HYPE,
                            PlayerTweaksData.PLAYER_BUTTON_ADD_TO_PLAYLIST, PlayerTweaksData.PLAYER_BUTTON_PLAYBACK_QUEUE, PlayerTweaksData.PLAYER_BUTTON_CHAT,
                            PlayerTweaksData.PLAYER_BUTTON_SHARE),
                    new Row(R.string.player_buttons_right, PlayerTweaksData.PLAYER_BUTTON_HIGH_QUALITY, PlayerTweaksData.PLAYER_BUTTON_SUBTITLES,
                            PlayerTweaksData.PLAYER_BUTTON_CONTENT_BLOCK, PlayerTweaksData.PLAYER_BUTTON_VIDEO_STATS, PlayerTweaksData.PLAYER_BUTTON_VIDEO_SPEED,
                            PlayerTweaksData.PLAYER_BUTTON_PIP, PlayerTweaksData.PLAYER_BUTTON_SCREEN_DIMMING, PlayerTweaksData.PLAYER_BUTTON_SEARCH,
                            PlayerTweaksData.PLAYER_BUTTON_SEEK_INTERVAL, PlayerTweaksData.PLAYER_BUTTON_VIDEO_ZOOM, PlayerTweaksData.PLAYER_BUTTON_VIDEO_ROTATE,
                            PlayerTweaksData.PLAYER_BUTTON_VIDEO_FLIP, PlayerTweaksData.PLAYER_BUTTON_AUDIO,
                            PlayerTweaksData.PLAYER_BUTTON_SOUND_OFF, PlayerTweaksData.PLAYER_BUTTON_AUDIO_ONLY,
                            PlayerTweaksData.PLAYER_BUTTON_AFR, PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE,
                            PlayerTweaksData.PLAYER_BUTTON_CLOCKS)))
    );

    /**
     * Each button: the id of its action in the player (0 for the ones in no row), its name in the settings
     */
    private static final Map<Long, int[]> BUTTONS = new HashMap<>();

    static {
        button(PlayerTweaksData.PLAYER_BUTTON_AFR, R.id.action_afr, R.string.auto_frame_rate);
        button(PlayerTweaksData.PLAYER_BUTTON_SOUND_OFF, R.id.action_sound_off, R.string.action_sound_off);
        button(PlayerTweaksData.PLAYER_BUTTON_AUDIO_ONLY, R.id.action_audio_only, R.string.option_background_playback_only_audio);
        button(PlayerTweaksData.PLAYER_BUTTON_AUDIO, R.id.action_audio, R.string.settings_audio);
        button(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE, R.id.action_stream_type, R.string.player_stream_type);
        button(PlayerTweaksData.PLAYER_BUTTON_HYPE, R.id.action_hype, R.string.hype);
        button(PlayerTweaksData.PLAYER_BUTTON_VIDEO_ROTATE, R.id.action_rotate, R.string.video_rotate);
        button(PlayerTweaksData.PLAYER_BUTTON_VIDEO_FLIP, R.id.action_flip, R.string.video_flip);
        button(PlayerTweaksData.PLAYER_BUTTON_CHAT, R.id.action_chat, R.string.open_chat);
        button(PlayerTweaksData.PLAYER_BUTTON_CONTENT_BLOCK, R.id.action_content_block, R.string.content_block_provider);
        button(PlayerTweaksData.PLAYER_BUTTON_SEEK_INTERVAL, R.id.action_seek_interval, R.string.seek_interval);
        button(PlayerTweaksData.PLAYER_BUTTON_NEXT_FRAME, R.id.action_next_frame, R.string.action_next_frame);
        button(PlayerTweaksData.PLAYER_BUTTON_SHARE, R.id.action_share, R.string.share_link);
        button(PlayerTweaksData.PLAYER_BUTTON_VIDEO_INFO, R.id.action_info, R.string.action_video_info);
        button(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS, R.id.action_timestamps, R.string.action_timestamps);
        button(PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS, R.id.action_video_links, R.string.action_video_links);
        button(PlayerTweaksData.PLAYER_BUTTON_CLOCKS, R.id.action_clocks, R.string.action_auto_hide_clocks);
        button(PlayerTweaksData.PLAYER_BUTTON_VIDEO_STATS, R.id.action_video_stats, R.string.action_debug_info);
        button(PlayerTweaksData.PLAYER_BUTTON_PLAYBACK_QUEUE, R.id.action_playback_queue, R.string.action_playback_queue);
        button(PlayerTweaksData.PLAYER_BUTTON_SCREEN_DIMMING, R.id.action_screen_dimming, R.string.screen_dimming);
        button(PlayerTweaksData.PLAYER_BUTTON_VIDEO_ZOOM, R.id.action_video_zoom, R.string.action_video_zoom);
        button(PlayerTweaksData.PLAYER_BUTTON_OPEN_CHANNEL, R.id.action_channel, R.string.action_channel);
        button(PlayerTweaksData.PLAYER_BUTTON_SEARCH, R.id.action_search, R.string.action_search);
        button(PlayerTweaksData.PLAYER_BUTTON_PIP, R.id.action_pip, R.string.run_in_background);
        button(PlayerTweaksData.PLAYER_BUTTON_VIDEO_SPEED, R.id.action_video_speed, R.string.action_video_speed);
        button(PlayerTweaksData.PLAYER_BUTTON_SUBTITLES, R.id.lb_control_closed_captioning, R.string.action_subtitles);
        button(PlayerTweaksData.PLAYER_BUTTON_SUBSCRIBE, R.id.action_subscribe, R.string.action_subscribe);
        button(PlayerTweaksData.PLAYER_BUTTON_LIKE, R.id.action_thumbs_up, R.string.action_like);
        button(PlayerTweaksData.PLAYER_BUTTON_DISLIKE, R.id.action_thumbs_down, R.string.action_dislike);
        button(PlayerTweaksData.PLAYER_BUTTON_ADD_TO_PLAYLIST, R.id.action_playlist_add, R.string.action_playlist_add);
        button(PlayerTweaksData.PLAYER_BUTTON_PLAY_PAUSE, 0, R.string.action_play_pause);
        button(PlayerTweaksData.PLAYER_BUTTON_REPEAT_MODE, R.id.action_repeat, R.string.action_repeat_mode);
        button(PlayerTweaksData.PLAYER_BUTTON_NEXT, 0, R.string.action_next);
        button(PlayerTweaksData.PLAYER_BUTTON_PREVIOUS, 0, R.string.action_previous);
        button(PlayerTweaksData.PLAYER_BUTTON_HIGH_QUALITY, R.id.lb_control_high_quality, R.string.playback_settings);
        // The live indicator by the time, a button while behind (see PlaybackTransportRowPresenter)
        button(PlayerTweaksData.PLAYER_BUTTON_LIVE, 0, R.string.live_indicator_button);
    }

    private PlayerButtons() {
    }

    /**
     * @param player {@link #PLAYER_CLASSIC} or {@link #PLAYER_MODERN}
     */
    public static List<Row> getRows(int player) {
        return ROWS.get(player);
    }

    /**
     * The buttons of all the rows of the player, in their default order
     */
    public static List<Long> getButtons(int player) {
        List<Long> result = new ArrayList<>();

        for (Row row : getRows(player)) {
            result.addAll(row.buttons);
        }

        return result;
    }

    /**
     * @return the id of the button's action in the player, 0 for previous, play/pause, next and the live indicator
     */
    public static int getActionId(long button) {
        int[] values = BUTTONS.get(button);
        return values != null ? values[0] : 0;
    }

    /**
     * @return the button's name in the settings, 0 for one that isn't a player button
     */
    public static int getTitle(long button) {
        int[] values = BUTTONS.get(button);
        return values != null ? values[1] : 0;
    }

    private static void button(long button, int actionId, int titleResId) {
        BUTTONS.put(button, new int[] {actionId, titleResId});
    }
}
