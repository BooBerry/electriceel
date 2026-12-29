package com.liskovsoft.leanbackassistant.channels;

import android.annotation.TargetApi;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.tv.TvContract;
import android.net.Uri;
import android.provider.BaseColumns;
import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;
import androidx.tvprovider.media.tv.Channel;
import androidx.tvprovider.media.tv.ChannelLogoUtils;
import androidx.tvprovider.media.tv.PreviewProgram;
import androidx.tvprovider.media.tv.TvContractCompat;
import androidx.tvprovider.media.tv.TvContractCompat.Channels;
import androidx.tvprovider.media.tv.WatchNextProgram;
import android.text.TextUtils;

import com.liskovsoft.leanbackassistant.media.CardProgress;
import com.liskovsoft.leanbackassistant.media.Clip;
import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.leanbackassistant.media.Playlist;
import com.liskovsoft.leanbackassistant.media.ThumbnailCheck;
import com.liskovsoft.leanbackassistant.media.WidescreenThumbnail;
import com.liskovsoft.leanbackassistant.media.scheduler.ClipData;
import com.liskovsoft.leanbackassistant.utils.AppUtil;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

@SuppressWarnings("RestrictedApi")
public class ChannelsProvider {
    private static final String TAG = ChannelsProvider.class.getSimpleName();
    private static final String SCHEME = "tvhomescreenchannels";
    private static final String APPS_LAUNCH_HOST = "com.google.android.tvhomescreenchannels";
    private static final String PLAY_VIDEO_ACTION_PATH = "playvideo";
    /**
     * Index into "WATCH_NEXT_MAP_PROJECTION" and if that changes, this should change too.
     */
    private static final int COLUMN_WATCH_NEXT_ID_INDEX = 0;
    private static final int COLUMN_WATCH_NEXT_INTERNAL_PROVIDER_ID_INDEX = 1;
    private static final int COLUMN_WATCH_NEXT_COLUMN_BROWSABLE_INDEX = 2;

    private static final String[] WATCH_NEXT_MAP_PROJECTION =
            {BaseColumns._ID, TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                    TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE};

    private static final Uri PREVIEW_PROGRAMS_CONTENT_URI =
            Uri.parse("content://android.media.tv/preview_program");

    @TargetApi(21)
    private static final String[] CHANNEL_COLUMNS = {
            TvContractCompat.Channels._ID,
            TvContractCompat.Channels.COLUMN_DISPLAY_NAME,
            TvContractCompat.Channels.COLUMN_BROWSABLE,
            TvContractCompat.Channels.COLUMN_SYSTEM_CHANNEL_KEY,
            TvContractCompat.Channels.COLUMN_INTERNAL_PROVIDER_ID
    };

    private static final String VIDEO_ID_KEY = "v"; // see ServiceHelper.videoIdToFullUrl
    private static final String[] PROGRAM_COLUMNS = {BaseColumns._ID, TvContractCompat.PreviewPrograms.COLUMN_INTENT_URI,
            TvContractCompat.PreviewPrograms.COLUMN_POSTER_ART_URI, TvContractCompat.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS};
    private static final int PROGRAM_ID_INDEX = 0;
    private static final int PROGRAM_INTENT_URI_INDEX = 1;
    private static final int PROGRAM_PICTURE_INDEX = 2;
    private static final int PROGRAM_POSITION_INDEX = 3;
    /**
     * What a card shows and opens (see isShown). Not its COLUMN_INTERNAL_PROVIDER_ID: YouTube may tell another one for the same video.
     */
    private static final String[] CARD_COLUMNS = {
            TvContractCompat.PreviewPrograms.COLUMN_INTENT_URI,
            TvContractCompat.PreviewPrograms.COLUMN_TITLE,
            TvContractCompat.PreviewPrograms.COLUMN_SHORT_DESCRIPTION,
            TvContractCompat.PreviewPrograms.COLUMN_DURATION_MILLIS,
            TvContractCompat.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            TvContractCompat.PreviewPrograms.COLUMN_LIVE,
            TvContractCompat.PreviewPrograms.COLUMN_POSTER_ART_URI,
            TvContractCompat.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO,
            TvContractCompat.PreviewPrograms.COLUMN_PREVIEW_VIDEO_URI,
            TvContractCompat.PreviewPrograms.COLUMN_WEIGHT};
    /**
     * Of CARD_COLUMNS: the card's place in its row, the highest first
     */
    private static final int CARD_WEIGHT_INDEX = CARD_COLUMNS.length - 1;
    /**
     * The rows' cards, and the ones the user added to Play Next: the launcher copied each there once
     */
    private static final Uri[] CARDS_CONTENT_URIS = {PREVIEW_PROGRAMS_CONTENT_URI, TvContractCompat.WatchNextPrograms.CONTENT_URI};
    /**
     * A row's cards are read, deleted and published again at once, not while the ones of a video left are updated (see updateProgress)
     */
    private static final Object PROGRAMS_LOCK = new Object();
    /**
     * The channels as this process wrote them last, by their ids: written again, with their logos, only when they change
     */
    private static final Map<Long, ContentValues> sChannelValues = new ConcurrentHashMap<>();

