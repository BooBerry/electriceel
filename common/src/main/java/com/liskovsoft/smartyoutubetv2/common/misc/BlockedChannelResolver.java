package com.liskovsoft.smartyoutubetv2.common.misc;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.TextUtils;
import android.util.Pair;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.prefs.BlockedChannelData;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.reactivex.Completable;
import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.schedulers.Schedulers;

/**
 * Gives every blocked channel its id and its avatar (see BlockedChannelData).<br/>
 * A channel blocked by its name alone matches only that exact name: once the channel is renamed it isn't blocked any more, and the
 * Blocked channels section can't show its avatar or open it. That's a channel blocked from a card without the id (e.g. of Home)
 * whose lookup failed, from the card of a playlist (its page's "VL..." id), by a version before the ids, or synced from one.<br/>
 * In the background, from the start of the app and whenever the list changes: by the video it was blocked from (see
 * BlockedChannelManager.block) while that lookup hasn't answered, otherwise by a signed-out channel search for its name, when
 * exactly one channel found has that name. A name no channel has now was mostly renamed: the top channel found takes its place,
 * under its new name, when that name is the old one but for a letter added or left out (e.g. "SundeePlus" renamed "SSundeePlus")
 * and no other channel found is that close (see findRenamed). Not one that merely looks alike: that would block another channel.
 * A name no channel has (e.g. deleted since) or several do stays blocked by the name, is marked so (see getStatus), and is
 * searched again a week later.<br/>
 * The avatars come from the same search: the one of the channel of the blocked id among the channels found. Only once the section
 * was shown: a channel's avatar is searched for nowhere else.<br/>
 * A few lookups at a time, the next ones a minute later: a long list (e.g. of a version before the ids) isn't a burst of searches.<br/>
 * What's found is kept on the device, not synced: the ids reach the other devices with the list, which find the avatars themselves.
 * Used on the main thread.
 */
public class BlockedChannelResolver {
    private static final String TAG = BlockedChannelResolver.class.getSimpleName();
    /**
     * Has its id, or hasn't been searched yet
     */
    public static final int STATUS_NONE = 0;
    /**
     * No channel found has the name
     */
    public static final int STATUS_NOT_FOUND = 1;
    /**
     * Several channels found have the name
     */
    public static final int STATUS_SEVERAL = 2;
    private static final String LOOKUPS_FILE = "blocked_channels/lookups.tsv";
    private static final String AVATAR_LINE = "avatar";
    private static final String PENDING_LINE = "pending";
    // The statuses of the searches before the renamed channels were found ("status" lines) are dropped: searched again at once
    private static final String STATUS_LINE = "check";
    private static final long DAY_MS = 24 * 60 * 60 * 1_000L;
    private static final long RECHECK_MS = 7 * DAY_MS;
    private static final long AVATAR_REFRESH_MS = 30 * DAY_MS;
    private static final long RESOLVE_DELAY_MS = 1_000;
    private static final long NEXT_PASS_DELAY_MS = 60_000;
    private static final long SAVE_DELAY_MS = 2_000;
    private static final int MAX_PARALLEL_LOOKUPS = 2;
    private static final int MAX_LOOKUPS_PER_PASS = 20;
    // Of a name a renamed channel had (see isCloseName): a shorter one with a letter more or less is another word
    private static final int MIN_RENAMED_LENGTH = 5;
    // The search failed: neither found nor not found
    private static final List<MediaItem> SEARCH_FAILED = new ArrayList<>();
    @SuppressLint("StaticFieldLeak")
    private static BlockedChannelResolver sInstance;
    private final Context mContext;
    private final File mLookupsFile;
    private ChannelSearch mChannelSearch;
    private VideoLookup mVideoLookup;
    // Channel id -> its avatar (its url null when the search didn't find the channel)
    private final Map<String, Avatar> mAvatars = new HashMap<>();
    // The name (see toKey) of a channel blocked without its id -> the video it was blocked from
    private final Map<String, String> mPendingVideoIds = new HashMap<>();
    // The name (see toKey) of a channel blocked without its id -> what the last search for it found
    private final Map<String, Check> mChecks = new HashMap<>();
    // The videos looked up since the start: again at the next one, the name is searched meanwhile
    private final Set<String> mTriedVideoIds = new HashSet<>();
    private final List<Runnable> mListeners = new ArrayList<>();
    // Re-blocked by the name before the file was read: its status of before isn't restored
    private final Set<String> mClearedKeys = new HashSet<>();
    private final Runnable mResolve = this::resolve;
    private final Runnable mSave = this::save;
    private boolean mIsRestored;
    private boolean mResolveWhenRestored;
    // Giving a channel its id: the list's change is its own (read by the list's listener, maybe on the storage sync's thread)
    private volatile boolean mIsApplying;
    // The Blocked channels section was shown: the avatars are looked up too
    private boolean mWantsAvatars;
    private boolean mIsResolving;
    private boolean mResolveAgain;
    // Of the pass running: more lookups wait for the next one, and a request was answered (the network works)
    private boolean mHasMore;
    private boolean mIsAnswered;

