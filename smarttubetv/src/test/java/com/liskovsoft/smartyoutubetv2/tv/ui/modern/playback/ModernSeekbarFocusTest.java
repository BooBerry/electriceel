package com.liskovsoft.smartyoutubetv2.tv.ui.modern.playback;

import static org.junit.Assert.assertTrue;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.KeyEvent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentHostCallback;
import androidx.leanback.app.PlaybackSupportFragment;

import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Field;
import java.time.Duration;

/**
 * Where the modern player's controls open: on play/pause, or on the progress bar with Seek options > Controls open on the seekbar.
 * The fragment as far as showing them goes: its view and context, no player.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernSeekbarFocusTest {
    private ModernPlaybackFragment mFragment;
    private View mPlayPause;
    private View mProgress;
    /**
     * As a control button: the item view the presenter tags (see ModernControlButtonPresenterSelector) isn't focusable, its button is
     */
    private FrameLayout mSubtitlesItem;
    private View mSubtitles;
    private FrameLayout mRoot;
    private static final int SUBTITLES_ID = 42;

    @Before
    public void setUp() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(activity);
        mPlayPause = focusable(activity);
        mPlayPause.setTag(R.id.modern_play_pause, true);
        mProgress = focusable(activity);
        mProgress.setId(R.id.playback_progress);
        mSubtitlesItem = item(activity);
        mSubtitles = mSubtitlesItem.getChildAt(0);
        root.addView(mPlayPause);
        root.addView(mProgress);
        root.addView(mSubtitlesItem);
        mRoot = root;
        activity.setContentView(root);

        mFragment = new ModernPlaybackFragment();
        set(Fragment.class, "mView", root);
        set(Fragment.class, "mHost", new FragmentHostCallback<Object>(activity, new Handler(Looper.getMainLooper()), 0) {
            @Override
            public Object onGetHost() {
                return null;
            }
        });
        for (String animator : new String[] {"mBgFadeInAnimator", "mBgFadeOutAnimator", "mControlRowFadeInAnimator",
                "mControlRowFadeOutAnimator", "mOtherRowFadeInAnimator", "mOtherRowFadeOutAnimator"}) {
            set(PlaybackSupportFragment.class, animator, ValueAnimator.ofFloat(0, 1));
        }
        hidden(true);
        // As onViewCreated
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((ViewTreeObserver.OnGlobalFocusChangeListener) get("mFocusChanged"));
    }

    @After
    public void tearDown() throws Exception {
        setStatic("sLastControlId", get("NO_ID"));
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_PLAY_PAUSE);
    }

    /**
     * Nothing focused by the user yet: play/pause
     */
    @Test
    public void lastFocused_playPauseAtFirst() {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        mProgress.requestFocus();

        show();

        assertTrue(mPlayPause.isFocused());
    }

    @Test
    public void lastFocused_theButtonTheUserMovedTo() throws Exception {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        userMovesTo(mSubtitles);
        hidden(true);
        mProgress.requestFocus(); // given back to it as they faded out

        show();
        mProgress.requestFocus(); // the presenter's own move, taken back
        idle();

        assertTrue(mSubtitles.isFocused());
    }

    @Test
    public void lastFocused_theProgressBar() throws Exception {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        userMovesTo(mProgress);
        hidden(true);
        mPlayPause.requestFocus();

        show();

        assertTrue(mProgress.isFocused());
    }

    /**
     * A move of the presenter's, not after an arrow key, isn't the user's
     */
    @Test
    public void lastFocused_notAMoveOfThePresenters() throws Exception {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        hidden(false);
        mSubtitles.requestFocus();
        hidden(true);

        show();

        assertTrue(mPlayPause.isFocused());
    }

    /**
     * The button is gone (e.g. its row made again): play/pause
     */
    @Test
    public void lastFocused_goneIsPlayPause() throws Exception {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        userMovesTo(mSubtitles);
        hidden(true);
        mRoot.removeView(mSubtitlesItem);

        show();

        assertTrue(mPlayPause.isFocused());
    }

    /**
     * Its row made again: the button of the same action
     */
    @Test
    public void lastFocused_theSameButtonInARowMadeAgain() throws Exception {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        userMovesTo(mSubtitles);
        hidden(true);
        mRoot.removeView(mSubtitlesItem);
        FrameLayout again = item(mRoot.getContext());
        mRoot.addView(again);

        show();

        assertTrue(again.getChildAt(0).isFocused());
    }

    /**
     * A button added before it (e.g. audio only): the row binds its views by position, so its view is another action's now
     */
    @Test
    public void lastFocused_itsViewIsAnotherActionsNow() throws Exception {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        userMovesTo(mSubtitles);
        hidden(true);
        mSubtitlesItem.setTag(R.id.modern_action_id, SUBTITLES_ID + 1);
        FrameLayout moved = item(mRoot.getContext());
        mRoot.addView(moved);

        show();

        assertTrue(moved.getChildAt(0).isFocused());
    }

    /**
     * The player closed and opened again (a new fragment): still the button
     */
    @Test
    public void lastFocused_thePlayerOpenedAgain() throws Exception {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        userMovesTo(mSubtitles);
        hidden(true);
        set(ModernPlaybackFragment.class, "mLastControl", null);
        mPlayPause.requestFocus();

        show();

        assertTrue(mSubtitles.isFocused());
    }

    /**
     * The bar's own move to its default button (play/pause) once its row is bound, after the controls appeared: taken back
     */
    @Test
    public void lastFocused_theBarsMoveToPlayPauseTakenBack() throws Exception {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        userMovesTo(mSubtitles);
        hidden(true);

        show();
        mPlayPause.requestFocus(); // the bar's
        idle();

        assertTrue(mSubtitles.isFocused());
    }

    /**
     * The player opened again, its row bound after the controls appeared: the button once it's there
     */
    @Test
    public void lastFocused_theRowBoundLate() throws Exception {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        userMovesTo(mSubtitles);
        hidden(true);
        set(ModernPlaybackFragment.class, "mLastControl", null);
        mRoot.removeView(mSubtitlesItem);

        show();
        assertTrue(mPlayPause.isFocused());

        FrameLayout bound = item(mRoot.getContext());
        mRoot.addView(bound);
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(100));

        assertTrue(bound.getChildAt(0).isFocused());
    }

    /**
     * A key pressed: the user's, not taken back
     */
    @Test
    public void lastFocused_aKeyAfterShowIsTheUsers() throws Exception {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        userMovesTo(mSubtitles);
        hidden(true);

        show();
        mFragment.dispatchNavigationKey(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT));
        mPlayPause.requestFocus();
        idle();

        assertTrue(mPlayPause.isFocused());
    }

    /**
     * The row bound late while OK is held, pressed before the retry: play/pause keeps the focus through the release
     */
    @Test
    public void lastFocused_theRowBoundLateDuringAPress() throws Exception {
        tweaks().setControlsFocus(PlayerTweaksData.CONTROLS_FOCUS_LAST);
        userMovesTo(mSubtitles);
        hidden(true);
        set(ModernPlaybackFragment.class, "mLastControl", null);
        mRoot.removeView(mSubtitlesItem);

        show();
        assertTrue(mPlayPause.isFocused());

        mFragment.dispatchNavigationKey(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
        mPlayPause.setPressed(true);
        mRoot.addView(item(mRoot.getContext()));
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(100));
        assertTrue(mPlayPause.isFocused());

        mPlayPause.setPressed(false);
        mFragment.settleFocusPlayPause();
        idle();

        assertTrue(mPlayPause.isFocused());
    }

    private static FrameLayout item(android.content.Context context) {
        FrameLayout item = new FrameLayout(context);
        item.setTag(R.id.modern_play_pause, false);
        item.setTag(R.id.modern_action_id, SUBTITLES_ID);
        item.setLayoutParams(new FrameLayout.LayoutParams(100, 100));
        View button = new View(context);
        button.setFocusable(true);
        button.setLayoutParams(new FrameLayout.LayoutParams(100, 100));
        item.addView(button);
        return item;
    }

    private void userMovesTo(View control) throws Exception {
        hidden(false);
        mFragment.dispatchNavigationKey(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        control.requestFocus();
    }

    @Test
    public void byDefault_onPlayPause() {
        mProgress.requestFocus(); // given back to it as they faded out

        show();

        assertTrue(mPlayPause.isFocused());
    }

    /**
     * The base row presenter's own move to the progress bar, as they appear, is taken back
     */
    @Test
    public void byDefault_thePresentersMoveTakenBack() {
        mPlayPause.requestFocus();

        show();
        mProgress.requestFocus();
        idle();

        assertTrue(mPlayPause.isFocused());
    }

    @Test
    public void withTheSetting_onTheProgressBar() {
        tweaks().setSeekbarFocusEnabled(true);
        mPlayPause.requestFocus();

        show();

        assertTrue(mProgress.isFocused());
    }

    /**
     * After the key that showed them has been handled, as play/pause
     */
    @Test
    public void withTheSetting_afterTheKey() {
        tweaks().setSeekbarFocusEnabled(true);

        mFragment.showControlsOverlay(false);
        mPlayPause.requestFocus(); // the key, handled after
        idle();

        assertTrue(mProgress.isFocused());
    }

    /**
     * Nor is it taken back from there
     */
    @Test
    public void withTheSetting_staysThere() {
        tweaks().setSeekbarFocusEnabled(true);
        mPlayPause.requestFocus();

        show();
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(1_500));

        assertTrue(mProgress.isFocused());
    }

    @Test
    public void withTheSetting_shownAlready_theFocusStays() throws Exception {
        tweaks().setSeekbarFocusEnabled(true);
        hidden(false);
        mPlayPause.requestFocus();

        show();

        assertTrue(mPlayPause.isFocused());
    }

    @Test
    public void withTheSetting_notShorts() throws Exception {
        tweaks().setSeekbarFocusEnabled(true);
        set(ModernPlaybackFragment.class, "mIsShortsMode", true);
        mPlayPause.requestFocus();

        show();

        assertTrue(mPlayPause.isFocused());
    }

    private void show() {
        mFragment.showControlsOverlay(false);
        idle();
    }

    private static void idle() {
        ShadowLooper.shadowMainLooper().idle();
    }

    private void hidden(boolean hidden) throws Exception {
        set(PlaybackSupportFragment.class, "mControlVisible", !hidden);
    }

    private static View focusable(Activity activity) {
        View view = new View(activity);
        view.setFocusable(true);
        view.setLayoutParams(new FrameLayout.LayoutParams(100, 100));
        return view;
    }

    private void set(Class<?> owner, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(mFragment, value);
    }

    private static void setStatic(String name, Object value) throws Exception {
        Field field = ModernPlaybackFragment.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }

    private Object get(String name) throws Exception {
        Field field = ModernPlaybackFragment.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(mFragment);
    }

    private PlayerTweaksData tweaks() {
        return PlayerTweaksData.instance(mFragment.getContext());
    }
}