    private ChannelsProvider() {
    }

    static private String createInputId(Context context) {
        // TODO: tv input service component name
        ComponentName cName = new ComponentName(context, ChannelsProvider.class.getName());
        return TvContractCompat.buildInputId(cName);
    }

    /**
     * Writes a drawable as the channel logo.
     *
     * @param channelId  identifies the channel to write the logo.
     * @param drawableId resource to write as the channel logo. This must be a bitmap and not, say
     *                   a vector drawable.
     * @return false when it couldn't be
     */
    @WorkerThread
    static private boolean writeChannelLogo(Context context, long channelId, @DrawableRes int drawableId) {
        if (channelId != -1 && drawableId != -1) {
            Bitmap bitmap = BitmapFactory.decodeResource(context.getResources(), drawableId);
            return bitmap != null && ChannelLogoUtils.storeChannelLogo(context, channelId, bitmap);
        }

        return true;
    }

    @WorkerThread
    public static void addWatchNextContinue(Context context, ClipData clipData) {
        final String clipId = clipData.getClipId();
        final String contentId = clipData.getContentId();

        // Check if program "key" has already been added.
        boolean isProgramPresent = false;
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    TvContractCompat.WatchNextPrograms.CONTENT_URI, WATCH_NEXT_MAP_PROJECTION, null,
                    null, null);
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    if (!cursor.isNull(COLUMN_WATCH_NEXT_INTERNAL_PROVIDER_ID_INDEX)
                            && TextUtils.equals(clipId, cursor.getString(
                            COLUMN_WATCH_NEXT_INTERNAL_PROVIDER_ID_INDEX))) {
                        // Found a row that contains an equal COLUMN_INTERNAL_PROVIDER_ID.
                        long watchNextProgramId = cursor.getLong(COLUMN_WATCH_NEXT_ID_INDEX);
                        // If the clip exists in watch next programs, there are 2 cases:
                        // 1. The program was not removed by the user (browsable == 1) and we
                        // only need to update the existing info for that program
                        // 2. The program was removed by the user from watch next
                        // (browsable== 0), in which case we will first remove it from watch
                        // next database and then treat it as a new watch next program to be
                        // inserted.
                        if (cursor.getInt(COLUMN_WATCH_NEXT_COLUMN_BROWSABLE_INDEX) == 0) {
                            int rowsDeleted = context.getContentResolver().delete(
                                    TvContractCompat.buildWatchNextProgramUri(
                                            watchNextProgramId), null,
                                    null);
                            if (rowsDeleted < 1) {
                                Log.e(TAG, "Delete program failed");
                            }
                        } else {
                            WatchNextProgram existingProgram = WatchNextProgram.fromCursor(
                                    cursor);
                            // Updating the following columns since when a program is added
                            // manually through the launcher interface to the WatchNext row:
                            // 1. watchNextType is set to WATCH_NEXT_TYPE_WATCHLIST which
                            // should be changed to WATCH_NEXT_TYPE_CONTINUE when at least 1
                            // minute of the video is played.
                            // 2. The duration may not have been set for the programs in a
                            // channel row since the video wasn't processed then to set this
                            // column. Also setting lastPlaybackPosition to maintain the
                            // correct progressBar upon returning to the launcher.
                            WatchNextProgram.Builder builder = new WatchNextProgram.Builder(
                                    existingProgram)
                                    .setWatchNextType(TvContractCompat.WatchNextPrograms
                                            .WATCH_NEXT_TYPE_CONTINUE)
                                    .setLastPlaybackPositionMillis((int) clipData.getProgress())
                                    .setDurationMillis((int) clipData.getDuration());
                            ContentValues contentValues = builder.build().toContentValues();
                            Uri watchNextProgramUri = TvContractCompat.buildWatchNextProgramUri(
                                    watchNextProgramId);
                            int rowsUpdated = context.getContentResolver().update(
                                    watchNextProgramUri,
                                    contentValues, null, null);
                            if (rowsUpdated < 1) {
                                Log.e(TAG, "Update program failed");
                            }
                            isProgramPresent = true;
                        }
                    }
                }
            }
            if (!isProgramPresent) {
                WatchNextProgram.Builder builder = new WatchNextProgram.Builder();
                builder.setType(TvContractCompat.WatchNextPrograms.TYPE_CLIP)
                        .setWatchNextType(
                                TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                        .setLastEngagementTimeUtcMillis(System.currentTimeMillis())
                        .setTitle(clipData.getTitle())
                        .setDescription(clipData.getDescription())
                        .setPosterArtUri(Uri.parse(clipData.getCardImageUrl()))
                        .setIntentUri(Uri.parse(SCHEME + "://" + APPS_LAUNCH_HOST
                                + "/" + PLAY_VIDEO_ACTION_PATH + "/" + clipId))
                        .setInternalProviderId(clipId)
                        // Setting the contentId to avoid having duplicate programs with the same
                        // content added to the watch next row (The launcher will use the contentId
                        // to detect duplicates). Note that, programs of different channels can
                        // still point to the same content i.e. their contentId can be the same.
                        .setContentId(contentId)
                        .setLastPlaybackPositionMillis((int) clipData.getProgress())
                        .setDurationMillis((int) clipData.getDuration());
                ContentValues contentValues = builder.build().toContentValues();
                Uri programUri = context.getContentResolver().insert(
                        TvContractCompat.WatchNextPrograms.CONTENT_URI, contentValues);
                if (programUri == null || programUri.equals(Uri.EMPTY)) {
                    Log.e(TAG, "Insert watch next program failed");
                }
            }

            // TODO: update api
            //SampleContentDb.getInstance(context).updateClipProgress(clipId, clipData.getProgress());
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    @WorkerThread
    public static void deleteWatchNextContinue(Context context, String clipId) {
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    TvContractCompat.WatchNextPrograms.CONTENT_URI, WATCH_NEXT_MAP_PROJECTION, null,
                    null, null);
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    if (!cursor.isNull(COLUMN_WATCH_NEXT_INTERNAL_PROVIDER_ID_INDEX)
                            && TextUtils.equals(clipId, cursor.getString(
                            COLUMN_WATCH_NEXT_INTERNAL_PROVIDER_ID_INDEX))) {
                        long watchNextProgramId = cursor.getLong(COLUMN_WATCH_NEXT_ID_INDEX);
                        int rowsDeleted = context.getContentResolver().delete(
                                TvContractCompat.buildWatchNextProgramUri(watchNextProgramId), null,
                                null);
                        if (rowsDeleted < 1) {
                            Log.e(TAG, "Delete program failed");
                        }

                        // TODO: delete api
                        //SampleContentDb.getInstance(context).deleteClipProgress(clipId);
                    }
                }
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    @WorkerThread
    public static void createOrUpdateChannel(Context context, Playlist playlist) {
        long publishedId = playlist.getPublishedId();

        if (publishedId != -1) {
            Log.d(TAG, "Oops: channel already published. Doing update instead... publishedId: " + publishedId);
            updateChannel(context, playlist);
            //addClipsToChannel(context, publishedId, Helpers.isGoogleTVLauncher(context) || channel.isBrowsable() ? playlist.getClips() : Collections.emptyList());
            updateClips(context, publishedId, playlist);
            return;
        }

        Channel channel = findChannelByProviderId(context, playlist.getPlaylistId());

        if (channel != null) {
            Log.d(TAG, "Oops: channel already published but not memorized by the app. Doing update instead... foundId: " + channel.getId());
            playlist.setPublishedId(channel.getId());
            updateChannel(context, playlist);
            //addClipsToChannel(context, channel.getId(), Helpers.isGoogleTVLauncher(context) || channel.isBrowsable() ? playlist.getClips() : Collections.emptyList());
            updateClips(context, channel.getId(), playlist);
            return;
        }

        Log.d(TAG, "Creating channel: " + playlist.getName());

        long channelId = createChannel(context, playlist);

        // The channels are disabled by default (don't populate to save resources)
        //addClipsToChannel(context, channelId, Collections.emptyList());
        updateClips(context, channelId, playlist);
    }

    private static void updateClips(Context context, long channelId, Playlist playlist) {
        List<Clip> clips = playlist.getClips();

        // Null: they aren't known (e.g. offline)
        if (clips != null && clips.isEmpty() && playlist.isShownEmpty() && channelId != -1) {
            Log.d(TAG, "The channel has no videos anymore: " + playlist.getName());

            synchronized (PROGRAMS_LOCK) {
                cleanupChannel(context, channelId);
            }

            return;
        }

        addClipsToChannel(context, channelId, clips, playlist.getAccountId());
    }

    private static long createChannel(Context context, Playlist playlist) {
        ContentValues values = createChannelBuilder(context, playlist).build().toContentValues();

        Uri channelUri = null;

        try {
            channelUri = context.getContentResolver().insert(Channels.CONTENT_URI, values);
        } catch (Exception e) { // channels not supported
            Log.e(TAG, e.getMessage());
            e.printStackTrace();
        }

        if (channelUri == null || channelUri.equals(Uri.EMPTY)) {
            Log.e(TAG, "Insert channel failed");
            return -1;
        }

        long channelId = ContentUris.parseId(channelUri);

        playlist.setPublishedId(channelId);

        // Else the next update writes them again
        if (writeChannelLogo(context, channelId, playlist.getLogoResId())) {
            sChannelValues.put(channelId, values);
        }

        // Google TV fix (no dialog to enable the channels)
        if (playlist.isDefault()) {
            TvContractCompat.requestChannelBrowsable(context, channelId);
        }

        return channelId;
    }

    /**
     * In place of the ones it has. Left as it is when it shows them already: the launcher loads a row published again anew, and it's mostly
     * the same as a few minutes before.
     *
     * @param accountId whose channel it is (see Playlist.getAccountId)
     */
    @WorkerThread
    @VisibleForTesting
    static void addClipsToChannel(Context context, long channelId, List<Clip> clips, @Nullable String accountId) {
        if (channelId == -1) {
            Log.d(TAG, "Cant add clips: channelId == -1");
            return;
        }

        if (clips == null || clips.isEmpty()) {
            Log.d(TAG, "Cant add clips: clips null or empty");
            return;
        }

        // Before the row is emptied: its hq720s are asked of i.ytimg.com (see WidescreenThumbnail#ofHighRes), and the launcher would
        // show it part empty meanwhile
        List<String> cardUrls = new ArrayList<>(clips.size());

        for (Clip clip : clips) {
            cardUrls.add(clip.getCardImageUrl());
        }

        cardUrls = WidescreenThumbnail.ofHighRes(cardUrls, ThumbnailCheck.INSTANCE);

        // Not with the lock: a video left meanwhile is shown at once
        CardPictures.INSTANCE.download(context, cardUrls, getBars(getProgresses(context, channelId, clips)));

        synchronized (PROGRAMS_LOCK) {
            List<CardProgress> progresses = getProgresses(context, channelId, clips);
            List<ClipProgress> bars = getBars(progresses);
            Map<Clip, ContentValues> programs = new LinkedHashMap<>();

            int weight = clips.size();
            for (int i = 0; i < clips.size(); ++i, --weight) {
                Clip clip = clips.get(i);

                if (canPublish(clip)) {
                    Uri picture = CardPictures.get(context, cardUrls.get(i), bars.get(i));
                    programs.put(clip, createProgramBuilder(context, clip, picture, accountId, progresses.get(i))
                            .setWeight(weight)
                            .setChannelId(channelId)
                            .build().toContentValues());
                }
            }

            if (isShown(context, channelId, programs.values())) {
                Log.d(TAG, "The channel shows its videos already: " + channelId);
                return;
            }

            cleanupChannel(context, channelId);

            for (Entry<Clip, ContentValues> program : programs.entrySet()) {
                publishProgram(context, program.getKey(), program.getValue());
            }
        }
    }

    /**
     * @param programs the cards the channel is to have, in their order
     * @return it has them, in the same order. False when that can't be read.
     */
    private static boolean isShown(Context context, long channelId, Collection<ContentValues> programs) {
        List<String[]> cards = new ArrayList<>();

        try (Cursor cursor = context.getContentResolver().query(
                TvContractCompat.buildPreviewProgramsUriForChannel(channelId), CARD_COLUMNS, null, null, null)) {
            if (cursor == null || cursor.getCount() != programs.size()) {
                return false;
            }

            while (cursor.moveToNext()) {
                String[] card = new String[CARD_COLUMNS.length];

                for (int i = 0; i < card.length; i++) {
                    card[i] = cursor.getString(i);
                }

                cards.add(card);
            }
        } catch (RuntimeException e) { // channels not supported
            Log.e(TAG, "Can't read the programs: %s", e.getMessage());
            return false;
        }

        // The provider tells no order
        Collections.sort(cards, (card1, card2) ->
                Integer.compare(Helpers.parseInt(card2[CARD_WEIGHT_INDEX]), Helpers.parseInt(card1[CARD_WEIGHT_INDEX])));
        Iterator<String[]> card = cards.iterator();

        for (ContentValues program : programs) {
            if (!isSameCard(card.next(), program)) {
                return false;
            }
        }

        return true;
    }

    /**
     * @param card its CARD_COLUMNS
     */
    private static boolean isSameCard(String[] card, ContentValues program) {
        for (int i = 0; i < CARD_COLUMNS.length; i++) {
            if (i != CARD_WEIGHT_INDEX && !TextUtils.equals(getShownValue(card[i]), getShownValue(program.getAsString(CARD_COLUMNS[i])))) {
                return false;
            }
        }

        return true;
    }

    /**
     * Not told and told as none are the same (e.g. no place, and the place 0 of a card whose bar is in its picture)
     */
    @Nullable
    private static String getShownValue(@Nullable String value) {
        return value == null || value.isEmpty() || value.equals("0") ? null : value;
    }

    /**
     * @return of each clip, null for one without: what its card shows now, and what the row tells
     */
    private static List<CardProgress> getProgresses(Context context, long channelId, List<Clip> clips) {
        Map<String, CardProgress> shownProgress = getShownProgress(context, channelId);
        List<CardProgress> result = new ArrayList<>(clips.size());

        for (Clip clip : clips) {
            result.add(clip.getProgress() != null ? CardProgress.update(shownProgress.get(clip.getVideoUrl()), clip.getProgress()) : null);
        }

        return result;
    }

    private static List<ClipProgress> getBars(List<CardProgress> progresses) {
        List<ClipProgress> result = new ArrayList<>(progresses.size());

        for (CardProgress progress : progresses) {
            result.add(progress != null ? progress.getShown() : null);
        }

        return result;
    }

    /**
     * @return of each card of the channel, by its url
     */
    private static Map<String, CardProgress> getShownProgress(Context context, long channelId) {
        Map<String, CardProgress> result = new HashMap<>();

        Uri cardsUri = TvContractCompat.buildPreviewProgramsUriForChannel(channelId);
        visitPrograms(context, cardsUri, (programUri, intentUri, picture, positionMs) -> {
            Intent intent = parseIntent(intentUri);
            CardProgress progress = CardProgress.from(intent);

            if (progress != null) {
                result.put(intent.getDataString(), progress);
            }
        });

        return result;
    }

    /**
     * The videos were just left: their cards show it at once, not once YouTube tells it with the row
     *
     * @param accountId only on the channels of the account they were played as (see AccountChannels.getId)
     * @param progress of each video, by its id
     */
    @WorkerThread
    public static void updateProgress(Context context, String accountId, Map<String, ClipProgress> progress) {
        updateCards(context, accountId, progress.keySet(), (videoId, shown) -> shown.withPlayer(progress.get(videoId)));
    }

    /**
     * The videos were taken out of the history: YouTube may never have told a place of them with the row, so it can't tell that it's gone
     *
     * @param accountId only on the channels of the account whose history it is (see AccountChannels.getId)
     * @param videoIds null for every video
     */
    @WorkerThread
    public static void removeProgress(Context context, String accountId, @Nullable Collection<String> videoIds) {
        long timeMs = System.currentTimeMillis();
        updateCards(context, accountId, videoIds, (videoId, shown) -> shown.notWatched(timeMs));
    }

    private interface CardUpdater {
        CardProgress update(String videoId, CardProgress shown);
    }

    /**
     * @param videoIds null for every video
     */
    private static void updateCards(Context context, String accountId, @Nullable Collection<String> videoIds, CardUpdater updater) {
        List<String> cardUrls = new ArrayList<>();
        List<ClipProgress> bars = new ArrayList<>();

        synchronized (PROGRAMS_LOCK) {
            for (Uri cardsUri : CARDS_CONTENT_URIS) {
                visitCards(context, cardsUri, accountId, videoIds, (programUri, intent, picture, videoId, shown) -> {
                    CardProgress progress = updater.update(videoId, shown);
                    updateProgram(context, programUri, createValues(context, intent, picture, progress));
                    cardUrls.add(CardPictures.getUrl(context, picture));
                    bars.add(progress.getShown());
                });
            }
        }

        // Once every card has its place: the app may be exiting, that doesn't wait for a download
        if (CardPictures.INSTANCE.download(context, cardUrls, bars)) {
            synchronized (PROGRAMS_LOCK) {
                for (Uri cardsUri : CARDS_CONTENT_URIS) {
                    visitCards(context, cardsUri, accountId, videoIds, (programUri, intent, picture, videoId, shown) ->
                            updateProgram(context, programUri, createValues(context, intent, picture, shown)));
                }
            }
        }
    }

    private interface CardVisitor {
        void onCard(Uri programUri, Intent intent, @Nullable String picture, String videoId, CardProgress shown);
    }

    /**
     * @param accountId only on the account's channels
     * @param videoIds null for every video
     */
    private static void visitCards(Context context, Uri programsUri, String accountId, @Nullable Collection<String> videoIds,
                                   CardVisitor visitor) {
        visitPrograms(context, programsUri, (programUri, intentUri, picture, positionMs) -> {
            // Most cards are of other videos: only the ones asked for are parsed
            if (videoIds != null && Helpers.findFirst(videoIds, intentUri::contains) == null) {
                return;
            }

            Intent intent = parseIntent(intentUri);
            CardProgress shown = CardProgress.from(intent);

            if (shown == null || !accountId.equals(intent.getStringExtra(AppUtil.ATV_ACCOUNT_ID)) || intent.getData() == null) {
                return;
            }

            String videoId = intent.getData().getQueryParameter(VIDEO_ID_KEY);

            if (videoId != null && (videoIds == null || videoIds.contains(videoId))) {
                visitor.onCard(programUri, intent, picture, videoId, shown);
            }
        });
    }

    /**
     * A card has its bar in its picture, or a place the launcher draws one from: never both. Google's draws none in the rows, but one in
     * Play Next, and a card added there comes with its picture and its place (its 7.7.15).
     *
     * @param intent the card's
     * @param picture the card's till now, null for a card without one. The launcher may still show it for a moment: after one with a bar no
     * place is told, the next update does it.
     */
    private static ContentValues createValues(Context context, Intent intent, @Nullable String picture, CardProgress progress) {
        progress.putTo(intent);
        ClipProgress shown = progress.getShown();
        Uri newPicture = CardPictures.get(context, CardPictures.getUrl(context, picture), shown);
        boolean hasBar = CardPictures.hasBar(context, newPicture) || picture != null && CardPictures.hasBar(context, Uri.parse(picture));

        ContentValues values = new ContentValues();
        values.put(TvContractCompat.PreviewPrograms.COLUMN_INTENT_URI, intent.toUri(Intent.URI_INTENT_SCHEME));
        values.put(TvContractCompat.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, hasBar ? 0 : (int) shown.getPositionMs());

        // The player's: the row may not tell one
        if (shown.durationMs > 0) {
            values.put(TvContractCompat.PreviewPrograms.COLUMN_DURATION_MILLIS, (int) shown.durationMs);
        }

        if (newPicture != null) {
            values.put(TvContractCompat.PreviewPrograms.COLUMN_POSTER_ART_URI, newPicture.toString());
        }

        return values;
    }

    private static void updateProgram(Context context, Uri programUri, ContentValues values) {
        int rowsUpdated = context.getContentResolver().update(programUri, values, null, null);

        if (rowsUpdated < 1) {
            Log.e(TAG, "Update program failed");
        }
    }

    /**
     * The cards the user added to Play Next: they get the place YouTube tells with the rows, e.g. of another device. The player's they
     * have already (see updateProgress). Only the ones that change are written: the launcher shows the row again.
     *
     * @return the picture of one has no bar anymore, and its place isn't told yet (see createValues): to be called again once the launcher
     * shows it
     */
    @WorkerThread
    static boolean updatePlayNext(Context context) {
        boolean[] isPlaceLeft = {false};

        synchronized (PROGRAMS_LOCK) {
            visitPrograms(context, TvContractCompat.WatchNextPrograms.CONTENT_URI, (programUri, intentUri, picture, positionMs) -> {
                Intent intent = parseIntent(intentUri);
                CardProgress shown = CardProgress.from(intent);

                if (shown == null) {
                    return;
                }

                CardProgress progress = updateFromRows(context, intent, shown);
                ContentValues values = createValues(context, intent, picture, progress);
                String newPicture = values.getAsString(TvContractCompat.PreviewPrograms.COLUMN_POSTER_ART_URI);
                int newPositionMs = values.getAsInteger(TvContractCompat.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS);

                if (progress.getYouTube() != shown.getYouTube() || !TextUtils.equals(picture, newPicture) || positionMs != newPositionMs) {
                    updateProgram(context, programUri, values);
                }

                if (newPositionMs == 0 && progress.getShown().getPositionMs() > 0 && newPicture != null
                        && !CardPictures.hasBar(context, Uri.parse(newPicture))) {
                    isPlaceLeft[0] = true;
                }
            });
        }

        return isPlaceLeft[0];
    }

    /**
     * @param shown of a card that isn't of a row
     * @return with the place YouTube told last with a row of its account. Not every row tells it.
     */
    private static CardProgress updateFromRows(Context context, Intent intent, CardProgress shown) {
        String accountId = intent.getStringExtra(AppUtil.ATV_ACCOUNT_ID);
        String videoId = intent.getData() != null ? intent.getData().getQueryParameter(VIDEO_ID_KEY) : null;
        CardProgress[] result = {shown};

        if (accountId != null && videoId != null) {
            Set<String> videoIds = Collections.singleton(videoId);
            visitCards(context, PREVIEW_PROGRAMS_CONTENT_URI, accountId, videoIds, (programUri, card, picture, id, inRow) -> {
                ClipProgress youTube = inRow.getYouTube();

                if (youTube.getPositionMs() > 0 && youTube.timeMs > result[0].getYouTube().timeMs) {
                    result[0] = CardProgress.update(result[0], youTube);
                }
            });
        }

        return result[0];
    }

    /**
     * The thumbnails kept for the pictures (see CardPictures) of cards that are gone
     */
    @WorkerThread
    static void deleteUnusedPictures(Context context) {
        if (CardPictures.isEmpty(context)) {
            return;
        }

        synchronized (PROGRAMS_LOCK) {
            Set<String> pictures = new HashSet<>();
            ProgramVisitor visitor = (programUri, intentUri, picture, positionMs) -> {
                if (picture != null) {
                    pictures.add(picture);
                }
            };

            // Play Next too: a card added there has its picture, and may be gone from its row
            if (visitPrograms(context, PREVIEW_PROGRAMS_CONTENT_URI, visitor)
                    && visitPrograms(context, TvContractCompat.WatchNextPrograms.CONTENT_URI, visitor)) {
                CardPictures.deleteUnused(context, pictures);
            }
        }
    }

    private interface ProgramVisitor {
        /**
         * @param positionMs the place the launcher is told, 0 for none (see createValues)
         */
        void onProgram(Uri programUri, String intentUri, @Nullable String picture, int positionMs);
    }

    /**
     * The app's own: the provider gives no others
     *
     * @return false when they can't be read
     */
    private static boolean visitPrograms(Context context, Uri programsUri, ProgramVisitor visitor) {
        try (Cursor cursor = context.getContentResolver().query(programsUri, PROGRAM_COLUMNS, null, null, null)) {
            if (cursor == null) {
                return false;
            }

            // Not of a channel (see TvContractCompat#buildPreviewProgramsUriForChannel)
            Uri allProgramsUri = programsUri.buildUpon().clearQuery().build();

            while (cursor.moveToNext()) {
                String intentUri = cursor.getString(PROGRAM_INTENT_URI_INDEX);

                if (intentUri != null) {
                    visitor.onProgram(ContentUris.withAppendedId(allProgramsUri, cursor.getLong(PROGRAM_ID_INDEX)), intentUri,
                            cursor.getString(PROGRAM_PICTURE_INDEX), cursor.getInt(PROGRAM_POSITION_INDEX));
                }
            }

            return true;
        } catch (RuntimeException e) { // channels not supported
            Log.e(TAG, "Can't read the programs: %s", e.getMessage());
            return false;
        }
    }

    @Nullable
    private static Intent parseIntent(String intentUri) {
        try {
            return Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private static void cleanupChannel(Context context, long channelId) {
        context.getContentResolver().delete(TvContractCompat.buildPreviewProgramsUriForChannel(channelId), null, null);
    }

    @WorkerThread
    private static void updateChannel(Context context, Playlist playlist) {
        long channelId = playlist.getPublishedId();

        if (channelId == -1) {
            Log.d(TAG, "Error: channel not published yet: " + channelId);
            return;
        }

        ContentValues values = createChannelBuilder(context, playlist).build().toContentValues();

        if (values.equals(sChannelValues.get(channelId))) {
            return;
        }

        boolean isLogoWritten = writeChannelLogo(context, channelId, playlist.getLogoResId());

        int rowsUpdated = context.getContentResolver().update(TvContractCompat.buildChannelUri(channelId), values, null, null);

        if (rowsUpdated < 1) {
            Log.e(TAG, "Update channel failed");
        } else {
            Log.d(TAG, "Channel updated " + playlist.getName());

            if (isLogoWritten) {
                sChannelValues.put(channelId, values);
            }
        }
    }

    @WorkerThread
    public static void deleteAllChannels(Context context) {
         visitChannels(context, (Channel channel) -> {
             deleteChannel(context, channel.getId());
             return true;
         });
    }

    /**
     * Deletes the channels of the app, except the given ones
     */
    @WorkerThread
    public static void deleteChannelsExcept(Context context, Set<String> keptProviderIds) {
        visitChannels(context, (Channel channel) -> {
            String providerId = channel.getInternalProviderId();

            if (!keptProviderIds.contains(providerId)) {
                Log.d(TAG, "Channel deleted. ProviderId: " + providerId);
                deleteChannel(context, channel.getId());
            }

            return true; // continue visiting
        });
    }

    @WorkerThread
    public static void deleteChannel(Context context, long channelId) {
        if (channelId == -1) {
            Log.d(TAG, "Invalid channel id " + channelId);
            return;
        }

        int rowsDeleted = context.getContentResolver().delete(
                TvContractCompat.buildChannelUri(channelId), null, null);
        if (rowsDeleted < 1) {
            Log.e(TAG, "Delete channel failed");
        }
    }

    @WorkerThread
    public static void deleteProgram(Context context, Clip clip) {
        deleteProgram(context, clip.getProgramId());
    }

    @WorkerThread
    private static void deleteProgram(Context context, long programId) {
        int rowsDeleted = context.getContentResolver().delete(
                TvContractCompat.buildPreviewProgramUri(programId), null, null);
        if (rowsDeleted < 1) {
            Log.e(TAG, "Delete program failed");
        }
    }

    private static boolean canPublish(Clip clip) {
        if (clip.getProgramId() != -1) {
            Log.e(TAG, "Clip already published. Skipping...");
            return false;
        }

        if (clip.getVideoUrl() == null) {
            // Seems like this is an ads
            Log.e(TAG, "Clip doesn't contain url. Skipping...");
            return false;
        }

        return true;
    }

    private static void publishProgram(Context context, Clip clip, ContentValues values) {
        Uri programUri = null;

        try {
            programUri = context.getContentResolver().insert(PREVIEW_PROGRAMS_CONTENT_URI, values);
        } catch (Exception e) {
            Log.e(TAG, e.getMessage());
            e.printStackTrace();
        }

        if (programUri == null || programUri.equals(Uri.EMPTY)) {
            Log.e(TAG, "Insert program failed");
            return;
        }

        clip.setProgramId(ContentUris.parseId(programUri));
    }

    static String decodeVideoId(Uri uri) {
        List<String> paths = uri.getPathSegments();
        if (paths.size() == 2 && TextUtils.equals(paths.get(0), PLAY_VIDEO_ACTION_PATH)) {
            return paths.get(1);
        }

        return new String();
    }

    @WorkerThread
    static void setProgramViewCount(Context context, long programId, int numberOfViews) {
        Uri programUri = TvContractCompat.buildPreviewProgramUri(programId);
        try (Cursor cursor = context.getContentResolver().query(programUri, null, null, null,
                null)) {
            if (!cursor.moveToFirst()) {
                return;
            }
            PreviewProgram existingProgram = PreviewProgram.fromCursor(cursor);
            PreviewProgram.Builder builder = new PreviewProgram.Builder(existingProgram)
                    .setInteractionCount(numberOfViews)
                    .setInteractionType(TvContractCompat.PreviewProgramColumns
                            .INTERACTION_TYPE_VIEWS);
            int rowsUpdated = context.getContentResolver().update(
                    TvContractCompat.buildPreviewProgramUri(programId),
                    builder.build().toContentValues(), null, null);
            if (rowsUpdated != 1) {
                Log.e(TAG, "Update program failed");
            }
        }
    }

    /**
     * @param picture the clip's, or a sharper one (see WidescreenThumbnail#ofHighRes), with its bar where it needs one (see CardPictures)
     * @param accountId whose channel it is (see Playlist.getAccountId)
     */
    private static PreviewProgram.Builder createProgramBuilder(Context context, Clip clip, @Nullable Uri picture,
                                                               @Nullable String accountId, @Nullable CardProgress progress) {
        return createProgramBuilder(new PreviewProgram.Builder(), context, clip, picture, accountId, progress);
    }

    private static PreviewProgram.Builder createProgramBuilder(PreviewProgram.Builder baseBuilder, Context context, Clip clip,
                                                               @Nullable Uri picture, @Nullable String accountId,
                                                               @Nullable CardProgress progress) {
        Uri previewUri = clip.getPreviewVideoUrl() == null ? null : Uri.parse(clip.getPreviewVideoUrl());

        baseBuilder
            .setTitle(clip.getTitle())
            .setDescription(clip.getDescription())
            .setDurationMillis((int) clip.getDurationMs())
            .setLive(clip.isLive())
            .setPosterArtUri(picture)
            .setIntent(AppUtil.getInstance(context).createChannelIntent(clip.getVideoUrl(), accountId, progress))
            .setPreviewVideoUri(previewUri)
            .setInternalProviderId(clip.getClipId())
            .setContentId(clip.getContentId())
            .setThumbnailAspectRatio(clip.getAspectRatio())
            .setPosterArtAspectRatio(clip.getAspectRatio())
            .setType(TvContractCompat.PreviewPrograms.TYPE_MOVIE);

        ClipProgress shown = progress != null ? progress.getShown() : null;

        if (shown != null && shown.getPositionMs() > 0) {
            // Both the player's or both YouTube's: the bar is one over the other
            baseBuilder.setDurationMillis((int) shown.durationMs);

            // Not both bars (see createValues)
            if (!CardPictures.hasBar(context, picture)) {
                baseBuilder.setLastPlaybackPositionMillis((int) shown.getPositionMs());
            }
        }

        return baseBuilder;
    }

    private static Channel.Builder createChannelBuilder(Context context, Playlist playlist) {
        Channel.Builder builder = new Channel.Builder()
                .setDisplayName(playlist.getName())
                .setDescription(playlist.getDescription())
                .setType(TvContractCompat.Channels.TYPE_PREVIEW)
                .setInputId(createInputId(context))
                .setAppLinkIntent(AppUtil.getInstance(context).createChannelIntent(playlist.getPlaylistUrl(), playlist.getAccountId(), null))
                .setSystemChannelKey(playlist.getChannelKey())
                .setInternalProviderId(playlist.getPlaylistId());

        return builder;
    }

    /**
     * Not robust way because its behavior depends on current locale
     */
    private static long findChannelByName(Context context, String name) {
        final AtomicLong channelId = new AtomicLong(-1);

        visitChannels(context, (Channel channel) -> {
            if (name.equals(channel.getDisplayName())) {
                if (channelId.get() == -1) {
                    Log.d(TAG, "Channel found. DisplayName: " + name);
                    channelId.set(channel.getId());
                } else {
                    Log.d(TAG, "Duplicate channel deleted. DisplayName: " + name);
                    deleteChannel(context, channel.getId());
                }
            }

            return true; // continue visiting
        });

        return channelId.get();
    }

    private static Channel findChannelByProviderId(Context context, String providerId) {
        final AtomicReference<Channel> myChannel = new AtomicReference<>(null);

        visitChannels(context, (Channel channel) -> {
            if (providerId.equals(channel.getInternalProviderId())) {
                if (myChannel.get() == null) {
                    Log.d(TAG, "Channel found. ProviderId: " + providerId);
                    myChannel.set(channel);
                } else {
                    Log.d(TAG, "Duplicate channel deleted. ProviderId: " + providerId);
                    deleteChannel(context, channel.getId());
                }
            }

            return true; // continue visiting
        });

        return myChannel.get();
    }

    private static long findChannelByChannelKey(Context context, String channelKey) {
        final AtomicLong channelId = new AtomicLong(-1);

        visitChannels(context, (Channel channel) -> {
            if (channelKey.equals(channel.getSystemChannelKey())) {
                if (channelId.get() == -1) {
                    Log.d(TAG, "Channel found. ProviderId: " + channelKey);
                    channelId.set(channel.getId());
                } else {
                    Log.d(TAG, "Duplicate channel deleted. ProviderId: " + channelKey);
                    deleteChannel(context, channel.getId());
                }
            }

            return true; // continue visiting
        });

        return channelId.get();
    }

    private interface ChannelVisitor {
        boolean onChannel(Channel channel);
    }
    
    private static void visitChannels(Context context, ChannelVisitor visitor) {
        Cursor cursor = context.getContentResolver().query(
                TvContractCompat.Channels.CONTENT_URI,
                CHANNEL_COLUMNS,
                null,
                null,
                null
        );

        if (cursor != null) {
            try {
                if (cursor.moveToFirst()) {
                    do {
                        Channel channel = Channel.fromCursor(cursor);
                        Log.d(TAG, "visitChannels. Channel found: " + channel);
                        boolean continueVisiting = visitor.onChannel(channel);

                        if (!continueVisiting) {
                            break;
                        }
                    } while (cursor.moveToNext());
                }
            } finally {
                cursor.close();
            }

        }
    }
}