    interface ChannelSearch {
        /**
         * @return the channels a channel search for the name finds, an error when the search failed
         */
        Observable<List<MediaItem>> getChannels(String name);
    }

    interface VideoLookup {
        /**
         * @return the channel id of the video's uploader, empty when it isn't found
         */
        Observable<String> getChannelId(String videoId);
    }

    private static class Avatar {
        @Nullable final String url;
        final long checkedMs;

        Avatar(@Nullable String url, long checkedMs) {
            this.url = url;
            this.checkedMs = checkedMs;
        }
    }

    private static class Check {
        final int status;
        final long checkedMs;

        Check(int status, long checkedMs) {
            this.status = status;
            this.checkedMs = checkedMs;
        }
    }

    private BlockedChannelResolver(Context context) {
        mContext = context;
        mLookupsFile = new File(FileHelpers.getFilesDir(context), LOOKUPS_FILE);
        mChannelSearch = YouTubeServiceManager.instance().getContentService()::getChannelsByNameObserve;
        mVideoLookup = videoId -> BlockedChannelManager.instance(context).lookUpChannelId(videoId);
        restoreAsync();
        // Blocked, unblocked, another account's list or synced: after the change (e.g. block's own lookup), on the main thread.
        // Not an id it gave itself: the next lookups would start at once, not a minute later.
        getData().addListener(() -> {
            if (!mIsApplying) {
                Utils.postDelayed(mResolve, RESOLVE_DELAY_MS);
            }
        });
    }

    public static BlockedChannelResolver instance(Context context) {
        if (sInstance == null) {
            sInstance = new BlockedChannelResolver(context.getApplicationContext());
        }

        return sInstance;
    }

    /**
     * Called on the main thread once ids, avatars or statuses were found
     */
    public void addListener(Runnable listener) {
        if (!mListeners.contains(listener)) {
            mListeners.add(listener);
        }
    }

    public void removeListener(Runnable listener) {
        mListeners.remove(listener);
    }

    /**
     * @return the avatar of the blocked channel, null while it isn't known
     */
    @Nullable
    public String getAvatarUrl(String channelId) {
        Avatar avatar = channelId != null ? mAvatars.get(channelId) : null;
        return avatar != null ? avatar.url : null;
    }

    /**
     * Of a channel blocked by its name alone: what the last search for the name found, one of STATUS_*
     */
    public int getStatus(String channelName) {
        String key = toKey(channelName);
        Check check = key != null ? mChecks.get(key) : null;
        return check != null ? check.status : STATUS_NONE;
    }

