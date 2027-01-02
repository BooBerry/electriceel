package com.liskovsoft.leanbackassistant.media;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;

import java.io.IOException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Which hq720s are there (see WidescreenThumbnail#ofHighRes), asked of i.ytimg.com with a HEAD request each, all at once. The answers
 * are kept, and a request that tells neither pauses the checks: the tiles keep the thumbnail they had. The module has no tests of its
 * own: here, in its package. No request leaves: the client's interceptor answers.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ThumbnailCheckTest {
    private static final String A = "https://i.ytimg.com/vi/a/hq720.jpg";
    private static final String B = "https://i.ytimg.com/vi/b/hq720.jpg";
    private static final String C = "https://i.ytimg.com/vi/c/hq720.jpg";
    private static final long WAIT_MS = 30_000;
    private final long[] mNow = {1_000_000};
    /**
     * By url, what the server does: an HTTP code, or "fail" (no connection), "hang" (no answer)
     */
    private final Map<String, String> mServer = new ConcurrentHashMap<>();
    private final List<Request> mRequests = Collections.synchronizedList(new ArrayList<>());
    private final CountDownLatch mHung = new CountDownLatch(1);
    private Interceptor mAnswer = chain -> answer(chain);

    @Before
    public void setUp() {
        ShadowLog.clear();
    }

    @After
    public void tearDown() {
        mHung.countDown(); // the requests that hang end
    }

    @Test
    public void theAnswersAreKept() {
        ThumbnailCheck check = newCheck(WAIT_MS);
        mServer.put(A, "200");
        mServer.put(B, "404");

        assertEquals(Collections.singleton(A), check.existing(set(A, B)));
        assertEquals(2, mRequests.size());
        assertEquals("HEAD", mRequests.get(0).method());
        assertEquals("HEAD", mRequests.get(1).method());

        assertEquals(Collections.singleton(A), check.existing(set(A, B)));
        assertEquals("asked once", 2, mRequests.size());
    }

    /**
     * A new video gets its hq720 once YouTube has made its HD
     */
    @Test
    public void aMissingOneIsAskedAgainLater() {
        ThumbnailCheck check = newCheck(WAIT_MS);
        mServer.put(A, "404");

        assertEquals(Collections.emptySet(), check.existing(set(A)));
        mServer.put(A, "200");
        mNow[0] += ThumbnailCheck.MISSING_RECHECK_MS - 1;
        assertEquals(Collections.emptySet(), check.existing(set(A)));
        assertEquals(1, mRequests.size());

        mNow[0] += 1;
        assertEquals(Collections.singleton(A), check.existing(set(A)));
        assertEquals(2, mRequests.size());
    }

    /**
     * An error answer (e.g. too many requests) tells neither: it's not kept, and no request is made for PAUSE_MS. The message names
     * the host.
     */
    @Test
    public void anErrorAnswerPausesTheChecks() {
        ThumbnailCheck check = newCheck(WAIT_MS);
        mServer.put(A, "429");
        mServer.put(B, "200");

        assertEquals(Collections.emptySet(), check.existing(set(A)));
        assertTrue(hasLog("HTTP 429 (i.ytimg.com)"));

        mNow[0] += ThumbnailCheck.PAUSE_MS - 1;
        assertEquals(Collections.emptySet(), check.existing(set(B)));
        assertEquals("none while paused", 1, mRequests.size());

        mNow[0] += 1;
        mServer.put(A, "200");
        assertEquals(set(A, B), check.existing(set(A, B)));
        assertEquals(3, mRequests.size());
    }

    /**
     * No connection pauses the checks too. The answers that came are kept all the same.
     */
    @Test
    public void aFailedRequestPausesTheChecks() {
        ThumbnailCheck check = newCheck(WAIT_MS);
        mServer.put(A, "fail");
        mServer.put(B, "200");
        mServer.put(C, "200");

        assertEquals(Collections.singleton(B), check.existing(set(A, B)));
        assertTrue(hasLog("name not resolved (i.ytimg.com)"));

        assertEquals(Collections.singleton(B), check.existing(set(B, C)));
        assertEquals("C not asked while paused", 2, mRequests.size());
    }

    /**
     * A row's requests are waited for till waitMs: the ones not answered are left out (cancelled), and pause the checks
     */
    @Test
    public void aRequestNotAnsweredInTimeIsLeftOutAndPauses() {
        ThumbnailCheck check = newCheck(3_000);
        mServer.put(A, "hang");
        mServer.put(B, "200");
        mServer.put(C, "200");
        long startMs = System.currentTimeMillis();

        assertEquals(Collections.singleton(B), check.existing(set(A, B)));
        assertTrue(System.currentTimeMillis() - startMs < WAIT_MS);

        assertEquals(Collections.emptySet(), check.existing(set(C)));
        assertEquals("C not asked while paused", 2, mRequests.size());
    }

    /**
     * Asked one after another, a row of 40 took 40 round trips: three are answered only once all three were asked
     */
    @Test
    public void theRequestsAreMadeAtOnce() {
        CyclicBarrier allAsked = new CyclicBarrier(3);
        mAnswer = chain -> {
            try {
                allAsked.await(WAIT_MS, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                throw new IOException("not asked at once", e);
            }

            return answer(chain);
        };
        ThumbnailCheck check = newCheck(WAIT_MS);
        mServer.put(A, "200");
        mServer.put(B, "200");
        mServer.put(C, "200");

        assertEquals(set(A, B, C), check.existing(set(A, B, C)));
    }

    @Test
    public void aUrlThatIsntOneIsntThereAndPausesNothing() {
        ThumbnailCheck check = newCheck(WAIT_MS);
        mServer.put(A, "200");

        assertEquals(Collections.emptySet(), check.existing(set("not a url")));
        assertEquals(Collections.singleton(A), check.existing(set(A)));
        assertEquals(1, mRequests.size());
    }

    private ThumbnailCheck newCheck(long waitMs) {
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> mAnswer.intercept(chain)).build();

        return new ThumbnailCheck(() -> client, () -> mNow[0], waitMs);
    }

    private Response answer(Interceptor.Chain chain) throws IOException {
        Request request = chain.request();
        mRequests.add(request);
        String action = mServer.get(request.url().toString());

        if ("fail".equals(action)) {
            throw new UnknownHostException("Unable to resolve host \"" + request.url().host() + "\": No address associated with hostname");
        }

        if ("hang".equals(action)) {
            try {
                mHung.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            throw new IOException("Canceled");
        }

        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(action != null ? Integer.parseInt(action) : 404)
                .message("").build();
    }

    private static boolean hasLog(String text) {
        for (ShadowLog.LogItem item : ShadowLog.getLogsForTag(ThumbnailCheck.class.getSimpleName())) {
            if (item.msg != null && item.msg.contains(text)) {
                return true;
            }
        }

        return false;
    }

    private static Set<String> set(String... urls) {
        return new HashSet<>(Arrays.asList(urls));
    }
}
