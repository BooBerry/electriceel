package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.ext.cronet.CronetDataSource;
import com.google.android.exoplayer2.text.Cue;
import com.google.android.exoplayer2.text.SimpleSubtitleDecoder;
import com.google.android.exoplayer2.text.Subtitle;
import com.google.android.exoplayer2.text.SubtitleDecoder;
import com.google.android.exoplayer2.text.SubtitleDecoderException;
import com.google.android.exoplayer2.text.SubtitleDecoderFactory;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource;
import com.google.android.exoplayer2.util.Util;
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.sharedutils.cronet.CronetManager;
import com.liskovsoft.sharedutils.okhttp.OkHttpManager;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SubtitleLoads;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.chromium.net.CronetEngine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * A second subtitle track shown under the first, e.g. its translation (issue yuliskov/SmartTube#6635): the language learner reads
 * the words as said and what they mean at once.<br/>
 * ExoPlayer shows one text track: every track group goes to the first text renderer that takes it (see
 * MappingTrackSelector#findRenderer), so a second renderer would get none. The second file is loaded apart from the player (see
 * #load), and the first's subtitle shows both (see Merged, SentenceSubtitles#setSecond). Only whole files: a live stream's
 * subtitles come in segments.
 */
public final class SecondSubtitles {
    private SecondSubtitles() {
    }

    /**
     * Loads and decodes a whole subtitle file, on the caller's thread, over the player's network engine (see #getPlayerCronetEngine)
     *
     * @param context for the player's engine, null for OkHttp's
     * @param mimeType the file's, e.g. text/vtt (see MediaSubtitle#getMimeType)
     * @param visitorCookie the video's (see MediaItemFormatInfo#getVisitorCookie), null for none
     * @throws IOException its request failed, naming the server: "HTTP 429 (www.youtube.com)" is an HttpError
     * @throws SubtitleDecoderException the file isn't one
     */
    public static Subtitle load(@Nullable Context context, String url, String mimeType, @Nullable String visitorCookie)
            throws IOException, SubtitleDecoderException {
        HttpUrl httpUrl = HttpUrl.get(url);
        CronetEngine cronet = getPlayerCronetEngine(context);
        Answer answer = cronet != null ? loadOverCronet(cronet, httpUrl, visitorCookie) : loadOverOkHttp(httpUrl, visitorCookie);
        boolean isTranslated = SubtitleLoads.isTranslated(url);

        if (answer.code < 200 || answer.code >= 300) {
            // E.g. "HTTP 429 (www.youtube.com)": YouTube's rate limit of translated subtitles
            SubtitleLoads.onRefused(isTranslated, answer.code);
            throw new HttpError(answer.code, httpUrl.host());
        }

        if (answer.data.length == 0) {
            throw new IOException(RetrofitHelper.withHost("empty answer", httpUrl.host()));
        }

        SubtitleLoads.onLoaded(isTranslated);

        return decode(answer.data, mimeType);
    }

    /**
     * Cronet's engine when the player's requests go over it (see Utils#getEffectiveNetworkEngine), null when they don't: the second
     * file is asked for as the player asks for the first. It went over OkHttp whatever the player's engine, so on Cronet it went out
     * on another connection, TLS and protocol than the player's request, with another user agent (#214, AAEKNQGS: Cronet chosen and
     * in use, both translations asked for refused with HTTP 429). Never throws: OkHttp's when Cronet can't be had.
     */
    @Nullable
    private static CronetEngine getPlayerCronetEngine(@Nullable Context context) {
        if (context == null) {
            return null;
        }

        try {
            Context appContext = context.getApplicationContext();

            if (!Utils.NETWORK_ENGINE_CRONET.equals(Utils.getEffectiveNetworkEngine(appContext))) {
                return null;
            }

            return CronetManager.getEngine(appContext);
        } catch (RuntimeException e) {
            // E.g. the engine couldn't be made: as before
            return null;
        }
    }

    private static Answer loadOverOkHttp(HttpUrl url, @Nullable String visitorCookie) throws IOException {
        Request.Builder builder = new Request.Builder()
                .url(url)
                .header("User-Agent", DefaultHeaders.APP_USER_AGENT);

        // As the player asks for a subtitle file (see DefaultSabrChunkSource#newMediaChunk): YouTube answered every translation asked
        // for without it with HTTP 429, and the player's request of the same URL, with it, got the file (2026-12-14)
        if (visitorCookie != null) {
            builder.header("Cookie", visitorCookie);
        }

        Request request = builder.build();

        try (Response response = OkHttpManager.instance().getClient().newCall(request).execute()) {
            ResponseBody body = response.body();
            return new Answer(response.code(), body != null ? body.bytes() : new byte[0]);
        } catch (IOException e) {
            // With the request's URL: what the user is told names the server, e.g. "timed out (www.youtube.com)"
            throw ErrorMessages.withRequest(e, url);
        }
    }

    /**
     * As the player's Cronet source asks for its subtitle file (see ExoMediaSourceFactory#buildCronetDataSourceFactory): the video's
     * cookie, and Cronet's own user agent, which the player's requests on it carry. Within OkHttp's limits: its connect and read for
     * the answer's headers, which Cronet's connect timeout waits for (see CronetDataSource#open), its read between the body's reads.
     */
    private static Answer loadOverCronet(CronetEngine engine, HttpUrl url, @Nullable String visitorCookie) throws IOException {
        int readTimeoutMs = (int) OkHttpManager.getReadTimeoutMs();
        CronetDataSource source = new CronetDataSource(engine, CronetCallbacks.EXECUTOR, null,
                (int) OkHttpManager.getConnectTimeoutMs() + readTimeoutMs, readTimeoutMs, true, null);

        if (visitorCookie != null) {
            source.setRequestProperty("Cookie", visitorCookie);
        }

        try {
            source.open(new DataSpec(Uri.parse(url.toString())));
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int read;

            while ((read = source.read(buffer, 0, buffer.length)) != C.RESULT_END_OF_INPUT) {
                data.write(buffer, 0, read);
            }

            return new Answer(source.getResponseCode(), data.toByteArray());
        } catch (HttpDataSource.InvalidResponseCodeException e) {
            // The server's error answer, e.g. HTTP 429: told as OkHttp's is
            return new Answer(e.responseCode, new byte[0]);
        } catch (IOException e) {
            // With the request's URL, as OkHttp's: Cronet's failure says why, e.g. "timed out (www.youtube.com)"
            throw ErrorMessages.withRequest(e, url);
        } finally {
            source.close();
        }
    }

    /**
     * The thread Cronet's callbacks of the second subtitles' requests run on, made at the first
     */
    private static final class CronetCallbacks {
        static final Executor EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "SecondSubtitles");
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * A request's answer: its HTTP code, and its body, empty for none
     */
    private static final class Answer {
        final int code;
        @NonNull
        final byte[] data;

        Answer(int code, @NonNull byte[] data) {
            this.code = code;
            this.data = data;
        }
    }

    /**
     * The server's error answer, e.g. "HTTP 429 (www.youtube.com)", its code and server apart: recorded as a failure (see
     * SecondSubtitlesController#createFailure)
     */
    public static final class HttpError extends IOException {
        public final int code;
        @NonNull
        public final String host;

        public HttpError(int code, @NonNull String host) {
            super(RetrofitHelper.withHost("HTTP " + code, host));
            this.code = code;
            this.host = host;
        }
    }

    /**
     * A whole subtitle file, as the player's text renderer decodes it (see SubtitleDecoderFactory#DEFAULT)
     */
    static Subtitle decode(byte[] data, String mimeType) throws SubtitleDecoderException {
        Format format = Format.createTextSampleFormat(null, mimeType, 0, null);
        SubtitleDecoder decoder;

        try {
            decoder = SubtitleDecoderFactory.DEFAULT.createDecoder(format);
        } catch (IllegalArgumentException e) {
            throw new SubtitleDecoderException("Not a subtitle file: " + mimeType, e);
        }

        try {
            if (!(decoder instanceof SimpleSubtitleDecoder)) {
                throw new SubtitleDecoderException("Not a whole subtitle file: " + mimeType);
            }

            return ((SimpleSubtitleDecoder) decoder).decodeFile(data);
        } finally {
            // Its own thread, started with it
            decoder.release();
        }
    }

    /**
     * A cue of the second track (see Merged): SubtitleManager shows it under the first's. A cue of its own, so that whatever reads
     * the cues without knowing of the second shows its text.
     */
    public static final class SecondCue extends Cue {
        /**
         * As the second track has it
         */
        @NonNull
        public final Cue cue;

        SecondCue(@NonNull Cue cue) {
            super(cue.text);
            this.cue = cue;
        }
    }

    /**
     * The cues of the first track, and those of the second each in a SecondCue: the second's as they were (see SecondCue#cue)
     */
    public static void split(@NonNull List<Cue> cues, @NonNull List<Cue> first, @NonNull List<Cue> second) {
        for (Cue cue : cues) {
            if (cue instanceof SecondCue) {
                second.add(((SecondCue) cue).cue);
            } else {
                first.add(cue);
            }
        }
    }

    /**
     * Two subtitles as one: the events of both, the cues of the first, then the second's (see SecondCue). Their times are the
     * video's, as both are whole files of it.
     */
    static final class Merged implements Subtitle {
        private final Subtitle mFirst;
        private final Subtitle mSecond;
        private final long[] mEventTimesUs;

        Merged(@NonNull Subtitle first, @NonNull Subtitle second) {
            mFirst = first;
            mSecond = second;
            mEventTimesUs = mergeEventTimes(first, second);
        }

        @NonNull
        Subtitle getFirst() {
            return mFirst;
        }

        @NonNull
        Subtitle getSecond() {
            return mSecond;
        }

        @Override
        public int getNextEventTimeIndex(long timeUs) {
            int index = Util.binarySearchCeil(mEventTimesUs, timeUs, /* inclusive= */ false, /* stayInBounds= */ false);
            return index < mEventTimesUs.length ? index : C.INDEX_UNSET;
        }

        @Override
        public int getEventTimeCount() {
            return mEventTimesUs.length;
        }

        @Override
        public long getEventTime(int index) {
            return mEventTimesUs[index];
        }

        @Override
        public List<Cue> getCues(long timeUs) {
            List<Cue> first = mFirst.getCues(timeUs);
            List<Cue> second = mSecond.getCues(timeUs);

            if (second.isEmpty()) {
                return first;
            }

            List<Cue> result = new ArrayList<>(first.size() + second.size());
            result.addAll(first);

            for (Cue cue : second) {
                result.add(new SecondCue(cue));
            }

            return result;
        }

        /**
         * Sorted, each once
         */
        private static long[] mergeEventTimes(Subtitle first, Subtitle second) {
            int firstCount = first.getEventTimeCount();
            int secondCount = second.getEventTimeCount();
            long[] all = new long[firstCount + secondCount];

            for (int i = 0; i < firstCount; i++) {
                all[i] = first.getEventTime(i);
            }

            for (int i = 0; i < secondCount; i++) {
                all[firstCount + i] = second.getEventTime(i);
            }

            Arrays.sort(all);
            int count = 0;

            for (int i = 0; i < all.length; i++) {
                if (count == 0 || all[i] != all[count - 1]) {
                    all[count++] = all[i];
                }
            }

            return count == all.length ? all : Arrays.copyOf(all, count);
        }
    }
}