    /**
     * Before the channel of the card is added to the list (see BlockedChannelManager.block): its avatar when the card is the
     * channel's own, or the video its id is looked up by when the card hasn't the id. Not searched by its name of before.
     */
    public void onBlocked(Video video, String channelId) {
        if (video == null) {
            return;
        }

        if (BlockedChannelData.isChannelId(channelId)) {
            if (video.isChannel() && video.cardImageUrl != null) {
                putAvatar(channelId, video.cardImageUrl, System.currentTimeMillis());
            }

            return;
        }

        String key = toKey(video.getAuthor());

        if (key == null) {
            return;
        }

        mChecks.remove(key);

        if (!mIsRestored) {
            mClearedKeys.add(key);
        }

        if (BlockedChannelManager.isCandidate(video)) {
            mPendingVideoIds.put(key, video.videoId);
            mTriedVideoIds.remove(video.videoId);
        }

        scheduleSave();
    }

    /**
     * The Blocked channels section is shown: its avatars are looked up from now on, with the ids
     */
    public void onSectionShown() {
        mWantsAvatars = true;
        resolve();
    }

    /**
     * Looks up the blocked channels without an id (and the avatars not known yet, see onSectionShown), in the background. Once more
     * after the lookups running, when asked meanwhile (e.g. the list changed).
     */
    public void resolve() {
        Utils.removeCallbacks(mResolve);

        if (!mIsRestored) {
            mResolveWhenRestored = true;
            return;
        }

        if (mIsResolving) {
            mResolveAgain = true;
            return;
        }

        mHasMore = false;
        mIsAnswered = false;
        List<Observable<Boolean>> lookups = getLookups();

        if (lookups.isEmpty()) {
            return;
        }

        mIsResolving = true;
        mResolveAgain = false;

        // Each lookup tells its own failure as no change
        Observable.fromIterable(lookups)
                .flatMap(lookup -> lookup, MAX_PARALLEL_LOOKUPS)
                .toList()
                .subscribe(changes -> onResolved(changes.contains(true)), error -> {
                    Log.e(TAG, "Can't look up the blocked channels: %s", ErrorMessages.describe(error));
                    onResolved(false);
                });
    }

    private List<Observable<Boolean>> getLookups() {
        long now = System.currentTimeMillis();
        // A name is searched once, for the entries that have it
        Set<String> searched = new HashSet<>();
        List<Observable<Boolean>> lookups = new ArrayList<>();

        for (Pair<String, String> channel : getData().getChannelIdsWithNames()) {
            String channelId = channel.first;
            String name = channel.second;
            String key = toKey(name);

            // Without its name (none is blocked so): nothing to search by
            if (key == null || searched.contains(key)) {
                continue;
            }

            boolean hasId = BlockedChannelData.isChannelId(channelId);
            String videoId = hasId ? null : mPendingVideoIds.get(key);
            boolean byVideo = videoId != null && !mTriedVideoIds.contains(videoId);
            boolean byName = hasId ? mWantsAvatars && needsAvatar(channelId, now) : !byVideo && needsSearch(key, now);

            if (!byVideo && !byName) {
                continue;
            }

            // Before the lookup is made: a video looked up is marked tried
            if (lookups.size() >= MAX_LOOKUPS_PER_PASS) {
                mHasMore = true;
                break;
            }

            searched.add(key);
            lookups.add(byVideo ? lookUpVideo(name, videoId) : search(name));
        }

        return lookups;
    }

    private void onResolved(boolean changed) {
        mIsResolving = false;

        if (changed) {
            notifyListeners();
        }

        if (mResolveAgain) {
            mResolveAgain = false;
            resolve();
        } else if (mHasMore && mIsAnswered) {
            // Not while no request is answered (e.g. offline): the next start, change or showing of the section tries again
            Utils.postDelayed(mResolve, NEXT_PASS_DELAY_MS);
        }
    }

    private void notifyListeners() {
        for (Runnable listener : new ArrayList<>(mListeners)) {
            listener.run();
        }
    }

