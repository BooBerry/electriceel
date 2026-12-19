package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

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
        failure.detail("told", ErrorMessages.describe(error));

        if (section != null) {
            failure.detail("section", section.getData() != null ? "pinned" : section.getTitle());
            failure.detail("sectionId", section.getId());
        }

        return failure;
    }
}
