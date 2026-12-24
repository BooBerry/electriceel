package com.liskovsoft.smartyoutubetv2.tv.ui.modern.browse;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.SinglePresenterSelector;
import androidx.leanback.widget.VerticalGridView;
import androidx.recyclerview.widget.RecyclerView;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.interfaces.VideoGroupPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.BlockedChannelData;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.adapter.VideoGroupObjectAdapter;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * A shelf that loses its last video while the user is in the rows (e.g. AiSList finds it late, see AiSListLookups) goes: the shelf that
 * has the focus then is the one with the bigger tiles, whichever went
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernRowsViewTest {
    private static final String BLOCKED = "Blocked";
    private Activity mActivity;
    private ModernRowsView mRows;
    private VerticalGridView mShelves;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mActivity.setTheme(R.style.Theme_Modern);
        GlobalPreferences.instance(mActivity);
        mRows = new ModernRowsView(mActivity, new NoPresenter(), new SinglePresenterSelector(new CardPresenter()));
        mShelves = (VerticalGridView) mRows.getChildAt(0);
        mActivity.setContentView(mRows);
    }

    @Test
    public void shelfThatTakesThePlaceOfTheFocusedOneIsTheBigOne() {
        show(1, "One", BLOCKED, "Two", "Three");

        hideBlocked();

        assertEquals(1, mRows.getPosition());
        assertBigShelf(1, 3);
    }

    @Test
    public void focusedShelfStaysTheBigOneWhenOneBeforeItGoes() {
        show(2, BLOCKED, "One", "Two", "Three");

        hideBlocked();

        assertEquals(1, mRows.getPosition());
        assertBigShelf(1, 3);

        // The one that took its position before
        mShelves.setSelectedPosition(2);
        idle();
        assertBigShelf(2, 3);
    }

    @Test
    public void shelfBeforeTheLastOneIsTheBigOneWhenThatGoes() {
        show(2, "One", "Two", BLOCKED);

        hideBlocked();

        assertEquals(1, mRows.getPosition());
        assertBigShelf(1, 2);
    }

    @Test
    public void shelfThatHasTheFocusIsTheBigOneWhenSeveralGo() {
        show(2, "One", BLOCKED, BLOCKED, "Two", "Three", "Four");

        hideBlocked();

        assertBigShelf(mRows.getPosition(), 4);
        assertTrue(mShelves.findViewHolderForAdapterPosition(mRows.getPosition()).itemView.hasFocus());
    }

    /**
     * A shelf of videos of each of the channels, the focus on the one at the position
     */
    private void show(int focused, String... authors) {
        BrowseSection home = new BrowseSection(MediaGroup.TYPE_HOME, "Home", BrowseSection.TYPE_ROW, 0);

        for (int i = 0; i < authors.length; i++) {
            VideoGroup group = VideoGroup.from(home);
            group.setTitle(authors[i]);

            for (int j = 0; j < 3; j++) {
                Video video = new Video();
                video.videoId = "v" + i + j;
                video.title = "Video " + i + j;
                video.author = authors[i];
                group.add(video);
            }

            mRows.update(group);
        }

        idle();
        mRows.focusContent();
        mRows.setPosition(focused);
        idle();
        assertBigShelf(focused, authors.length);
    }

    private void hideBlocked() {
        BlockedChannelData blocked = BlockedChannelData.instance(mActivity);
        blocked.addChannel(null, BLOCKED);

        try {
            VideoGroupObjectAdapter.refilterAll(null);
        } finally {
            blocked.clear();
        }

        idle();
    }

    private static void idle() {
        // The animations too
        shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.SECONDS);
    }

    private void assertBigShelf(int position, int count) {
        assertEquals(count, mShelves.getAdapter().getItemCount());
        int bigHeight = getHeight(position);

        for (int i = 0; i < count; i++) {
            if (i != position && mShelves.findViewHolderForAdapterPosition(i) != null) {
                assertNotEquals("Shelf " + i, bigHeight, getHeight(i));
            }
        }

        // Of the two sizes, the bigger
        int other = position > 0 ? position - 1 : position + 1;
        assertEquals(bigHeight, Math.max(bigHeight, getHeight(other)));
    }

    private int getHeight(int position) {
        RecyclerView.ViewHolder shelf = mShelves.findViewHolderForAdapterPosition(position);
        View items = shelf != null ? shelf.itemView.findViewById(R.id.modern_shelf_items) : null;

        return items != null ? items.getLayoutParams().height : -1;
    }

    private static final class CardPresenter extends Presenter {
        @Override
        public ViewHolder onCreateViewHolder(ViewGroup parent) {
            View card = new View(parent.getContext());
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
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

    private static final class NoPresenter implements VideoGroupPresenter {
        @Override
        public void onVideoItemSelected(Video item) {
            // NOP
        }

        @Override
        public void onVideoItemClicked(Video item) {
            // NOP
        }

        @Override
        public void onVideoItemLongClicked(Video item) {
            // NOP
        }

        @Override
        public void onScrollEnd(Video item) {
            // NOP
        }

        @Override
        public boolean hasPendingActions() {
            return false;
        }
    }
}