    /**
     * By the video the channel was blocked from, then by its name when the video tells nothing (it's gone, or the lookup failed)
     * @return the section shows something new
     */
    private Observable<Boolean> lookUpVideo(String name, String videoId) {
        mTriedVideoIds.add(videoId);

        return mVideoLookup.getChannelId(videoId)
                .onErrorReturnItem("")
                .observeOn(AndroidSchedulers.mainThread())
                .flatMap(channelId -> {
                    long now = System.currentTimeMillis();

                    if (BlockedChannelData.isChannelId(channelId)) {
                        mIsAnswered = true;
                        setChannelId(name, channelId);
                        // Its avatar: the search finds the channel by the id
                        return mWantsAvatars && needsAvatar(channelId, now) ? search(name).map(found -> true) : Observable.just(true);
                    }

                    return needsSearch(toKey(name), now) ? search(name) : Observable.just(false);
                });
    }

    /**
     * @return the section shows something new
     */
    private Observable<Boolean> search(String name) {
        return mChannelSearch.getChannels(name)
                .onErrorReturn(error -> {
                    // Searched again next time
                    Log.e(TAG, "Can't search for the blocked channel %s: %s", name, ErrorMessages.describe(error));
                    return SEARCH_FAILED;
                })
                .observeOn(AndroidSchedulers.mainThread())
                .map(channels -> channels != SEARCH_FAILED && applySearch(name, channels));
    }

    /**
     * The avatars of the blocked channels found, and the id of the channel blocked by this name alone when exactly one channel found
     * has the name
     * @return the section shows something new
     */
    private boolean applySearch(String name, List<MediaItem> channels) {
        BlockedChannelData data = getData();
        long now = System.currentTimeMillis();
        boolean changed = false;
        mIsAnswered = true;
        Set<String> foundIds = new HashSet<>();
        List<MediaItem> named = new ArrayList<>();

        for (MediaItem channel : channels) {
            String channelId = channel.getChannelId();

            if (!BlockedChannelData.isChannelId(channelId)) {
                continue;
            }

            foundIds.add(channelId);

            if (isSameName(channel.getTitle(), name)) {
                named.add(channel);
            }

            // Whatever its name now
            if (data.containsChannel(channelId, null)) {
                changed |= putAvatar(channelId, channel.getCardImageUrl(), now);
            }
        }

        // Blocked with the id under this name, not found by it (renamed since): searched again later, the avatar it had kept
        for (Pair<String, String> entry : data.getChannelIdsWithNames()) {
            if (BlockedChannelData.isChannelId(entry.first) && isSameName(entry.second, name) && !foundIds.contains(entry.first)) {
                putAvatar(entry.first, null, now);
            }
        }

        if (!data.containsNameOnlyChannel(name)) {
            return changed;
        }

        // The channel of the name, or the one it was renamed to
        MediaItem found = named.size() == 1 ? named.get(0) : named.isEmpty() ? findRenamed(name, channels) : null;

        if (found != null) {
            setChannelId(name, found.getChannelId(), found.getTitle());
            putAvatar(found.getChannelId(), found.getCardImageUrl(), now);
            return true;
        }

        int status = named.isEmpty() ? STATUS_NOT_FOUND : STATUS_SEVERAL;
        Check old = mChecks.put(toKey(name), new Check(status, now));
        scheduleSave();

        return changed || old == null || old.status != status;
    }

    /**
     * The channel a name no channel has now was renamed to: the top channel found, when its name is that name but for a letter
     * added or left out (e.g. "SundeePlus" renamed "SSundeePlus", see isCloseName), and no other channel found is that close
     * (e.g. "Ssundee plus clips" isn't). Null otherwise.
     */
    @Nullable
    private static MediaItem findRenamed(String name, List<MediaItem> channels) {
        MediaItem top = null;
        int close = 0;

        for (MediaItem channel : channels) {
            if (!BlockedChannelData.isChannelId(channel.getChannelId())) {
                continue;
            }

            boolean isClose = isCloseName(name, channel.getTitle());

            // The search ranks it first too
            if (top == null) {
                if (!isClose) {
                    return null;
                }

                top = channel;
            }

            if (isClose) {
                close++;
            }
        }

        return close == 1 ? top : null;
    }

