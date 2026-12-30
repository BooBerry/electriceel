package com.liskovsoft.smartyoutubetv2.tv.ui.channeluploads;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.VerticalGridView;

import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * Left and Right between the search button and the Videos/Shorts button over a playlist (Classic skin): only the key that points at the
 * other button goes to it, in a right-to-left language too, where the row is mirrored (#294)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ChannelUploadsTitleFocusTest {
    private static final int SEARCH = R.id.channel_uploads_search_orb;
    private static final int KIND = R.id.channel_uploads_kind_orb;
    private static final int COLUMNS = 4;
    private static final int CARD_SIZE = 180;
    private String mLanguage;
    private View mRoot;
    private VerticalGridView mGrid;

    @Test
    public void onlyTheKeyTowardsTheOtherButtonGoesToIt() {
        assertKeys("en", false);
    }

    @Test
    public void onlyTheKeyTowardsTheOtherButtonGoesToItInHebrew() {
        assertKeys("iw", true);
    }

    @Test
    public void onlyTheKeyTowardsTheOtherButtonGoesToItInArabic() {
        assertKeys("ar", true);
    }

    /**
     * The grid gives its selected card to the focus search. Here that card is on the side the key points at, as the other button is.
     */
    @Test
    public void otherButtonComesBeforeTheSelectedCard() {
        for (String language : new String[] {"en", "iw", "ar"}) {
            show(language);
            selectCard(COLUMNS - 1);

            assertKey(SEARCH, "en".equals(language) ? View.FOCUS_RIGHT : View.FOCUS_LEFT, KIND);
        }
    }

    private void assertKeys(String language, boolean isMirrored) {
        show(language);
        assertEquals("The search button is on the right in " + language, isMirrored, x(SEARCH) > x(KIND));

        int towardsKind = isMirrored ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
        int towardsSearch = isMirrored ? View.FOCUS_RIGHT : View.FOCUS_LEFT;

        // The first card is selected, as the playlist opens. No button and no card further on: the focus stays.
        assertKey(SEARCH, towardsKind, KIND);
        assertKey(SEARCH, towardsSearch, SEARCH);
        assertKey(KIND, towardsSearch, SEARCH);
        assertKey(KIND, towardsKind, KIND);
    }

    /**
     * As the framework does (see ViewRootImpl.performFocusNavigation)
     */
    private void assertKey(int from, int direction, int expected) {
        View focused = mRoot.findViewById(from);
        // The buttons don't take the focus in the touch mode
        focused.requestFocusFromTouch();
        assertTrue("The button takes the focus", focused.isFocused());

        View next = focused.focusSearch(direction);

        if (next != null && next != focused) {
            next.requestFocus(direction);
        }

        String key = direction == View.FOCUS_LEFT ? "Left" : "Right";
        assertTrue(key + " on the " + name(from) + " button goes to the " + name(expected) + " button in " + mLanguage,
                mRoot.findViewById(expected).isFocused());
    }

    private void show(String language) {
        mLanguage = language;
        RuntimeEnvironment.setQualifiers("en".equals(language) ? "+en-ldltr" : "+" + language + "-ldrtl");
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.App_Theme_Leanback_Browse);
        FrameLayout parent = new FrameLayout(activity);
        activity.setContentView(parent);
        LayoutInflater inflater = LayoutInflater.from(activity).cloneInContext(activity);
        inflater.setFactory2(new GridFactory());
        mRoot = inflater.inflate(R.layout.fragment_channel_uploads, parent, false);
        // A playlist with the toggle (see ChannelUploadsFragment.updateKindOrb)
        mRoot.findViewById(KIND).setVisibility(View.VISIBLE);
        parent.addView(mRoot);
        idle();
        selectCard(0);
    }

    private void selectCard(int position) {
        mGrid.setSelectedPosition(position);
        idle();
        assertEquals(position, mGrid.getSelectedPosition());
        assertTrue("The card is laid out", mGrid.findViewHolderForAdapterPosition(position) != null);
    }

    private int x(int button) {
        int[] location = new int[2];
        mRoot.findViewById(button).getLocationInWindow(location);

        return location[0];
    }

    private static String name(int button) {
        return button == SEARCH ? "search" : "Videos/Shorts";
    }

    private static void idle() {
        // The animations too
        shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.SECONDS);
    }

    /**
     * In place of ChannelUploadsFragment, which needs the presenters of the app: its views, with a row of cards (see GridFragment)
     */
    private final class GridFactory implements LayoutInflater.Factory2 {
        @Nullable
        @Override
        public View onCreateView(@Nullable View parent, @NonNull String name, @NonNull Context context, @NonNull AttributeSet attrs) {
            if (!"fragment".equals(name)) {
                return null;
            }

            LayoutInflater inflater = LayoutInflater.from(context);
            View fragment = inflater.inflate(R.layout.fragment_grid, (ViewGroup) parent, false);
            ViewGroup gridDock = fragment.findViewById(R.id.browse_grid_dock);
            mGrid = (VerticalGridView) inflater.inflate(R.layout.lb_vertical_grid, gridDock, false);
            ArrayObjectAdapter cards = new ArrayObjectAdapter(new CardPresenter());

            for (int i = 0; i < COLUMNS; i++) {
                cards.add("card " + i);
            }

            mGrid.setNumColumns(COLUMNS);
            mGrid.setAdapter(new ItemBridgeAdapter(cards));
            gridDock.addView(mGrid);

            return fragment;
        }

        @Nullable
        @Override
        public View onCreateView(@NonNull String name, @NonNull Context context, @NonNull AttributeSet attrs) {
            return null;
        }
    }

    private static final class CardPresenter extends Presenter {
        @Override
        public ViewHolder onCreateViewHolder(ViewGroup parent) {
            View card = new View(parent.getContext());
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setLayoutParams(new ViewGroup.LayoutParams(CARD_SIZE, CARD_SIZE));
            return new ViewHolder(card);
        }

        @Override
        public void onBindViewHolder(ViewHolder viewHolder, Object item) {
            // NOP
        }

        @Override
        public void onUnbindViewHolder(ViewHolder viewHolder) {
            // NOP
        }
    }
}
