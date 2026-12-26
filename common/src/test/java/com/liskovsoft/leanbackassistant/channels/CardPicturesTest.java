package com.liskovsoft.leanbackassistant.channels;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Bitmap.CompressFormat;
import android.graphics.Bitmap.Config;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;

import com.liskovsoft.leanbackassistant.media.ClipProgress;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowPackageManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;

import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * electriceel #260: which cards get a picture of this app's, and what a launcher that asks for it gets. The module has no tests of its
 * own: here, in its package. No request leaves: the client's interceptor answers.
 */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 28)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CardPicturesTest {
    private static final String A = "https://i.ytimg.com/vi/a/hq720.jpg?x=1&y=2";
    private static final String B = "https://i.ytimg.com/vi/b/hq720.jpg";
    private static final long DURATION_MS = 600_000;
    private static final String OTHER_LAUNCHER = "org.example.launcher";
    private final Map<String, byte[]> mServer = new ConcurrentHashMap<>();
    private final List<String> mRequests = Collections.synchronizedList(new ArrayList<>());
    private final CountDownLatch mHung = new CountDownLatch(1);
    private final long[] mNow = {1_000_000};
    private volatile boolean mIsHanging;
    private Application mContext;
    private CardPictures mPictures;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        mPictures = newPictures(5_000);
        mServer.put(A, jpeg(Color.BLACK));
        mServer.put(B, jpeg(Color.BLACK));
    }

    @After
    public void tearDown() {
        mHung.countDown(); // the requests that hang end
    }

    @Test
    public void onlyWatchedCardsHaveABar() {
        setHome(mContext, CardPictures.GOOGLE_LAUNCHER);

        assertTrue(mPictures.download(mContext, Arrays.asList(A, B, null, B), Arrays.asList(at(300_000), at(0), at(300_000), null)));
        assertEquals("the others' aren't downloaded", Collections.singletonList(A), mRequests);
        Uri picture = CardPictures.get(mContext, A, at(300_000));

        assertEquals("content", picture.getScheme());
        assertEquals(mContext.getPackageName() + CardPictures.AUTHORITY_SUFFIX, picture.getAuthority());
        assertEquals(500, CardPictures.getProgress(picture));
        assertEquals(A, CardPictures.getUrl(mContext, picture.toString()));
        assertEquals("taken out of the history", A, CardPictures.get(mContext, A, at(0)).toString());
        assertEquals(A, CardPictures.get(mContext, A, null).toString());
        assertEquals("not here", B, CardPictures.get(mContext, B, at(300_000)).toString());
        assertNull(CardPictures.get(mContext, null, at(300_000)));
    }

    @Test
    public void anotherLauncherGetsTheThumbnailItself() throws Exception {
        assertEquals("no home screen known", A, get(A, 300_000).toString());

        setHome(mContext, OTHER_LAUNCHER);

        assertEquals(A, get(A, 300_000).toString());
        assertEquals(0, mRequests.size());
        store(mContext, A);
        assertEquals(A, CardPictures.get(mContext, A, at(300_000)).toString());
        assertEquals(A, CardPictures.getUrl(mContext, A));
        assertNull(CardPictures.getUrl(mContext, null));
    }

    /**
     * It's opened by the Home button instead of Google's, and draws its own bar: from the card's place, told with the thumbnail only
     */
    @Test
    public void aLauncherWithAnAccessibilityServiceGetsTheThumbnailItself() {
        setHome(mContext, CardPictures.GOOGLE_LAUNCHER);
        assertTrue(CardPictures.hasBar(mContext, get(A, 300_000)));

        addLauncher(mContext, OTHER_LAUNCHER, false);
        assertTrue("just installed", CardPictures.hasBar(mContext, get(A, 300_000)));

        setAccessibilityServices("org.example.reader/.Service:my." + OTHER_LAUNCHER + "/.Service");
        assertTrue("other apps' services", CardPictures.hasBar(mContext, get(A, 300_000)));

        setAccessibilityServices("org.example.reader/.Service:" + OTHER_LAUNCHER + "/.Service");
        assertEquals(A, get(A, 300_000).toString());
        assertEquals("not downloaded", B, get(B, 300_000).toString());
        assertEquals(Collections.singletonList(A), mRequests);

        setAccessibilityServices(OTHER_LAUNCHER + "/" + OTHER_LAUNCHER + ".Service");
        assertEquals(A, get(A, 300_000).toString());

        setAccessibilityServices("");
        assertTrue(CardPictures.hasBar(mContext, get(A, 300_000)));
    }

    /**
     * Downloaded once. Another place is another address: the launcher would show the picture it has.
     */
    @Test
    public void anotherPlaceIsAnotherPicture() {
        setHome(mContext, CardPictures.GOOGLE_LAUNCHER);

        Uri first = get(A, 300_000);
        Uri same = get(A, 300_000);
        Uri next = get(A, 360_000);

        assertEquals(first, same);
        assertNotEquals(first, next);
        assertEquals(600, CardPictures.getProgress(next));
        assertEquals("one just started has a bar too", 1,
                CardPictures.getProgress(CardPictures.get(mContext, A, ClipProgress.from(1_000, 7_200_000, 1))));
        assertEquals(1, mRequests.size());
    }

    @Test
    public void aThumbnailThatDoesntComeIsLeftToTheLauncher() {
        setHome(mContext, CardPictures.GOOGLE_LAUNCHER);
        mServer.remove(A);

        assertEquals(A, get(A, 300_000).toString());

        mServer.put(A, jpeg(Color.BLACK));

        assertEquals("asked for again the next time", "content", get(A, 300_000).getScheme());
    }

    /**
     * The cards aren't kept waiting for them, row after row
     */
    @Test
    public void downloadsThatHangPauseThem() {
        setHome(mContext, CardPictures.GOOGLE_LAUNCHER);
        mPictures = newPictures(100);
        mIsHanging = true;

        assertEquals(A, get(A, 300_000).toString());
        mIsHanging = false;
        assertEquals(B, get(B, 300_000).toString());
        assertEquals("not asked while paused", 1, mRequests.size());

        mNow[0] += CardPictures.PAUSE_MS;
        get(B, 300_000);
        assertEquals("asked again", Arrays.asList(A, B), mRequests);
    }

    @Test
    public void thePictureHasTheBar() throws Exception {
        setHome(mContext, CardPictures.GOOGLE_LAUNCHER);
        byte[] bytes = open(get(A, 300_000));
        Bitmap picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);

        assertEquals(ProgressPicture.WIDTH, picture.getWidth());
        assertTrue(Color.red(picture.getPixel(600, ProgressPicture.HEIGHT - 5)) > 240);
        assertTrue(Color.red(picture.getPixel(680, ProgressPicture.HEIGHT - 5)) < 70);
        assertEquals("nothing but the thumbnail stays", 1, files().length);
    }

    @Test
    public void aThumbnailThatCantBeDrawnOnIsGivenAsItIs() throws Exception {
        setHome(mContext, CardPictures.GOOGLE_LAUNCHER);
        mServer.put(A, new byte[]{1, 2, 3});

        assertArrayEquals(mServer.get(A), open(get(A, 300_000)));
    }

    /**
     * Any app can ask: it gets the pictures only, and can't tell from a video's address whether it was watched
     */
    @Test
    public void nothingElseIsGiven() {
        setHome(mContext, CardPictures.GOOGLE_LAUNCHER);
        Uri picture = get(A, 300_000);
        String authority = "content://" + picture.getAuthority();

        assertNotNull(CardPictures.getThumbnail(mContext, picture));
        assertNotGiven(picture, "w");
        assertNotGiven(picture, "rw");
        assertNotGiven(Uri.parse(authority + "/..%2F..%2Fshared_prefs%2Fcard_pictures.xml/500"), "r");
        assertNotGiven(Uri.parse(authority + "/../500"), "r");
        assertNotGiven(Uri.parse(authority + "/500?url=" + Uri.encode(A)), "r");
        assertNotGiven(Uri.parse(authority), "r");
        assertNotGiven(Uri.parse("content://other/" + picture.getPathSegments().get(0) + "/500"), "r");

        mContext.getSharedPreferences("card_pictures", Context.MODE_PRIVATE).edit().clear().commit();

        assertNotEquals("another device's has another name", picture.getPathSegments().get(0), get(A, 300_000).getPathSegments().get(0));
    }

    @Test
    public void theUnusedAreDeleted() {
        setHome(mContext, CardPictures.GOOGLE_LAUNCHER);
        assertTrue(CardPictures.isEmpty(mContext));
        Uri used = get(A, 300_000);
        Uri unused = get(B, 300_000);
        assertFalse(CardPictures.isEmpty(mContext));

        CardPictures.deleteUnused(mContext, Arrays.asList(used.toString(), B));
        assertNotNull("its card may not be there yet", CardPictures.getThumbnail(mContext, unused));

        makeOld(mContext);
        CardPictures.deleteUnused(mContext, Arrays.asList(used.toString(), B));

        assertNull(CardPictures.getThumbnail(mContext, unused));
        assertNotNull(CardPictures.getThumbnail(mContext, used));
    }

    /**
     * What the launcher is by Android's settings
     */
    static void setHome(Context context, String packageName) {
        addLauncher(context, packageName, true);
    }

    private static void addLauncher(Context context, String packageName, boolean isDefault) {
        ShadowPackageManager packageManager = Shadows.shadowOf(context.getPackageManager());
        ComponentName home = new ComponentName(packageName, packageName + ".Home");
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_HOME);

        if (isDefault) {
            filter.addCategory(Intent.CATEGORY_DEFAULT);
        }

        packageManager.addActivityIfNotPresent(home);

        try {
            packageManager.addIntentFilterForActivity(home, filter);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private void setAccessibilityServices(String services) {
        Settings.Secure.putString(mContext.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, services);
    }

    /**
     * The thumbnail is there, as if it was downloaded
     */
    static void store(Context context, String url) throws IOException {
        File file = CardPictures.getFile(context, url);
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());

        try (OutputStream out = new FileOutputStream(file)) {
            out.write(jpeg(Color.BLACK));
        }
    }

    static void makeOld(Context context) {
        for (File file : new File(context.getNoBackupFilesDir(), "card_pictures").listFiles()) {
            assertTrue(file.setLastModified(System.currentTimeMillis() - CardPictures.MIN_UNUSED_AGE_MS - 1_000));
        }
    }

    private CardPictures newPictures(long waitMs) {
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            String url = chain.request().url().toString();
            mRequests.add(url);

            if (mIsHanging) {
                try {
                    mHung.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }

                throw new IOException("Canceled");
            }

            return answer(chain, mServer.get(url));
        }).build();

        return new CardPictures(() -> client, () -> mNow[0], waitMs);
    }

    private static Response answer(Interceptor.Chain chain, byte[] body) {
        return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(body != null ? 200 : 404).message("")
                .body(ResponseBody.create(body != null ? body : new byte[]{0}, MediaType.parse("image/jpeg"))).build();
    }

    private Uri get(String url, long positionMs) {
        mPictures.download(mContext, Collections.singletonList(url), Collections.singletonList(at(positionMs)));

        return CardPictures.get(mContext, url, at(positionMs));
    }

    private static ClipProgress at(long positionMs) {
        return ClipProgress.from(positionMs, DURATION_MS, 1_000);
    }

    private File[] files() {
        return new File(mContext.getNoBackupFilesDir(), "card_pictures").listFiles();
    }

    private void assertNotGiven(Uri uri, String mode) {
        try (ParcelFileDescriptor file = CardPictureProvider.open(mContext, uri, mode)) {
            fail("Given: " + uri);
        } catch (FileNotFoundException e) {
            // as it should be
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private byte[] open(Uri uri) throws IOException {
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(CardPictureProvider.open(mContext, uri, "r"))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8_192];
            int read;

            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }

            return out.toByteArray();
        }
    }

    static byte[] jpeg(int color) {
        Bitmap bitmap = Bitmap.createBitmap(1_280, 720, Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(CompressFormat.JPEG, 90, out);

        return out.toByteArray();
    }
}
