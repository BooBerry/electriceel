package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;

import java.util.ArrayList;
import java.util.List;

/**
 * The host a track's DASH requests go to, as the YouTube app moves them (21.44): the one given, then the fallback host
 * (r{fvip}---{mn[1]}), then the redirector, which answers with a redirect to a host that works (a GET only). One step per host
 * that doesn't answer, so all of them are tried in the loader's attempts before its error reaches the player (see
 * DashDefaultLoadErrorHandlingPolicy: an error is thrown at the 4th failure of a load in a row, the first retry is at once).<br/>
 * A step holds for the track's next requests of the same media. A media network left is skipped for a while by every request
 * (see GoogleVideoHosts#markNetworkFailed), the SABR ones too. The redirector that doesn't answer either goes back to the given host
 * (see #onHostFailure). A host that answered another load of the media lately, e.g. the other track's, is asked before the rest (see
 * GoogleVideoHosts#markHostAnswered): AJ9T6RT0 #4, the audio's segment came in 0.2 s, the video's was asked of three dead hosts for 20 s.
 * Not thread safe: a data source loads on one thread.
 */
final class GoogleVideoFallback {
    @VisibleForTesting
    static final int STEP_GIVEN = 0;
    @VisibleForTesting
    static final int STEP_FALLBACK = 1;
    @VisibleForTesting
    static final int STEP_REDIRECTOR = 2;
    /**
     * Failures in a row on the given host before the fallback host is asked: the retry of a quick failure (e.g. a connection
     * reset) costs nothing, a timeout counts as all of them, as it took seconds already. On the fallback host, one failure is enough.
     */
    @VisibleForTesting
    static final int GIVEN_HOST_FAILURES = 2;
    @Nullable
    private String mMediaUrl;
    private int mStep;
    private int mFailures;
    /**
     * Back on the given host after the redirector failed too (see #onHostFailure), or as it answers another load: it's asked though its
     * network was left
     */
    private boolean mIsBackOnGiven;
    /**
     * The steps that failed this media since one answered it, a bit each
     */
    private int mFailedSteps;

    /**
     * The URL to ask in place of the given one
     */
    String resolve(String url, boolean isGet) {
        if (!GoogleVideoHosts.isSameMedia(url, mMediaUrl)) {
            mMediaUrl = url;
            mStep = STEP_GIVEN;
            mFailures = 0;
            mIsBackOnGiven = false;
            mFailedSteps = 0;
        }

        // Another track, or an earlier playback, left its network
        if (mStep == STEP_GIVEN && !mIsBackOnGiven && isLeft(url)) {
            mStep = STEP_FALLBACK;
            mFailures = 0;
        }

        String result = mStep == STEP_REDIRECTOR && isGet ? GoogleVideoHosts.toRedirectorUrl(url) : null;

        if (result == null && mStep != STEP_GIVEN) {
            result = GoogleVideoHosts.toFallbackUrl(url);
        }

        return result != null ? result : url;
    }

    /**
     * As #resolve, one host further on from where this media is: the host a request asked for again goes to while the one asked first
     * hasn't answered (see HedgedDataSource, GoogleVideoFallbackDataSource#mIsHedge). Held for the track's next requests of the same
     * media, as a step after a failure is. What #resolve gives when there's no host further on (e.g. a POST on the fallback host).
     * C07Y4AGE #4, #6: the second request went to the host that hung 12 s, a fresh source resolving to it as the first had, while the
     * next host answered in 126-284 ms.
     */
    String resolveNext(String url, boolean isGet) {
        String result = resolve(url, isGet);
        int nextStep = getNextStep(url, mStep, isGet);

        if (nextStep == mStep) {
            return result;
        }

        moveTo(nextStep);

        return resolve(url, isGet);
    }

    /**
     * As #resolveNext, for a request whose other tries still wait on hosts: the first of the media's hosts none of them waits on, one
     * that answered another load lately before the rest, one whose network was left after them. Each of the hosts in turn when all are
     * waited on: a new connection may get through (HY7WB9M2: one in three did).
     *
     * @param waitedHosts one for each try
     */
    String resolveBeside(String url, boolean isGet, List<String> waitedHosts) {
        resolve(url, isGet);
        List<Integer> steps = new ArrayList<>();

        for (int rank = 0; rank <= 2; rank++) {
            for (int step = STEP_GIVEN; step <= STEP_REDIRECTOR; step++) {
                String stepUrl = toStepUrl(url, step, isGet);

                if (stepUrl != null && rank == (GoogleVideoHosts.isHostAnswering(stepUrl) ? 0 : isNetworkSkipped(stepUrl) ? 2 : 1)) {
                    steps.add(step);
                }
            }
        }

        int result = steps.get(waitedHosts.size() % steps.size());

        for (int step : steps) {
            if (!isWaited(GoogleVideoHosts.getHost(toStepUrl(url, step, isGet)), waitedHosts)) {
                result = step;
                break;
            }
        }

        moveTo(result);

        return resolve(url, isGet);
    }