    /**
     * The same name but for the case, spaces and punctuation, or for one letter added or left out (not changed: a short name with
     * another letter is another word). Not a name of fewer than {@value #MIN_RENAMED_LENGTH} letters.
     */
    private static boolean isCloseName(String name1, String name2) {
        String first = toLettersAndDigits(name1);
        String second = toLettersAndDigits(name2);

        if (first.isEmpty() || second.isEmpty()) {
            return false;
        }

        if (first.equals(second)) {
            return true;
        }

        if (Math.abs(first.length() - second.length()) != 1) {
            return false;
        }

        String shorter = first.length() < second.length() ? first : second;
        String longer = first.length() < second.length() ? second : first;

        if (shorter.length() < MIN_RENAMED_LENGTH) {
            return false;
        }

        // The longer one without its first letter that differs is the shorter one
        int i = 0;

        while (i < shorter.length() && shorter.charAt(i) == longer.charAt(i)) {
            i++;
        }

        return shorter.regionMatches(i, longer, i + 1, shorter.length() - i);
    }

    private static String toLettersAndDigits(String name) {
        if (name == null) {
            return "";
        }

        StringBuilder result = new StringBuilder();
        String lowerCase = name.toLowerCase(Locale.ROOT);

        for (int i = 0; i < lowerCase.length(); i++) {
            char c = lowerCase.charAt(i);

            if (Character.isLetterOrDigit(c)) {
                result.append(c);
            }
        }

        return result.toString();
    }

    private void setChannelId(String name, String channelId) {
        setChannelId(name, channelId, name);
    }

    /**
     * @param currentName the channel's name now: it's shown and kept from now on
     */
    private void setChannelId(String name, String channelId, String currentName) {
        String key = toKey(name);
        // The list notifies its listeners before it returns
        mIsApplying = true;

        try {
            getData().setChannelId(name, channelId, currentName);
        } finally {
            mIsApplying = false;
        }

        mPendingVideoIds.remove(key);
        mChecks.remove(key);
        scheduleSave();
    }

    /**
     * @param url null when the search didn't find the channel: the one it had stays
     * @return the avatar changed
     */
    private boolean putAvatar(String channelId, @Nullable String url, long now) {
        Avatar old = mAvatars.get(channelId);
        String newUrl = url != null ? url : old != null ? old.url : null;
        mAvatars.put(channelId, new Avatar(newUrl, now));
        scheduleSave();

        return !Helpers.equals(old != null ? old.url : null, newUrl);
    }

    private boolean needsAvatar(String channelId, long now) {
        Avatar avatar = mAvatars.get(channelId);
        return avatar == null || isDue(avatar.checkedMs, avatar.url != null ? AVATAR_REFRESH_MS : RECHECK_MS, now);
    }

    private boolean needsSearch(String key, long now) {
        Check check = key != null ? mChecks.get(key) : null;
        return check == null || isDue(check.checkedMs, RECHECK_MS, now);
    }

    /**
     * Also when the clock was set back
     */
    private static boolean isDue(long checkedMs, long periodMs, long now) {
        return now - checkedMs >= periodMs || now < checkedMs;
    }

    private static boolean isSameName(String name1, String name2) {
        return name1 != null && name2 != null && name1.trim().equalsIgnoreCase(name2.trim());
    }

    /**
     * The names are matched ignoring case (see BlockedChannelData)
     */
    @Nullable
    private static String toKey(String name) {
        if (name == null) {
            return null;
        }

        String key = name.trim().toLowerCase(Locale.ROOT);

        return key.isEmpty() ? null : key;
    }

    private BlockedChannelData getData() {
        return BlockedChannelData.instance(mContext);
    }

    private void scheduleSave() {
        Utils.postDelayed(mSave, SAVE_DELAY_MS);
    }

