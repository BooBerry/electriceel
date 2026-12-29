package com.liskovsoft.leanbackassistant.search;

import android.app.SearchManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.BaseColumns;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.liskovsoft.leanbackassistant.R;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.sharedutils.rx.AppSchedulerProvider;
import com.liskovsoft.sharedutils.rx.SchedulerProvider;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import io.reactivex.disposables.CompositeDisposable;

import java.util.List;

/**
 * Provides global search on the app's movie service.<br/>
 * The assistant will query this provider for results.<br/>
 * Note: If you provide WatchAction feeds to Google, then you do not need this class.<br/>
 * You should still handle the playback intent and media controls in your fragment.<br/>
 * This class enables <a href="https://developer.android.com/training/tv/discovery/searchable.html">on-device search.</a>.
 */
public class VideoContentProvider extends ContentProvider {
    private static final String TAG = VideoContentProvider.class.getSimpleName();
    private static final int SEARCH_LIMIT = 20;

    // UriMatcher constant for search suggestions
    private static final int SEARCH_SUGGEST = 1;

    private UriMatcher mUriMatcher;

    private final String[] queryProjection = {
                BaseColumns._ID,
                MockDatabase.KEY_NAME,
                MockDatabase.KEY_DESCRIPTION,
                MockDatabase.KEY_ICON,
                MockDatabase.KEY_DATA_TYPE,
                MockDatabase.KEY_IS_LIVE,
                MockDatabase.KEY_VIDEO_WIDTH,
                MockDatabase.KEY_VIDEO_HEIGHT,
                MockDatabase.KEY_AUDIO_CHANNEL_CONFIG,
                MockDatabase.KEY_PURCHASE_PRICE,
                MockDatabase.KEY_RENTAL_PRICE,
                MockDatabase.KEY_RATING_STYLE,
                MockDatabase.KEY_RATING_SCORE,
                MockDatabase.KEY_PRODUCTION_YEAR,
                MockDatabase.KEY_COLUMN_DURATION,
                MockDatabase.KEY_ACTION,
                SearchManager.SUGGEST_COLUMN_INTENT_DATA_ID
    };
    private CompositeDisposable mDisposable;
    private SchedulerProvider mSchedulerProvider;

    @Nullable
    private static volatile Runnable sOnSearched;

    /**
     * @param onSearched runs after each search the system asked for, on the thread of the search: the settings of the search (e.g. its
     *                   history) are the app's, which this module doesn't know
     */
    public static void setOnSearched(@Nullable Runnable onSearched) {
        sOnSearched = onSearched;
    }

    @Override
    public boolean onCreate() {
        mUriMatcher = buildUriMatcher();

        // Init the global ctx in case the app isn't started yet
        // Testing. Stop the app and run:
        // adb shell content query --uri content://org.cygnusx1.electriceel.stable/search/search_suggest_query/test
        GlobalPreferences.instance(getContext());

        return true;
    }

    private UriMatcher buildUriMatcher() {
        String authority = getAuthority();

        UriMatcher uriMatcher = new UriMatcher(UriMatcher.NO_MATCH);
        uriMatcher.addURI(authority, "/search/" + SearchManager.SUGGEST_URI_PATH_QUERY, SEARCH_SUGGEST);
        uriMatcher.addURI(authority, "/search/" + SearchManager.SUGGEST_URI_PATH_QUERY + "/*", SEARCH_SUGGEST);

        return uriMatcher;
    }

    private String getAuthority() {
        String authority = null;

        if (getContext() != null) {
            authority = getContext().getResources().getString(R.string.search_authority);
            Log.d(TAG, "Authority found: " + authority);
        }

        return authority;
    }

    @Nullable
    @Override
    public Cursor query(
            @NonNull Uri uri,
            @Nullable String[] projection,
            @Nullable String selection,
            @Nullable String[] selectionArgs,
            @Nullable String sortOrder) {

        Log.d(TAG, uri.toString());

        if (mUriMatcher.match(uri) == SEARCH_SUGGEST) {
            Log.d(TAG, "Search suggestions requested.");

            //String limitStr = uri.getQueryParameter("limit");
            //int limit = limitStr != null ? Integer.parseInt(limitStr) : SEARCH_LIMIT;
            String query = uri.getLastPathSegment();

            // Nothing typed yet (see searchSuggestThreshold): the path's own last part was searched for, and got into the search history
            if (SearchManager.SUGGEST_URI_PATH_QUERY.equals(query)) {
                return new MatrixCursor(queryProjection);
            }

            return search(query, SEARCH_LIMIT);
        } else {
            Log.d(TAG, "Unknown uri to query: " + uri);
            throw new IllegalArgumentException("Unknown Uri: " + uri);
        }
    }

