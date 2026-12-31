package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.googlecommon.common.helpers.ErrorAnswers;
import com.liskovsoft.sharedutils.okhttp.FailedConnections;
import com.liskovsoft.sharedutils.okhttp.interceptors.SleepInterceptor;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import org.json.JSONException;

/**
 * The home screen's sections that failed to load (see BrowsePresenter#handleLoadError), recorded as a failure of their own kind, as the
 * update checks' are (see UpdateErrors): a submission sent before any video played said nothing of what the user met. TWPE0NDR (a new
 * install behind a VPN), GN82ZFXA (one in Iran, behind a VPN) and C4PF4VP6 came with no failure and no start, whatever made them send
 * it. Its details: the section, and what the user was told, with the server's host (e.g. "HTTP 429 (www.youtube.com)").
 * <p>
 * The section's title only for the app's own: a pinned one is a channel or a playlist of the user's, told as "pinned".
 */
public final class BrowseErrors {
    public static final String KIND_BROWSE_ERROR = "browse_error";
    static final String DETAIL_TOLD = "told";
    static final String DETAIL_SECTION = "section";
    /**
     * The last /next ended this long before the error at most: told with it (see #create), likely the error's own
     */
    @VisibleForTesting
    static final long LAST_NEXT_MS = 10_000;

    private BrowseErrors() {
    }

    /**
     * Never throws: it's recorded while the load's error is handled
     */
    public static void record(@Nullable Context context, @Nullable Throwable error, @Nullable BrowseSection section) {
        if (context == null || error == null) {
            return;
        }

        try {
            create(context, error, section).record();
        } catch (RuntimeException e) {
            android.util.Log.e("PlayerFailure", "Can't record the browse error: " + e);
        }
    }

    @VisibleForTesting
    static PlayerFailure create(Context context, Throwable error, @Nullable BrowseSection section) {
        // The sections are loaded with the app's OkHttp client (see OkHttpManager), not the player's engine
        PlayerFailure failure = PlayerFailure.createOfApp(context, KIND_BROWSE_ERROR).error(error);
        String told = ErrorMessages.describe(error);
        failure.detail(DETAIL_TOLD, told);
        // How the told host's server answered (see ErrorAnswers): its code alone said nothing of the answer, nor of whether a 401's
        // authorization was made again (835A3C7V #2)
        failure.detail("answer", Scrubber.scrub(getAnswer(told)));
        addConnection(failure, told);
        NameLookups.addDetails(failure, error);

        // Android's own check passed: the network is there, its DNS leaves the name out (2G9BKN2J #1)
        if (ErrorMessages.isNoAddress(error)) {
            failure.detail("networkValidated", UpdateErrors.isNetworkValidated(context));
        }

        if (section != null) {
            failure.detail(DETAIL_SECTION, section.getData() != null ? "pinned" : section.getTitle());
            failure.detail("sectionId", section.getId());
        }

        // A pinned row's own /next (its playlist's metadata), which no play keeps: another section's error isn't of one
        if (section != null && section.getData() != null) {
            addLastNext(failure, System.currentTimeMillis());
        }

        return failure;
    }

    /**
     * Of a request that failed on its connection: whether it was a new one, a reused one or none (see FailedConnections), and how long the
     * device had slept before the last long sleep's end was seen, and how long ago (see SleepInterceptor). H5AW12PV #3, #4: 20 s timeouts
     * after a 14.4 h sleep, most likely on connections made before it, which nothing told.
     */
    private static void addConnection(PlayerFailure failure, @Nullable String told) {
        // An error answer came on its connection
        String host = told != null && !told.startsWith("HTTP ") ? hostOfTold(told) : null;
        String connection = FailedConnections.get(host);

        if (connection == null) {
            return;
        }

        failure.detail("connection", connection);
        long sleptMs = SleepInterceptor.getLastSleepMs();

        if (sleptMs >= 0) {
            failure.detail("sleptMs", sleptMs);
            failure.detail("sleptSeenMsAgo", SleepInterceptor.getLastSleepSeenAgoMs());
        }
    }

    /**
     * The last /next, ended within LAST_NEXT_MS of now (see NextRequests#getLast): a browse row's own, which no play keeps. 7EKQMRRX #1:
     * a pinned row's /next gave nothing ("empty answer (www.youtube.com)"), and nothing told what it answered. lastNextAgoMs says how
     * long before the error it ended, its purpose what it was made for.
     */
    @VisibleForTesting
    static void addLastNext(PlayerFailure failure, long nowTs) {
        NextRequests.Request next = NextRequests.getLast();

        if (next == null) {
            return;
        }

        long endedTs = next.ts + Math.max(0, next.ms);

        if (nowTs - endedTs > LAST_NEXT_MS || nowTs < next.ts) {
            return;
        }

        try {
            failure.detail("lastNext", NextRequests.toJson(next, false));
            failure.detail("lastNextAgoMs", Math.max(0, nowTs - endedTs));
        } catch (JSONException | RuntimeException e) {
            // Recorded without it
        }
    }

    /**
     * The told host's last error answer (see ErrorAnswers#getRecent), when the told error is that answer: its HTTP code ("HTTP 401
     * (www.youtube.com)" and an answer "HTTP 401, …"), or the error the server's JSON body gave ("ErrorResponse: …", "AuthError: …",
     * see RetrofitHelper#handleResponseErrors). Null for another error (e.g. "timed out (www.youtube.com)"): the host's last error
     * answer was another request's.
     */
    @VisibleForTesting
    @Nullable
    static String getAnswer(@Nullable String told) {
        String answer = told != null ? ErrorAnswers.getRecent(hostOfTold(told)) : null;

        if (answer == null) {
            return null;
        }

        int comma = answer.indexOf(',');
        String code = comma > 0 ? answer.substring(0, comma) : answer;

        return told.startsWith(code + " ") || told.startsWith("ErrorResponse:") || told.startsWith("AuthError:") ? answer : null;
    }

    /**
     * Of a told error, the host it ends with: "HTTP 401 (www.youtube.com)" is www.youtube.com. Null for none.
     */
    @VisibleForTesting
    @Nullable
    static String hostOfTold(@Nullable String told) {
        if (told == null || !told.endsWith(")")) {
            return null;
        }

        int open = told.lastIndexOf(" (");
        String host = open >= 0 ? told.substring(open + 2, told.length() - 1) : null;

        return host != null && host.matches("[A-Za-z0-9.-]+\\.[A-Za-z]{2,}") ? host : null;
    }
}
