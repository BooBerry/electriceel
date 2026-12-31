package com.liskovsoft.smartyoutubetv2.tv.ui.modern.playback;

import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerButtons;
import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public class ModernActionStyleTest {
    @Test
    public void groups_followReferenceLayout() {
        assertEquals(ModernActionStyle.GROUP_LEFT, ModernActionStyle.groupOf(R.id.action_channel, false));
        assertEquals(ModernActionStyle.GROUP_LEFT, ModernActionStyle.groupOf(R.id.action_info, false));
        assertEquals(ModernActionStyle.GROUP_SOCIAL, ModernActionStyle.groupOf(R.id.action_thumbs_up, false));
        assertEquals(ModernActionStyle.GROUP_SOCIAL, ModernActionStyle.groupOf(R.id.action_chat, false));
        assertEquals(ModernActionStyle.GROUP_OTHER, ModernActionStyle.groupOf(R.id.lb_control_high_quality, false));
        assertEquals(ModernActionStyle.GROUP_OTHER, ModernActionStyle.groupOf(R.id.action_video_speed, false));
        assertEquals(ModernActionStyle.GROUP_TRANSPORT, ModernActionStyle.groupOf(R.id.action_video_speed, true));
    }

    @Test
    public void shapes() {
        assertEquals(ModernActionStyle.SHAPE_AVATAR, ModernActionStyle.shapeOf(R.id.action_channel));
        // The video description is the "i" icon (final layout of the player)
        assertEquals(ModernActionStyle.SHAPE_ICON, ModernActionStyle.shapeOf(R.id.action_info));
        assertEquals(R.drawable.modern_ic_info, ModernActionStyle.iconOf(R.id.action_info, false));
        assertEquals(ModernActionStyle.SHAPE_ICON, ModernActionStyle.shapeOf(R.id.action_subscribe));
        assertEquals(ModernActionStyle.SHAPE_ICON, ModernActionStyle.shapeOf(R.id.action_thumbs_up));
    }

    /**
     * The stats overlay's button: Stats for nerds, a bug (outlined off, filled on), in the modern player only
     */
    @Test
    public void stats_forNerds_aBug() {
        assertEquals(R.drawable.modern_ic_bug_report, ModernActionStyle.iconOf(R.id.action_video_stats, false));
        assertEquals(R.drawable.modern_ic_bug_report_filled, ModernActionStyle.iconOf(R.id.action_video_stats, true));
        assertEquals(R.string.stats_for_nerds, ModernActionStyle.labelOf(R.id.action_video_stats));
        // The others keep their own
        assertEquals(0, ModernActionStyle.labelOf(R.id.action_thumbs_up));
        assertEquals(0, ModernActionStyle.labelOf(R.id.action_video_speed));
    }

    /**
     * The auto frame rate's button: its own AFR sign (was the HD one), struck out with the AFR off
     */
    @Test
    public void afr_itsOwnSign_struckOutOff() {
        assertEquals(R.drawable.modern_ic_afr, ModernActionStyle.iconOf(R.id.action_afr, true));
        assertEquals(R.drawable.modern_ic_afr_off, ModernActionStyle.iconOf(R.id.action_afr, false));
    }

    @Test
    public void icons_dependOnState() {
        assertEquals(R.drawable.modern_ic_thumb_up, ModernActionStyle.iconOf(R.id.action_thumbs_up, false));
        assertEquals(R.drawable.modern_ic_thumb_up_filled, ModernActionStyle.iconOf(R.id.action_thumbs_up, true));
        assertEquals(R.drawable.modern_ic_high_quality, ModernActionStyle.iconOf(R.id.lb_control_high_quality, false));
        assertEquals(0, ModernActionStyle.iconOf(R.id.action_channel, false));
        assertEquals(R.drawable.modern_ic_notifications, ModernActionStyle.iconOf(R.id.action_subscribe, false));
        assertEquals(R.drawable.modern_ic_notifications_filled, ModernActionStyle.iconOf(R.id.action_subscribe, true));
    }

    @Test
    public void startGroup_avatarDescriptionSubscription() {
        int avatar = startOrder(R.id.action_channel);
        int description = startOrder(R.id.action_info);
        int subscription = startOrder(R.id.action_subscribe);
        assertEquals(avatar + 1, description);
        assertEquals(description + 1, subscription);
    }

    /**
     * The time codes of the description: after the subscription, a table of contents icon
     */
    @Test
    public void timestamps_afterSubscription() {
        assertEquals(ModernActionStyle.GROUP_LEFT, ModernActionStyle.groupOf(R.id.action_timestamps, false));
        assertEquals(R.drawable.modern_ic_timestamps, ModernActionStyle.iconOf(R.id.action_timestamps, false));
        assertEquals(R.drawable.modern_ic_timestamps, ModernActionStyle.iconOf(R.id.action_timestamps, true));
        assertEquals(startOrder(R.id.action_subscribe) + 1, startOrder(R.id.action_timestamps));
        assertEquals(startOrder(R.id.action_timestamps) + 1, startOrder(R.id.action_video_links));
    }

    /**
     * The links of the description to other videos: after the timestamps, a stack of videos icon
     */
    @Test
    public void videoLinks_afterTheTimestamps() {
        assertEquals(ModernActionStyle.GROUP_LEFT, ModernActionStyle.groupOf(R.id.action_video_links, false));
        assertEquals(R.drawable.modern_ic_video_links, ModernActionStyle.iconOf(R.id.action_video_links, false));
        assertEquals(R.drawable.modern_ic_video_links, ModernActionStyle.iconOf(R.id.action_video_links, true));
        assertEquals(startOrder(R.id.action_timestamps) + 1, startOrder(R.id.action_video_links));
    }

    /**
     * The button of the top right corner clocks: on the right, in the end pill, a clock filled while it hides them
     */
    @Test
    public void clocks_onTheRight() {
        assertEquals(ModernActionStyle.GROUP_OTHER, ModernActionStyle.groupOf(R.id.action_clocks, false));
        assertEquals(R.drawable.modern_ic_schedule, ModernActionStyle.iconOf(R.id.action_clocks, false));
        assertEquals(R.drawable.modern_ic_schedule_filled, ModernActionStyle.iconOf(R.id.action_clocks, true));
    }

    /**
     * Audio only: on the right, in the end pill, headphones filled while the video is off
     */
    @Test
    public void audioOnly_onTheRight() {
        assertEquals(ModernActionStyle.GROUP_OTHER, ModernActionStyle.groupOf(R.id.action_audio_only, false));
        assertEquals(R.drawable.modern_ic_headphones, ModernActionStyle.iconOf(R.id.action_audio_only, false));
        assertEquals(R.drawable.modern_ic_headphones_filled, ModernActionStyle.iconOf(R.id.action_audio_only, true));
    }

    /**
     * Stream type (SABR or DASH): on the right, in the end pill, two arrows in either state (it has no on state)
     */
    @Test
    public void streamType_onTheRight() {
        assertEquals(ModernActionStyle.GROUP_OTHER, ModernActionStyle.groupOf(R.id.action_stream_type, false));
        assertEquals(R.drawable.modern_ic_stream_type, ModernActionStyle.iconOf(R.id.action_stream_type, false));
        assertEquals(R.drawable.modern_ic_stream_type, ModernActionStyle.iconOf(R.id.action_stream_type, true));
    }

    /**
     * The audio options: YouTube's speaker in either state
     */
    @Test
    public void audio_onTheRight() {
        assertEquals(ModernActionStyle.GROUP_OTHER, ModernActionStyle.groupOf(R.id.action_audio, false));
        assertEquals(R.drawable.modern_ic_audio, ModernActionStyle.iconOf(R.id.action_audio, false));
        assertEquals(R.drawable.modern_ic_audio, ModernActionStyle.iconOf(R.id.action_audio, true));
    }

    /**
     * Hype: with Like and Dislike, a shooting star in either state (it has no on state)
     */
    @Test
    public void hype_withTheSocialButtons() {
        assertEquals(ModernActionStyle.GROUP_SOCIAL, ModernActionStyle.groupOf(R.id.action_hype, false));
        assertEquals(R.drawable.modern_ic_hype, ModernActionStyle.iconOf(R.id.action_hype, false));
        assertEquals(R.drawable.modern_ic_hype, ModernActionStyle.iconOf(R.id.action_hype, true));
    }

    /**
     * The place of an action in the start pill by default: its place in the modern player's left row, the order the settings
     * start from (PlayerButtons, #164)
     */
    private static int startOrder(int actionId) {
        List<Long> buttons = PlayerButtons.getRows(PlayerButtons.PLAYER_MODERN).get(PlayerButtons.MODERN_LEFT).buttons;

        for (int i = 0; i < buttons.size(); i++) {
            if (PlayerButtons.getActionId(buttons.get(i)) == actionId) {
                return i;
            }
        }

        return buttons.size();
    }
}
