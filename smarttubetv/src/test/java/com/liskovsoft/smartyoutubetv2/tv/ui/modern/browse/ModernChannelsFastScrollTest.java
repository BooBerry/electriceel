package com.liskovsoft.smartyoutubetv2.tv.ui.modern.browse;

import static android.os.Looper.getMainLooper;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.view.ContextThemeWrapper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.SinglePresenterSelector;
import androidx.leanback.widget.VerticalGridView;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.interfaces.VideoGroupPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Fast scrolling through many channels: Page or Channel Up/Down moves a page, Up or Down held moves faster the longer it's held
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernChannelsFastScrollTest {
    private static final int CHANNELS = 300;
    /**
     * Repeats of a held key far enough apart for the list to settle, closer than a new hold.
     */
    private static final long REPEAT_MS = 500;

    private final List<Video> mChannels = new ArrayList<>();
    private final List<Video> mLoaded = new ArrayList<>();
    private final List<Video> mClicked = new ArrayList<>();
    private ModernChannelsView mView;
    private VerticalGridView mList;
    private int mFirst;

    @Test
    public void pageDown_aPageOfRows_focused() {
        open(false);
        int page = page();
        assertTrue("more than a row: " + page, page > 1);

        pressAndRelease(KeyEvent.KEYCODE_PAGE_DOWN);

        assertSelected(page);
    }

    @Test
    public void channelDown_likePageDown() {
        open(false);

        pressAndRelease(KeyEvent.KEYCODE_CHANNEL_DOWN);

        assertSelected(page());
    }

    @Test
    public void pageAndChannelUp_backAPageEach() {
        open(false);
        int page = page();
        for (int i = 0; i < 3; i++) {
            pressAndRelease(KeyEvent.KEYCODE_PAGE_DOWN);
        }
        assertSelected(page * 3);

        pressAndRelease(KeyEvent.KEYCODE_PAGE_UP);
        assertSelected(page * 2);

        pressAndRelease(KeyEvent.KEYCODE_CHANNEL_UP);
        assertSelected(page);
    }

    @Test
    public void pages_stopAtTheEnds() {
        open(false);

        pressAndRelease(KeyEvent.KEYCODE_PAGE_UP);
        assertSelected(0);

        for (int i = 0; i < CHANNELS / page() + 2; i++) {
            pressAndRelease(KeyEvent.KEYCODE_CHANNEL_DOWN);
        }
        assertSelected(CHANNELS - 1);
    }

    @Test
    public void withTheFilter_pageUpReachesIt_likeUp() {
        open(true);
        assertEquals("the first channel, under the filter", 1, mFirst);
        pressAndRelease(KeyEvent.KEYCODE_PAGE_DOWN);
        assertSelected(1 + page());

        pressAndRelease(KeyEvent.KEYCODE_PAGE_UP);
        pressAndRelease(KeyEvent.KEYCODE_PAGE_UP);

        assertSelected(0);
    }

    @Test
    public void pages_loadOnlyTheChannelLandedOn() {
        open(false);
        int page = page();

        pressAndRelease(KeyEvent.KEYCODE_PAGE_DOWN);
        pressAndRelease(KeyEvent.KEYCODE_PAGE_DOWN);
        assertEquals("nothing yet", Collections.emptyList(), mLoaded);

        shadowOf(getMainLooper()).idleFor(Duration.ofMillis(300));

        assertEquals(Collections.singletonList(mChannels.get(page * 2)), mLoaded);
    }

    @Test
    public void downHeld_aRowAtATime_then2_oneMoreEveryHalfSecond_upTo8() {
        open(false);
        long down = 100_000;

        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down, 0); // a row
        assertSelected(1);
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down + 500, 1); // a row
        assertSelected(2);
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down + 950, 2); // a row
        assertSelected(3);
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down + 1_000, 3);
        assertSelected(5);
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down + 1_499, 4);
        assertSelected(7);
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down + 1_500, 5);
        assertSelected(10);
        int[] expected = {14, 19, 25, 32, 40, 48, 56}; // 2 s .. 5 s
        for (int i = 0; i < expected.length; i++) {
            hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down + 2_000 + i * 500L, 6 + i);
            assertSelected(expected[i]);
        }
    }

    @Test
    public void upHeld_jumpsBack() {
        open(false);
        select(100);
        long down = 100_000;

        holdFor(KeyEvent.KEYCODE_DPAD_UP, down, 500); // a row each
        assertSelected(98);

        hold(KeyEvent.KEYCODE_DPAD_UP, down, down + 1_000, 2);
        assertSelected(96);
        hold(KeyEvent.KEYCODE_DPAD_UP, down, down + 1_500, 3);
        assertSelected(93);
        hold(KeyEvent.KEYCODE_DPAD_UP, down, down + 2_000, 4);
        assertSelected(89);
    }

    @Test
    public void held_fastAllTheWay_stopsAtTheEnd() {
        open(false);
        select(CHANNELS - 5);
        long down = 100_000;

        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down, 0);
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down + 500, 1);
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down + 1_000, 2);
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down + 1_500, 3);

        assertSelected(CHANNELS - 1);
    }

    /**
     * HDMI-CEC remotes: every repeat has its own down time
     */
    @Test
    public void cecRepeats_heldTimedFromTheFirst() {
        open(false);
        long down = 100_000;

        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down, 0);
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down + 450, down + 450, 1);
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down + 900, down + 900, 2);
        assertSelected(3);

        hold(KeyEvent.KEYCODE_DPAD_DOWN, down + 1_350, down + 1_350, 3);

        assertSelected(5);
    }

    @Test
    public void lettingGo_startsOver() {
        open(false);
        long down = 100_000;
        holdFor(KeyEvent.KEYCODE_DPAD_DOWN, down, 1_000);
        assertSelected(4);
        key(new KeyEvent(down, down + 1_010, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN, 0));

        hold(KeyEvent.KEYCODE_DPAD_DOWN, down + 1_100, down + 1_100, 0);

        assertSelected(5);
    }

    @Test
    public void aLongGapBetweenRepeats_startsOver() {
        open(false);
        long down = 100_000;

        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down, 0);
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down + 650, 1);
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down + 1_400, 2); // 750 ms after the last one
        hold(KeyEvent.KEYCODE_DPAD_DOWN, down, down + 2_000, 3);

        assertSelected(4);
    }

    @Test
    public void otherKeys_theListsOwn() {
        open(false);
        long down = 100_000;
        holdFor(KeyEvent.KEYCODE_DPAD_RIGHT, down, 3_000);
        assertEquals(0, mList.getSelectedPosition());

        pressAndRelease(KeyEvent.KEYCODE_DPAD_CENTER);

        assertEquals("OK opens the channel", Collections.singletonList(mChannels.get(0)), mClicked);
    }

    private void open(boolean filter) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        MainUIData.instance(activity).setChannelsFilterEnabled(filter);
        VideoGroupPresenter presenter = (VideoGroupPresenter) Proxy.newProxyInstance(VideoGroupPresenter.class.getClassLoader(),
                new Class<?>[] {VideoGroupPresenter.class}, (proxy, method, args) -> {
                    if (method.getName().equals("onVideoItemSelected")) {
                        mLoaded.add((Video) args[0]);
                    } else if (method.getName().equals("onVideoItemClicked")) {
                        mClicked.add((Video) args[0]);
                    }
                    return method.getReturnType() == boolean.class ? false : null;
                });
        mView = new ModernChannelsView(new ContextThemeWrapper(activity, R.style.Theme_Modern), "Channels", presenter,
                new SinglePresenterSelector(new EmptyPresenter()));
        activity.setContentView(mView);

        for (int i = 0; i < CHANNELS; i++) {
            Video channel = new Video();
            channel.channelId = "channel" + i;
            channel.title = "Channel " + i;
            mChannels.add(channel);
        }

        mView.update(VideoGroup.from(new ArrayList<>(mChannels), null, 0));
        idle();
        mList = findList(mView);
        assertTrue(mView.focusContent());
        idle();
        mFirst = filter ? 1 : 0;
        assertEquals(mFirst, mList.getSelectedPosition());
        shadowOf(getMainLooper()).idleFor(Duration.ofSeconds(1));
        mLoaded.clear();
        if (filter) {
            // The channels shift by the filter row
            mChannels.add(0, null);
        }
    }

    /**
     * The rows that fit in the list
     */
    private int page() {
        View row = mList.getChildAt(0);
        return mList.getHeight() / row.getHeight();
    }

    private void select(int position) {
        mList.setSelectedPosition(position);
        idle();
        assertSelected(position);
    }

    private void pressAndRelease(int keyCode) {
        long now = 100_000;
        key(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        key(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
        idle();
    }

    /**
     * A key down held since {@code down}, then the list settles
     */
    private void hold(int keyCode, long down, long time, int repeat) {
        key(new KeyEvent(down, time, KeyEvent.ACTION_DOWN, keyCode, repeat));
        shadowOf(getMainLooper()).idleFor(Duration.ofSeconds(1));
    }

    /**
     * An arrow the views don't take moves the focus, as the system does (ViewRootImpl)
     */
    private void key(KeyEvent event) {
        if (mView.dispatchKeyEvent(event) || event.getAction() != KeyEvent.ACTION_DOWN) {
            return;
        }

        int direction = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP
                : event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN
                : event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT
                : event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT : 0;
        View focused = mView.findFocus();

        if (direction != 0 && focused != null) {
            View next = focused.focusSearch(direction);
            if (next != null && next != focused) {
                next.requestFocus(direction);
            }
        }
    }

    /**
     * Repeats every {@link #REPEAT_MS} from {@code down}, the last {@code ms} after it, each settled
     */
    private void holdFor(int keyCode, long down, long ms) {
        int repeat = 0;
        for (long time = down; time <= down + ms; time += REPEAT_MS) {
            hold(keyCode, down, time, repeat++);
        }
    }

    private void idle() {
        shadowOf(getMainLooper()).idleFor(Duration.ofMillis(50));
    }

    private void assertSelected(int position) {
        assertEquals("selected", position, mList.getSelectedPosition());
        View focused = mList.getFocusedChild();
        assertTrue("focused", focused != null && focused.hasFocus());
        assertEquals("the focus on it", position, mList.getChildAdapterPosition(focused));
    }

    private static VerticalGridView findList(View view) {
        if (view instanceof VerticalGridView && ((VerticalGridView) view).getAdapter() != null
                && ((VerticalGridView) view).getAdapter().getItemCount() >= CHANNELS) {
            return (VerticalGridView) view;
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                VerticalGridView found = findList(((ViewGroup) view).getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static final class EmptyPresenter extends Presenter {
        @Override
        public ViewHolder onCreateViewHolder(ViewGroup parent) {
            return new ViewHolder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(ViewHolder viewHolder, Object item) {
        }

        @Override
        public void onUnbindViewHolder(ViewHolder viewHolder) {
        }
    }
}