    private static boolean isWaited(@Nullable String host, List<String> waitedHosts) {
        for (String waitedHost : waitedHosts) {
            if (GoogleVideoHosts.isSameServer(host, waitedHost)) {
                return true;
            }
        }

        return false;
    }

    /**
     * @param answeredUrl the one that answered, after the redirector's redirect: null when not known
     */
    void onSuccess(@Nullable String answeredUrl) {
        onSuccess();
        GoogleVideoHosts.markHostAnswered(answeredUrl);
    }

    void onSuccess() {
        mFailures = 0;
        mFailedSteps = 0;
    }

    /**
     * Every host of the media failed since one answered: the next one asked isn't a new one
     */
    boolean isEveryHostTried() {
        return (mFailedSteps & 1 << mStep) != 0;
    }

    private void moveTo(int step) {
        mStep = step;
        mFailures = 0;
        mIsBackOnGiven = step == STEP_GIVEN;
    }

    /**
     * A request to the URL last resolved got no answer: no connection, or none in the read timeout.
     *
     * @return the URL the next request goes to, when it's another host's
     */
    @Nullable
    String onHostFailure(String requestedUrl, boolean isTimeout, boolean isGet) {
        if (mMediaUrl == null) {
            return null;
        }

        mFailures += isTimeout ? GIVEN_HOST_FAILURES : 1;
        GoogleVideoHosts.markHostUnanswered(requestedUrl);

        if (mStep == STEP_GIVEN && mFailures < GIVEN_HOST_FAILURES) {
            return null;
        }

        if (isEveryHostTried()) {
            mFailedSteps = 0; // round again
        }

        mFailedSteps |= 1 << mStep;

        // The last resort failed too: the given host again, not the redirector for the rest of the track. N3DNK9GZ #6: the redirector
        // resolved to localhost, its requests were refused 5 times over 46 s, and the track ran dry; the reload on the given host played
        // in 0.64 s.
        if (mStep == STEP_REDIRECTOR) {
            int answeringStep = getAnsweringStep(mMediaUrl, mStep);
            moveTo(answeringStep >= 0 ? answeringStep : STEP_GIVEN);

            return resolve(mMediaUrl, isGet);
        }

        int nextStep = getNextStep(mMediaUrl, mStep, isGet);

        // A segment's or a playlist's with no other host to go to as well: the next video doesn't begin on it. 2359PG8E: a live stream's
        // server failed for 8 min, its segments' URLs name no other, and a video opened then waited 2.5 s for the same one, "network
        // failed 28 h ago". SABR's requests with none stay on it.
        if (isGet || nextStep != mStep) {
            GoogleVideoHosts.markNetworkFailed(requestedUrl);
        }

        if (nextStep == mStep) {
            return null;
        }

        moveTo(nextStep);

        return resolve(mMediaUrl, isGet);
    }

    @VisibleForTesting
    int getStep() {
        return mStep;
    }

    private int getNextStep(String url, int step, boolean isGet) {
        int answeringStep = getAnsweringStep(url, step);

        if (answeringStep >= 0) {
            return answeringStep;
        }

        boolean hasRedirector = isGet && GoogleVideoHosts.toRedirectorUrl(url) != null;

        if (step == STEP_GIVEN && GoogleVideoHosts.toFallbackUrl(url) != null) {
            return STEP_FALLBACK;
        }

        return step != STEP_REDIRECTOR && hasRedirector ? STEP_REDIRECTOR : step;
    }

    /**
     * Another of the media's hosts, which answered another load lately and hasn't failed this media since one answered it: -1 for none
     */
    private int getAnsweringStep(String url, int step) {
        for (int other = STEP_GIVEN; other <= STEP_FALLBACK; other++) {
            if (other != step && (mFailedSteps & 1 << other) == 0 && GoogleVideoHosts.isHostAnswering(toStepUrl(url, other, true))) {
                return other;
            }
        }

        return -1;
    }

    @Nullable
    private static String toStepUrl(String url, int step, boolean isGet) {
        return step == STEP_GIVEN ? url : step == STEP_FALLBACK ? GoogleVideoHosts.toFallbackUrl(url)
                : isGet ? GoogleVideoHosts.toRedirectorUrl(url) : null;
    }

    /**
     * The given host's network was left, by a failure or for a crawl, and the URL's other host is asked first: not when it answered
     * another load since. One left for a crawl only while the other host's wasn't left too (see SabrCdnSelector, the same).
     */
    private static boolean isLeft(String url) {
        String fallbackUrl = GoogleVideoHosts.toFallbackUrl(url);

        if (fallbackUrl == null || GoogleVideoHosts.isHostAnswering(url)) {
            return false;
        }

        return GoogleVideoHosts.isNetworkFailed(url) || GoogleVideoHosts.isNetworkLeft(url) && !isNetworkSkipped(fallbackUrl);
    }

    private static boolean isNetworkSkipped(String url) {
        return GoogleVideoHosts.isNetworkFailed(url) || GoogleVideoHosts.isNetworkLeft(url);
    }
}
