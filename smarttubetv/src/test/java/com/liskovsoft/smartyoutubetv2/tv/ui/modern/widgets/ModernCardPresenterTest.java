package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.View.MeasureSpec;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.leanback.widget.Presenter.ViewHolder;

import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;
import com.bumptech.glide.signature.ObjectKey;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.presenter.CardHold;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The image of a modern card is loaded at the size of its tile: once its host has sized it, and again when that size outgrows it.
 * Glide loads for real here, from {@link Images} instead of the network.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernCardPresenterTest {
    private static final long TIMEOUT_MS = 10_000;
    // Not http: it isn't checked for a newer one on the network (see ImageRefresh)
    private static final String URL = "test://image";
    private static final String OTHER_URL = "test://other";
    private final Images mImages = new Images();
    private ViewGroup mParent;
    private ModernCardPresenter mPresenter;
    private ViewHolder mHolder;
    private ModernVideoCard mCard;

    @Before
    public void setUp() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Modern);
        mParent = new FrameLayout(activity);
        activity.setContentView(mParent);
        Glide.get(activity).getRegistry().prepend(String.class, Bitmap.class, mImages);

        create(new ModernCardPresenter());
    }

    @After
    public void tearDown() {
        Glide.tearDown();
    }

    @Test
    public void waitsForTheSizeOfTheCard() {
        bind(URL);
        idle();

        assertEquals("Not sized yet", 0, mImages.requests.size());
        assertEquals("Not held for a load that didn't start", 1, mCard.getAlpha(), 0);

        size(528, 297);

        assertRequests("720x405");
        assertEquals("Held till it's in", 0, mCard.getAlpha(), 0);

        deliver(0);
        assertEquals(1, mCard.getAlpha(), 0);
    }

    /**
     * A card of a Shorts shelf reused in a shelf of videos: it still has the size of the short when it's bound
     */
    @Test
    public void recycledCardLoadsAtTheSizeOfItsNewShelf() {
        bind(URL);
        size(297, 528);
        layout();
        assertRequests("360x640");
        deliver(0);

        mPresenter.onUnbindViewHolder(mHolder);
        bind(OTHER_URL);
        assertEquals("Still the size of the short", 297, mCard.getThumbView().getWidth());
        size(528, 297);

        assertRequests("360x640", "720x405");
    }

    @Test
    public void shelfTakingTheFocusKeepsAnImageOfTheSameStep() {
        bind(URL);
        size(528, 297);
        deliver(0);
        Drawable shown = shown();

        size(720, 405);
        size(528, 297);
        idle();

        assertRequests("720x405");
        assertSame(shown, shown());
    }

    @Test
    public void imageTooSmallIsLoadedAgainAndStaysTillTheNewOneIsIn() {
        bind(URL);
        size(720, 405);
        deliver(0);
        Drawable small = shown();

        size(1080, 608);

        assertRequests("720x405", "1080x608");
        assertNotNull("No empty card", shown());
        assertEquals("Not hidden", 1, mCard.getAlpha(), 0);

        // The focus moves on and back, and the card is bound again in place, while it loads
        size(720, 405);
        size(1080, 608);
        bind(URL);
        size(1080, 608);
        idle();
        assertNotNull("No empty card", shown());
        assertRequests("720x405", "1080x608");

        Drawable kept = shown();
        deliver(1);
        assertNotSame(small, shown());
        assertNotSame(kept, shown());

        // Bigger than needed is good
        size(720, 405);
        idle();
        assertRequests("720x405", "1080x608");
    }

    @Test
    public void cardSizedWhileItsImageLoadsGetsItsSizeOnceItsIn() {
        bind(URL);
        size(720, 405);
        assertRequests("720x405");
        size(1080, 608);
        idle();
        assertRequests("720x405");

        mImages.requests.get(0).deliver();
        waitFor(() -> mImages.requests.size() == 2);

        assertRequests("720x405", "1080x608");
        assertNotNull("The first one shows meanwhile", shown());
        assertEquals(1, mCard.getAlpha(), 0);
    }

    @Test
    public void unboundCardLoadsNothing() {
        bind(URL);
        mPresenter.onUnbindViewHolder(mHolder);
        size(528, 297);
        idle();
        assertEquals("Unbound before it was sized", 0, mImages.requests.size());

        bind(URL);
        size(528, 297);
        assertRequests("720x405");
        mPresenter.onUnbindViewHolder(mHolder);
        assertEquals("Not held any more", 1, mCard.getAlpha(), 0);
        size(1080, 608);
        idle();
        assertRequests("720x405");
        assertNull(shown());
    }

    @Test
    public void cardWithoutAnImageShows() {
        bind(URL);
        size(528, 297);
        assertRequests("720x405");
        assertEquals(0, mCard.getAlpha(), 0);

        mImages.requests.get(0).fail();
        waitFor(() -> mCard.getAlpha() == 1);

        // Nothing to load again
        size(1080, 608);
        idle();
        assertRequests("720x405");
    }

    /**
     * Another image in place of the one shown (e.g. DeArrow's), bound twice before it's in: Glide goes on with the first load
     */
    @Test
    public void cardBoundTwiceWhileItsImageLoadsShows() {
        bind(URL);
        size(528, 297);
        deliver(0);

        bind(OTHER_URL);
        size(528, 297);
        assertRequests("720x405", "720x405");
        bind(OTHER_URL);
        size(528, 297);
        assertRequests("720x405", "720x405");

        deliver(1);
        assertEquals(1, mCard.getAlpha(), 0);
    }

    /**
     * The player's cards: no host sizes them
     */
    @Test
    public void cardOfAFixedSizeLoadsAtOnce() {
        create(new ModernCardPresenter(R.dimen.modern_player_tile_width, R.dimen.modern_player_tile_thumb_height));
        bind(URL);

        assertRequests("360x203");
    }

    private void create(ModernCardPresenter presenter) {
        mPresenter = presenter;
        mPresenter.enableImageHold(new CardHold());
        mHolder = mPresenter.onCreateViewHolder(mParent);
        mCard = (ModernVideoCard) mHolder.view;
        mParent.removeAllViews();
        mParent.addView(mCard);
    }

    private void bind(String imageUrl) {
        Video video = new Video();
        video.title = "Title";
        video.cardImageUrl = imageUrl;
        mPresenter.onBindViewHolder(mHolder, video);
    }

    /**
     * As ModernRowsView and ModernGridView do after each bind, and when the focus moves to another shelf
     */
    private void size(int width, int height) {
        mCard.setThumbSize(width, height);
    }

    private void layout() {
        mParent.measure(MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY));
        mParent.layout(0, 0, 1920, 1080);
    }

    private Drawable shown() {
        return mCard.getThumbView().getDrawable();
    }

    private void deliver(int index) {
        waitFor(() -> mImages.requests.size() > index);
        Drawable before = shown();
        mImages.requests.get(index).deliver();
        waitFor(() -> shown() != before);
        idle();
    }

    /**
     * The sizes Glide asked for, in order
     */
    private void assertRequests(String... sizes) {
        waitFor(() -> mImages.requests.size() >= sizes.length);

        StringBuilder requests = new StringBuilder();

        for (Request request : mImages.requests) {
            requests.append(request.width).append('x').append(request.height).append(' ');
        }

        assertEquals(String.join(" ", sizes), requests.toString().trim());
    }

    /**
     * Glide loads on its own threads and tells the main one
     */
    private static void waitFor(BooleanSupplier condition) {
        long end = System.nanoTime() + TIMEOUT_MS * 1_000_000;

        while (!condition.getAsBoolean() && System.nanoTime() < end) {
            pause();
        }

        assertTrue("Timed out", condition.getAsBoolean());
    }

    /**
     * Time enough for a load that shouldn't start
     */
    private static void idle() {
        for (int i = 0; i < 20; i++) {
            pause();
        }
    }

    private static void pause() {
        shadowOf(Looper.getMainLooper()).idle();

        try {
            Thread.sleep(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Notes the loads of the images. Each waits till the test delivers its image or fails it.
     */
    private static final class Images implements ModelLoaderFactory<String, Bitmap> {
        final List<Request> requests = new CopyOnWriteArrayList<>();

        @NonNull
        @Override
        public ModelLoader<String, Bitmap> build(@NonNull MultiModelLoaderFactory factory) {
            return new ModelLoader<String, Bitmap>() {
                @Override
                public LoadData<Bitmap> buildLoadData(@NonNull String url, int width, int height, @NonNull Options options) {
                    return new LoadData<>(new ObjectKey(url), new Request(requests, width, height));
                }

                @Override
                public boolean handles(@NonNull String url) {
                    return url.startsWith("test:");
                }
            };
        }

        @Override
        public void teardown() {
        }
    }

    private static final class Request implements DataFetcher<Bitmap> {
        final int width;
        final int height;
        private final List<Request> mRequests;
        private volatile DataCallback<? super Bitmap> mCallback;

        Request(List<Request> requests, int width, int height) {
            mRequests = requests;
            this.width = width;
            this.height = height;
        }

        void deliver() {
            mCallback.onDataReady(Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888));
        }

        void fail() {
            mCallback.onLoadFailed(new IOException("No image"));
        }

        @Override
        public void loadData(@NonNull Priority priority, @NonNull DataCallback<? super Bitmap> callback) {
            mCallback = callback;
            mRequests.add(this);
        }

        @Override
        public void cleanup() {
        }

        @Override
        public void cancel() {
        }

        @NonNull
        @Override
        public Class<Bitmap> getDataClass() {
            return Bitmap.class;
        }

        @NonNull
        @Override
        public DataSource getDataSource() {
            return DataSource.LOCAL;
        }
    }
}
