package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;

import java.util.ArrayList;
import java.util.List;

import io.reactivex.disposables.Disposable;

/**
 * Applies the filters of now again to the cards already shown, in every row and on every screen (see VideoGroup.refilter), so a change
 * of what they hide or mark shows at once, without a reload: a video watched in the player (#193), a channel blocked or a word hidden
 * from a card's menu, a setting changed (#194). The hidden cards show again in their place, and so do the rows that showed none.<br/>
 * The groups made before a filter that needs a lookup was turned on get their videos looked up, and the filters are applied again
 * once they're known (see HiddenVideoResolver.resolveShown). They're applied again too as the answers of AiSList and of the
 * collaborations come for a page shown before all of them were known (see AiSListLookups).<br/>
 * The cards get their titles the same way once the Unlocalized video titles option is turned on (see UnlocalizedTitleManager).
 */
public class ShownVideoFilter {
    private static final String TAG = ShownVideoFilter.class.getSimpleName();
    private static Applier sApplier;
    private static Disposable sLookupAction;
    private static Disposable sTitleAction;

    public interface Applier {
        /**
         * Applies the filters again to the cards of every screen
         * @param kept a video left as it is (see VideoGroup.refilter)
         * @return the groups of the cards
         */
        List<VideoGroup> apply(@Nullable Video kept);
    }

    /**
     * The cards are the screens' (see VideoGroupObjectAdapter.refilterAll). Set when the app starts.
     */
    public static void setApplier(Applier applier) {
        sApplier = applier;
    }

    /**
     * On the main thread, e.g. when a screen is back from the player, a menu or the settings (see BasePresenter.onViewResumed)
     * @return the groups of the cards
     */
    public static List<VideoGroup> apply(@Nullable Context context) {
        Applier applier = sApplier;

        // No context before the app is initialized (GlobalPreferences)
        if (applier == null || context == null) {
            return new ArrayList<>();
        }

        List<VideoGroup> groups = applier.apply(getKeptVideo(context));

        lookUpIfNeeded(context, groups);

        return groups;
    }

    /**
     * The video the player still plays without its screen (in the background, picture-in-picture): it stays on its card, as the
     * player may take the next one from its row (see SuggestionsController.findNextSectionVideo). None once the player is closed:
     * its engine is released before the screen behind it is back (see PlaybackFragment.onFinish).
     */
    @Nullable
    private static Video getKeptVideo(Context context) {
        PlaybackPresenter playback = PlaybackPresenter.instance(context);

        return playback.isEngineInitialized() ? playback.getVideo() : null;
    }

    /**
     * The groups whose filters need a lookup they didn't have when they were made (e.g. AiSList turned on for the section), and the
     * ones that showed hidden cards again: the service's hidden ones weren't looked up (e.g. the shorts of Home with Hide Shorts)
     */
    private static void lookUpIfNeeded(Context context, List<VideoGroup> groups) {
        List<VideoGroup> needed = new ArrayList<>();

        for (VideoGroup group : groups) {
            int lookups = group.getLookups();

            // Unknown (e.g. a group made of a list of cards): no filter looks at it
            if (lookups == -1) {
                continue;
            }

            int now = HiddenVideoResolver.getLookups(context, group);

            if ((now & ~lookups) != 0 || group.isShownAgain()) {
                // Not looked up again while it's looked up, nor after
                group.setLookups(lookups | now);
                needed.add(group);
            }
        }

        if (needed.isEmpty()) {
            return;
        }

        Log.d(TAG, "Looking up the videos of %s groups for the filters", needed.size());

        sLookupAction = HiddenVideoResolver.resolveShown(context, needed).subscribe(
                () -> apply(context),
                error -> Log.e(TAG, "Can't look up the videos shown: %s", error.getMessage())
        );

        // As they're found, the filters don't wait for them: there may be hundreds
        sTitleAction = UnlocalizedTitleManager.instance(context).findShown(needed).subscribe(
                found -> apply(context),
                error -> Log.e(TAG, "Can't look up the titles shown: %s", error.getMessage())
        );
    }
}