    /**
     * Read once, at the start, off the main thread (the app starts with it): before the saves, on their thread
     */
    private void restoreAsync() {
        File file = mLookupsFile;

        Observable.fromCallable(() -> {
                    String content = FileHelpers.getFileContents(file);
                    return content != null ? content : "";
                })
                .subscribeOn(Schedulers.single())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(this::onRestored, error -> {
                    Log.e(TAG, "Can't read the blocked channels' lookups: %s", error.getMessage());
                    onRestored("");
                });
    }

    /**
     * What was found meanwhile is newer: it stays
     */
    private void onRestored(String content) {
        boolean restored = false;

        for (String line : content.split("\n")) {
            String[] fields = line.split("\t", -1);

            if (fields.length == 4 && AVATAR_LINE.equals(fields[0]) && !fields[1].isEmpty() && !mAvatars.containsKey(fields[1])) {
                mAvatars.put(fields[1], new Avatar(fields[3].isEmpty() ? null : fields[3], Helpers.parseLong(fields[2])));
                restored = true;
            } else if (fields.length == 3 && PENDING_LINE.equals(fields[0]) && !fields[1].isEmpty() && !fields[2].isEmpty()) {
                restored |= mPendingVideoIds.putIfAbsent(fields[1], fields[2]) == null;
            } else if (fields.length == 4 && STATUS_LINE.equals(fields[0]) && !fields[1].isEmpty() && !mClearedKeys.contains(fields[1])
                    && !mChecks.containsKey(fields[1])) {
                mChecks.put(fields[1], new Check(Helpers.parseInt(fields[2]), Helpers.parseLong(fields[3])));
                restored = true;
            }
        }

        mIsRestored = true;
        mClearedKeys.clear();

        // The section may be shown already, without the avatars and statuses read
        if (restored) {
            notifyListeners();
        }

        if (mResolveWhenRestored) {
            mResolveWhenRestored = false;
            resolve();
        }
    }

    /**
     * Written in the background, one save at a time, in the order they're made. Not before the file is read: it would lose it.
     */
    private void save() {
        if (!mIsRestored) {
            scheduleSave();
            return;
        }

        StringBuilder content = new StringBuilder();

        for (Map.Entry<String, Avatar> entry : mAvatars.entrySet()) {
            Avatar avatar = entry.getValue();
            appendLine(content, AVATAR_LINE, entry.getKey(), String.valueOf(avatar.checkedMs), avatar.url != null ? avatar.url : "");
        }

        for (Map.Entry<String, String> entry : mPendingVideoIds.entrySet()) {
            appendLine(content, PENDING_LINE, entry.getKey(), entry.getValue());
        }

        for (Map.Entry<String, Check> entry : mChecks.entrySet()) {
            Check check = entry.getValue();
            appendLine(content, STATUS_LINE, entry.getKey(), String.valueOf(check.status), String.valueOf(check.checkedMs));
        }

        String text = content.toString();
        File file = mLookupsFile;

        Completable.fromRunnable(() -> {
                    File parent = file.getParentFile();

                    if (parent != null && (parent.exists() || parent.mkdirs())) {
                        FileHelpers.stringToFile(text, file);
                    }
                })
                .subscribeOn(Schedulers.single())
                .subscribe(() -> {}, error -> Log.e(TAG, "Can't save the blocked channels' lookups: %s", error.getMessage()));
    }

    /**
     * Not a field with a tab or a line break in it (a channel name can have one)
     */
    private static void appendLine(StringBuilder content, String... fields) {
        for (String field : fields) {
            if (field == null || field.contains("\t") || field.contains("\n")) {
                return;
            }
        }

        content.append(TextUtils.join("\t", fields)).append('\n');
    }

    /**
     * Searches and looks up with the given ones from now on
     */
    void resetForTesting(ChannelSearch channelSearch, VideoLookup videoLookup) {
        mChannelSearch = channelSearch;
        mVideoLookup = videoLookup;
    }
}
