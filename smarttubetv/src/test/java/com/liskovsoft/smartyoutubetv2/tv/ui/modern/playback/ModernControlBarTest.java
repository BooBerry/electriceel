package com.liskovsoft.smartyoutubetv2.tv.ui.modern.playback;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.leanback.widget.Action;
import androidx.leanback.widget.PlaybackControlsRow;
import androidx.leanback.widget.Presenter;

import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerButtons;
import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The buttons of the modern player in a right-to-left language: the ones at the sides on the mirrored pixels, previous, play/pause
 * and next left to right as always (#288)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernControlBarTest {
    private static final int[] FEW = {R.id.action_channel, R.id.action_info, R.id.action_subscribe,
            R.id.action_thumbs_up, R.id.action_thumbs_down, R.id.lb_control_closed_captioning, R.id.lb_control_high_quality};
    /**
     * More at the start: the social buttons go to the other side, with the settings
     */
    private static final int[] SOCIAL_AT_END = {R.id.action_channel, R.id.action_info, R.id.action_timestamps, R.id.action_subscribe,
            R.id.action_thumbs_up, R.id.action_thumbs_down, R.id.action_chat, R.id.lb_control_high_quality};
    /**
     * More at the end: the social buttons go after the ones of the start
     */
    private static final int[] SOCIAL_AT_START = {R.id.action_channel, R.id.action_info,
            R.id.action_thumbs_up, R.id.action_thumbs_down, R.id.lb_control_closed_captioning, R.id.action_video_stats,
            R.id.action_video_speed, R.id.action_pip, R.id.action_search};

    private final ModernControlButtonPresenterSelector mPresenters = new ModernControlButtonPresenterSelector(false);
    private View mRow;
    private ModernControlBar mSides;
    private ModernControlBar mTransport;

    @Test
    public void rightToLeft_sidesMirroredToThePixel() {
        // All of them: closer together, and previous, play/pause and next moved off the center
        for (int[] actions : new int[][] {FEW, SOCIAL_AT_END, SOCIAL_AT_START, all()}) {
            show(false, actions);
            List<int[]> leftToRight = bounds(mSides);
            int transportLeft = x(mTransport);
            int transportRight = transportLeft + mTransport.getWidth();

            show(true, actions);
            List<int[]> rightToLeft = bounds(mSides);

            assertEquals(actions.length, leftToRight.size());
            assertEquals(actions.length, rightToLeft.size());

            for (int i = 0; i < actions.length; i++) {
                int[] expected = leftToRight.get(i);
                int width = mRow.getWidth();
                assertEquals("Button " + i + " of " + actions.length, Arrays.toString(new int[] {width - expected[1], width - expected[0], expected[2]}),
                        Arrays.toString(rightToLeft.get(i)));
            }

            assertEquals(mRow.getWidth() - transportRight, x(mTransport));
        }
    }

    @Test
    public void rightToLeft_startsAtTheRightEdge() {
        show(true, SOCIAL_AT_END);

        assertEquals(Arrays.asList(R.id.lb_control_high_quality, R.id.action_chat, R.id.action_thumbs_down, R.id.action_thumbs_up,
                R.id.action_subscribe, R.id.action_timestamps, R.id.action_info, R.id.action_channel), fromTheLeft(mSides));
        assertEquals(mSides.getWidth(), button(R.id.action_channel).getRight());
        assertEquals(0, button(R.id.lb_control_high_quality).getLeft());
    }

    @Test
    public void leftToRight_startsAtTheLeftEdge() {
        show(false, SOCIAL_AT_END);

        List<Integer> expected = new ArrayList<>();
        for (int action : SOCIAL_AT_END) {
            expected.add(action);
        }

        assertEquals(expected, fromTheLeft(mSides));
        assertEquals(0, button(R.id.action_channel).getLeft());
        assertEquals(mSides.getWidth(), button(R.id.lb_control_high_quality).getRight());
    }

    @Test
    public void previousPlayNext_inTheSameOrderInBoth() {
        show(false, FEW);
        List<Integer> leftToRight = fromTheLeft(mTransport);
        int left = x(mTransport);

        show(true, FEW);

        assertEquals(Arrays.asList(R.id.lb_control_skip_previous, R.id.lb_control_play_pause, R.id.lb_control_skip_next), leftToRight);
        assertEquals(leftToRight, fromTheLeft(mTransport));
        assertEquals(left, x(mTransport));
    }

    /**
     * Right goes to the button at the right on the screen, from one end of the row to the other, and Left back
     */
    @Test
    public void leftAndRightKeys_followTheScreen() {
        for (boolean rtl : new boolean[] {false, true}) {
            show(rtl, SOCIAL_AT_START);

            List<View> buttons = new ArrayList<>();
            buttons.addAll(focusables(mSides));
            buttons.addAll(focusables(mTransport));
            Collections.sort(buttons, (a, b) -> x(a) - x(b));

            assertEquals(SOCIAL_AT_START.length + 3, buttons.size());

            for (int i = 0; i < buttons.size() - 1; i++) {
                assertTrue(buttons.get(i).requestFocus());
                assertEquals("Right of " + i + ", right to left: " + rtl, buttons.get(i + 1), buttons.get(i).focusSearch(View.FOCUS_RIGHT));
                assertTrue(buttons.get(i + 1).requestFocus());
                assertEquals("Left of " + (i + 1) + ", right to left: " + rtl, buttons.get(i), buttons.get(i + 1).focusSearch(View.FOCUS_LEFT));
            }
        }
    }

    /**
     * The row of the player with these buttons, in the order given, as ModernVideoPlayerGlue puts them in it
     */
    private void show(boolean rtl, int... actionIds) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Modern_Player);
        FrameLayout root = new FrameLayout(activity);
        root.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

        LayoutInflater inflater = LayoutInflater.from(activity);
        mRow = inflater.inflate(R.layout.modern_playback_transport_row, root, false);
        root.addView(mRow);
        mSides = addBar(inflater, R.id.secondary_controls_dock);
        mTransport = addBar(inflater, R.id.controls_dock);

        for (int actionId : actionIds) {
            addButton(mSides, new Action(actionId, "Button"));
        }

        // Not in their order on the screen
        addButton(mTransport, new PlaybackControlsRow.PlayPauseAction(activity));
        addButton(mTransport, new PlaybackControlsRow.SkipPreviousAction(activity));
        addButton(mTransport, new PlaybackControlsRow.SkipNextAction(activity));

        activity.setContentView(root);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private ModernControlBar addBar(LayoutInflater inflater, int dockId) {
        ViewGroup dock = mRow.findViewById(dockId);
        inflater.inflate(R.layout.modern_control_bar, dock);
        return (ModernControlBar) dock.getChildAt(0);
    }

    private void addButton(ModernControlBar bar, Action action) {
        Presenter presenter = mPresenters.getPresenter(action);
        Presenter.ViewHolder holder = presenter.onCreateViewHolder(bar);
        bar.addView(holder.view);
        presenter.onBindViewHolder(holder, action);
    }

    private static int[] all() {
        List<Long> buttons = PlayerButtons.getButtons(PlayerButtons.PLAYER_MODERN);
        int[] result = new int[buttons.size()];

        for (int i = 0; i < result.length; i++) {
            result[i] = PlayerButtons.getActionId(buttons.get(i));
        }

        return result;
    }

    private View button(int actionId) {
        for (int i = 0; i < mSides.getChildCount(); i++) {
            if (idOf(mSides.getChildAt(i)) == actionId) {
                return mSides.getChildAt(i);
            }
        }

        throw new AssertionError("No button " + actionId);
    }

    private static int idOf(View button) {
        return (Integer) button.getTag(R.id.modern_action_id);
    }

    /**
     * The actions of the bar's buttons as they are on the screen, from the left
     */
    private static List<Integer> fromTheLeft(ModernControlBar bar) {
        List<View> buttons = new ArrayList<>();

        for (int i = 0; i < bar.getChildCount(); i++) {
            buttons.add(bar.getChildAt(i));
        }

        Collections.sort(buttons, (a, b) -> a.getLeft() - b.getLeft());
        List<Integer> result = new ArrayList<>();

        for (View button : buttons) {
            result.add(idOf(button));
        }

        return result;
    }

    private static List<View> focusables(ModernControlBar bar) {
        List<View> result = new ArrayList<>();

        for (int i = 0; i < bar.getChildCount(); i++) {
            result.add(bar.getChildAt(i).findViewById(R.id.button));
        }

        return result;
    }

    /**
     * Left, right and top on the screen of each of the bar's buttons, in the order they were added
     */
    private static List<int[]> bounds(ModernControlBar bar) {
        List<int[]> result = new ArrayList<>();

        for (int i = 0; i < bar.getChildCount(); i++) {
            View button = bar.getChildAt(i);
            int[] location = new int[2];
            button.getLocationOnScreen(location);
            result.add(new int[] {location[0], location[0] + button.getWidth(), location[1]});
        }

        return result;
    }

    private static int x(View view) {
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        return location[0];
    }
}
