package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import android.net.Uri;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.TransferListener;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A SABR init request's first try is answered once its first bytes come, not its headers: 98JSRGK2 H99ONpx4W68 had its headers in 13 ms
 * and its body held 8 s ("then 8.0 s for 0 KB") on Cronet's HTTP/3, and the try that cut short only an open that hung waited it out.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SabrInitRetryDataSourceTest {
    private static final byte[] BODY = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
    private static final DataSpec INIT = new DataSpec(Uri.parse("https://rr1---sn-test.googlevideo.com/videoplayback"),
            DataSpec.HTTP_METHOD_POST, new byte[] {0}, 0, 0, C.LENGTH_UNSET, null, DataSpec.FLAG_INITIALIZATION);
    private final List<FakeSource> mSources = new ArrayList<>();

    @Before
    public void setUp() {
        SabrInitRetryDataSource.resetCutsOff();
    }

    @Test
    public void aBodyHeldAfterItsHeadersIsSentAgain() throws Exception {
        FakeSource held = new FakeSource(true);
        FakeSource answering = new FakeSource(false);
        DataSource source = SabrInitRetryDataSource.create(factory(held, answering), 200);

        source.open(INIT);

        assertArrayEquals(BODY, readAll(source));
        assertEquals(1, answering.mOpens);
        source.close();
        held.release();
    }

    @Test
    public void aBodyThatComesIsReadWhole() throws Exception {
        FakeSource answering = new FakeSource(false);
        FakeSource unused = new FakeSource(false);
        DataSource source = SabrInitRetryDataSource.create(factory(answering, unused), 2_000);

        source.open(INIT);

        // A read smaller than what was read ahead: the rest after it
        byte[] buffer = new byte[3];
        assertEquals(3, source.read(buffer, 0, 3));
        assertArrayEquals(new byte[] {1, 2, 3}, buffer);
        ByteArrayOutputStream rest = new ByteArrayOutputStream();
        rest.write(buffer, 0, 3);
        rest.write(readAll(source));
        assertArrayEquals(BODY, rest.toByteArray());
        assertEquals(0, unused.mOpens);
        source.close();
    }

    private DataSource.Factory factory(FakeSource... sources) {
        Collections.addAll(mSources, sources);
        return () -> mSources.remove(0);
    }

    private static byte[] readAll(DataSource source) throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        byte[] buffer = new byte[4];
        int read;

        while ((read = source.read(buffer, 0, buffer.length)) != C.RESULT_END_OF_INPUT) {
            result.write(buffer, 0, read);
        }

        return result.toByteArray();
    }

    /**
     * Its headers come at once; its body is BODY, or held till it's released
     */
    private static final class FakeSource implements DataSource {
        private final boolean mIsHeld;
        private final CountDownLatch mRelease = new CountDownLatch(1);
        private int mOpens;
        private int mPosition;

        FakeSource(boolean isHeld) {
            mIsHeld = isHeld;
        }

        void release() {
            mRelease.countDown();
        }

        @Override
        public void addTransferListener(TransferListener transferListener) {
        }

        @Override
        public long open(DataSpec dataSpec) {
            mOpens++;
            mPosition = 0;
            return C.LENGTH_UNSET;
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) throws IOException {
            if (mIsHeld) {
                try {
                    mRelease.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }

                throw new IOException("Held, then closed");
            }

            if (mPosition >= BODY.length) {
                return C.RESULT_END_OF_INPUT;
            }

            int length = Math.min(readLength, BODY.length - mPosition);
            System.arraycopy(BODY, mPosition, buffer, offset, length);
            mPosition += length;

            return length;
        }

        @Nullable
        @Override
        public Uri getUri() {
            return INIT.uri;
        }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return Collections.emptyMap();
        }

        @Override
        public void close() {
        }
    }
}