    /**
     * As the selected account, like the app's own search: the results are the ones YouTube picks for it. The query gets into the search
     * history as one made in the app does (see setOnSearched).
     */
    private Cursor search(String query, int limit) {
        MatrixCursor matrixCursor = new MatrixCursor(queryProjection);

        try {
            search(matrixCursor, query, limit);
        } catch (RuntimeException e) {
            // With the results so far
            Log.e(TAG, "Search failed: %s", e.getMessage());
        }

        Runnable onSearched = sOnSearched;

        if (onSearched != null) {
            onSearched.run();
        }

        return matrixCursor;
    }

    private void search(MatrixCursor matrixCursor, String query, int limit) {
        List<MediaGroup> searchRows = YouTubeServiceManager.instance().getContentService().getSearch(query);
        // Not a field: the system can ask for several searches at once, each on a thread of its own
        MediaGroup search = searchRows != null && !searchRows.isEmpty() ? searchRows.get(0) : null;

        if (search != null) {
            Log.d(TAG, "Search result received: " + search.getMediaItems());

            apply(matrixCursor, search, limit);
        } else {
            Log.e(TAG, "Search is empty");
        }
    }

    private void nextSearch(MatrixCursor cursor, MediaGroup search, int limit) {
        MediaGroup nextSearch = YouTubeServiceManager.instance().getContentService().continueGroup(search);

        if (nextSearch != null) {
            Log.d(TAG, "Next search result received: " + nextSearch.getMediaItems());

            apply(cursor, nextSearch, limit);
        } else {
            Log.e(TAG, "Next search is empty");
        }
    }

    private void apply(MatrixCursor matrixCursor, MediaGroup search, int limit) {
        List<MediaItem> mediaItems = search.getMediaItems();

        if (mediaItems != null) {
            int idx = 0;

            for (MediaItem mediaItem : mediaItems) {
                // Nothing to open otherwise, e.g. an item without even a title
                if (getIntentDataId(mediaItem) != null) {
                    matrixCursor.addRow(convertVideoIntoRow(mediaItem));
                }
                idx++;
            }

            if (idx < limit) {
                nextSearch(matrixCursor, search, limit - idx);
            }
        }
    }

    private SchedulerProvider getSchedulerProvider() {
        if (mSchedulerProvider == null) {
            mSchedulerProvider = new AppSchedulerProvider();
        }

        return mSchedulerProvider;
    }

    private CompositeDisposable getCompositeDisposable() {
        if (mDisposable == null) {
            mDisposable = new CompositeDisposable();
        }

        return mDisposable;
    }

    private Object[] convertVideoIntoRow(MediaItem mediaItem) {
        return new Object[] {
            mediaItem.getId(),
            mediaItem.getTitle(),
            mediaItem.getSecondTitle(),
            mediaItem.getCardImageUrl(),
            mediaItem.getContentType(),
            mediaItem.isLive(),
            mediaItem.getWidth(),
            mediaItem.getHeight(),
            mediaItem.getAudioChannelConfig(),
            mediaItem.getPurchasePrice(),
            mediaItem.getRentalPrice(),
            mediaItem.getRatingStyle(),
            mediaItem.getRatingScore(),
            mediaItem.getProductionDate(),
            mediaItem.getDurationMs(),
            "GLOBALSEARCH",
            getIntentDataId(mediaItem)
        };
    }

    /**
     * What SearchableActivity opens when the result is picked: the video's id, or the channel's. Not the item's number, which only the
     * process that searched knows: the system may have ended it by then, and the result opened nothing.
     */
    @Nullable
    private static String getIntentDataId(MediaItem mediaItem) {
        return mediaItem.getVideoId() != null ? mediaItem.getVideoId() : mediaItem.getChannelId();
    }

    @Nullable
    @Override
    public String getType(@NonNull Uri uri) {
        return null;
    }

    @Nullable
    @Override
    public Uri insert(@NonNull Uri uri, @Nullable ContentValues contentValues) {
        throw new UnsupportedOperationException("Insert is not implemented.");
    }

    @Override
    public int delete(@NonNull Uri uri, @Nullable String s, @Nullable String[] strings) {
        throw new UnsupportedOperationException("Delete is not implemented.");
    }

    @Override
    public int update(
            @NonNull Uri uri,
            @Nullable ContentValues contentValues,
            @Nullable String s,
            @Nullable String[] strings) {
        throw new UnsupportedOperationException("Update is not implemented.");
    }
}
