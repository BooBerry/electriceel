package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.browse.RailModel;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * A mouse over the rail: collapsed, only its icons take the clicks, past them the content under it does (#154)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernNavRailTest {
    private static final int HOME = MediaGroup.TYPE_HOME;
    private static final int SUBSCRIPTIONS = MediaGroup.TYPE_SUBSCRIPTIONS;
    private static final int HISTORY = MediaGroup.TYPE_HISTORY;

    private FrameLayout mRoot;
    private ModernNavRail mRail;
    private final List<String> mClicks = new ArrayList<>();

    private static class Listener implements ModernNavRail.Listener {
        private final List<String> mClicks;

        Listener(List<String> clicks) {
            mClicks = clicks;
        }

        @Override
        public void onSectionFocused(int sectionId) {
        }

        @Override
        public void onSectionClicked(int sectionId) {
            mClicks.add("section" + sectionId);
        }

        @Override
        public void onSectionLongPressed(int sectionId) {
        }

        @Override
        public void onAccountClicked() {
            mClicks.add("account");
        }

        @Override
        public void onAccountLongClicked() {
        }

        @Override
        public void onExpandChanged(float fraction) {
        }
    }

    /**
     * The content under the rail, as in ModernBrowseFragment: the rail is added last, on top
     */
    private void show(boolean rtl, int... sectionIds) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        // The theme of the screens the rail is on (see ModernBrowseActivity): its label and its pill take their colors from it
        activity.setTheme(R.style.Theme_Modern);
        mRoot = new FrameLayout(activity);
        mRoot.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

        View content = new View(activity);
        content.setOnClickListener(v -> mClicks.add("content"));
        content.setOnGenericMotionListener((v, event) -> {
            mClicks.add("content scroll");
            return true;
        });
        mRoot.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mRail = new ModernNavRail(activity);
        mRail.setListener(new Listener(mClicks));
        RailModel model = new RailModel();
        for (int id : sectionIds) {
            model.add(-1, new BrowseSection(id, "Section " + id, BrowseSection.TYPE_GRID, 0));
        }
        mRail.setModel(model);
        mRail.setSelectedSection(sectionIds[0]);
        mRoot.addView(mRail);

        activity.setContentView(mRoot);
        idle();
    }

    private void show(int... sectionIds) {
        show(false, sectionIds);
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private int dp(float value) {
        return Math.round(value * mRoot.getResources().getDisplayMetrics().density);
    }

    /**
     * The strip of the icons: the edge of the screen to the end of a collapsed item
     */
    private int stripWidth() {
        return mRoot.getResources().getDimensionPixelSize(R.dimen.modern_rail_item_x)
                + mRoot.getResources().getDimensionPixelSize(R.dimen.modern_rail_item_width_collapsed);
    }

    /**
     * The x a given distance from the start of the screen (the right in a right-to-left language)
     */
    private int fromStart(int distance) {
        return mRoot.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? mRoot.getWidth() - 1 - distance : distance;
    }

    /**
     * The vertical center of a section's row, in the root, with the shift of the collapsed list
     */
    private int rowCenterY(int sectionId) {
        ArrayList<View> labels = new ArrayList<>();
        mRail.findViewsWithText(labels, "Section " + sectionId, View.FIND_VIEWS_WITH_TEXT);
        View item = (View) labels.get(0).getParent();
        int[] itemLocation = new int[2];
        int[] rootLocation = new int[2];
        item.getLocationInWindow(itemLocation);
        mRoot.getLocationInWindow(rootLocation);
        return itemLocation[1] - rootLocation[1] + item.getHeight() / 2;
    }

    private static MotionEvent mouseEvent(long downTime, int action, float x, float y, int buttonState, float vScroll) {
        MotionEvent.PointerProperties properties = new MotionEvent.PointerProperties();
        properties.id = 0;
        properties.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.x = x;
        coords.y = y;
        coords.setAxisValue(MotionEvent.AXIS_VSCROLL, vScroll);

        return MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, 1, new MotionEvent.PointerProperties[] {properties},
                new MotionEvent.PointerCoords[] {coords}, 0, buttonState, 1, 1, 0, 0, InputDevice.SOURCE_MOUSE, 0);
    }

    private void click(int x, int y) {
        long downTime = SystemClock.uptimeMillis();
        mRoot.dispatchTouchEvent(mouseEvent(downTime, MotionEvent.ACTION_DOWN, x, y, MotionEvent.BUTTON_PRIMARY, 0));
        mRoot.dispatchTouchEvent(mouseEvent(downTime, MotionEvent.ACTION_UP, x, y, 0, 0));
        idle();
    }

    private void wheelDown(int x, int y) {
        mRoot.dispatchGenericMotionEvent(mouseEvent(SystemClock.uptimeMillis(), MotionEvent.ACTION_SCROLL, x, y, 0, -1));
        idle();
    }

    @Test
    public void collapsed_clickPastTheIcons_reachesTheContent() {
        show(HOME, SUBSCRIPTIONS, HISTORY);

        // Where the label of the row would be (and the start of a settings category or a tile under it)
        click(fromStart(stripWidth() + dp(30)), rowCenterY(HISTORY));
        // The end of the rail, still over its list
        click(fromStart(mRail.getWidth() - dp(2)), rowCenterY(SUBSCRIPTIONS));

        assertEquals(Arrays.asList("content", "content"), mClicks);
    }

    @Test
    public void collapsed_clickBetweenAndBelowTheRows_reachesTheContent() {
        show(HOME, SUBSCRIPTIONS, HISTORY);
        int rowHeight = mRoot.getResources().getDimensionPixelSize(R.dimen.modern_rail_item_height);

        // Below the last row: the list of the rail, no row
        click(fromStart(stripWidth() + dp(30)), rowCenterY(HISTORY) + rowHeight * 2);

        assertEquals(Arrays.asList("content"), mClicks);
    }

    @Test
    public void collapsed_clickOverTheAccountRow_reachesTheContent() {
        show(HOME, SUBSCRIPTIONS, HISTORY);
        int accountCenterY = mRoot.getResources().getDimensionPixelSize(R.dimen.modern_rail_account_y)
                + mRoot.getResources().getDimensionPixelSize(R.dimen.modern_rail_item_height) / 2;

        // The mic of the top bar is there
        click(fromStart(mRoot.getResources().getDimensionPixelSize(R.dimen.modern_content_left) + dp(10)), accountCenterY);

        assertEquals(Arrays.asList("content"), mClicks);
    }

    @Test
    public void collapsed_clickOnAnIcon_opensItsSection() {
        show(HOME, SUBSCRIPTIONS, HISTORY);

        click(fromStart(stripWidth() / 2), rowCenterY(HISTORY));
        // The last pixel of the strip
        click(fromStart(stripWidth() - 1), rowCenterY(SUBSCRIPTIONS));

        assertEquals(Arrays.asList("section" + HISTORY, "section" + SUBSCRIPTIONS), mClicks);
    }

    @Test
    public void collapsed_rightToLeft_mirrored() {
        show(true, HOME, SUBSCRIPTIONS, HISTORY);
        assertTrue("The rail at the right", mRail.getLeft() > 0);

        click(fromStart(stripWidth() + dp(30)), rowCenterY(HISTORY));
        click(fromStart(stripWidth() / 2), rowCenterY(HISTORY));

        assertEquals(Arrays.asList("content", "section" + HISTORY), mClicks);
    }

    @Test
    public void expanded_clickOnALabel_staysInTheRail() {
        show(HOME, SUBSCRIPTIONS, HISTORY);
        assertTrue(mRail.focusSelected());
        idle();
        assertTrue(mRail.isExpanded());

        // The focused row, on its label: the rail is shown there
        click(fromStart(stripWidth() + dp(30)), rowCenterY(HOME));

        assertEquals(Arrays.asList("section" + HOME), mClicks);
    }

    /**
     * Expanded, the icons move up, unless they're kept in place (setting): where they are collapsed
     */
    @Test
    public void expanded_iconsMoveUp_orStay() {
        show(HOME, SUBSCRIPTIONS, HISTORY);
        int collapsedY = rowCenterY(HOME);
        int accountY = mRail.getChildAt(1).getTop();

        for (boolean isKept : new boolean[] {true, false}) {
            mRail.setIconsKept(isKept);
            idle();
            assertEquals(collapsedY, rowCenterY(HOME));

            assertTrue(mRail.focusSelected());
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
            assertTrue(mRail.isExpanded());
            assertEquals(isKept, rowCenterY(HOME) == collapsedY);
            assertTrue(rowCenterY(HOME) <= collapsedY);
            assertEquals(accountY, mRail.getChildAt(1).getTop());

            mRail.findFocus().clearFocus();
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));

            if (mRail.isExpanded()) { // the focus came back to it: nothing else takes it here
                mRail.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                mRail.findFocus().clearFocus();
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
            }
        }
    }

    @Test
    public void collapsed_wheelPastTheIcons_scrollsTheContent() {
        // More sections than fit: the list of the rail can scroll
        show(HOME, SUBSCRIPTIONS, HISTORY, 1001, 1002, 1003, 1004, 1005, 1006, 1007, 1008, 1009, 1010, 1011, 1012, 1013, 1014, 1015);

        wheelDown(fromStart(stripWidth() + dp(30)), rowCenterY(HISTORY));

        assertEquals(Arrays.asList("content scroll"), mClicks);
    }
}
