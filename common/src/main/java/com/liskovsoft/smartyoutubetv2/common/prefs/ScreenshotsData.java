package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataSaverBase;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Settings → System → Screenshots: where a screenshot goes, and the ones uploaded. The device's own: the same for every account,
 * never synced (see SyncedSettings).<br/>
 * On the main thread and the threads of the uploads: synchronized.
 */
public class ScreenshotsData extends DataSaverBase {
    public static final int DESTINATION_PICTURES = 0;
    public static final int DESTINATION_GOOGLE_DRIVE = 1;
    public static final int DESTINATION_IMGUR = 2;
    /**
     * The newest kept: an Imgur upload past them can't be deleted from the app anymore
     */
    private static final int MAX_UPLOADS = 100;
    // Pictures is 0: a value not set yet reads back as 0 too (see DataSaverBase#checkCapacity)
    private static final int DESTINATION = 0;
    private static final int UPLOADS = 1;
    private static ScreenshotsData sInstance;

    /**
     * A screenshot uploaded
     */
    public static final class Upload {
        /**
         * DESTINATION_GOOGLE_DRIVE or DESTINATION_IMGUR
         */
        public final int service;
        public final String name;
        public final String link;
        /**
         * Imgur's, to delete it. Null for Google Drive: the user deletes it in Drive.
         */
        @Nullable
        public final String deleteHash;
        public final long timeMs;

        public Upload(int service, String name, String link, @Nullable String deleteHash, long timeMs) {
            this.service = service;
            this.name = name;
            this.link = link;
            this.deleteHash = deleteHash;
            this.timeMs = timeMs;
        }

        private JSONObject toJson() throws JSONException {
            JSONObject json = new JSONObject();
            json.put("service", service);
            json.put("name", name);
            json.put("link", link);
            json.put("deleteHash", deleteHash != null ? deleteHash : JSONObject.NULL);
            json.put("time", timeMs);
            return json;
        }

        @Nullable
        private static Upload fromJson(@Nullable JSONObject json) {
            if (json == null) {
                return null;
            }

            String link = json.optString("link", "");

            if (link.isEmpty()) {
                return null;
            }

            String deleteHash = json.isNull("deleteHash") ? null : json.optString("deleteHash", null);

            return new Upload(json.optInt("service", DESTINATION_IMGUR), json.optString("name", ""), link, deleteHash,
                    json.optLong("time", 0));
        }
    }

    private ScreenshotsData(Context context) {
        super(context, true);
    }

    public static synchronized ScreenshotsData instance(Context context) {
        if (sInstance == null) {
            sInstance = new ScreenshotsData(context.getApplicationContext());
        }

        return sInstance;
    }

    /**
     * DESTINATION_PICTURES (the default), DESTINATION_GOOGLE_DRIVE or DESTINATION_IMGUR
     */
    public synchronized int getDestination() {
        int destination = getInt(DESTINATION, DESTINATION_PICTURES);
        return destination == DESTINATION_GOOGLE_DRIVE || destination == DESTINATION_IMGUR ? destination : DESTINATION_PICTURES;
    }

    public synchronized void setDestination(int destination) {
        setInt(DESTINATION, destination);
    }

    /**
     * The newest first
     */
    public synchronized List<Upload> getUploads() {
        String data = getString(UPLOADS, null);

        if (data == null || data.trim().isEmpty()) {
            return Collections.emptyList();
        }

        List<Upload> result = new ArrayList<>();

        try {
            JSONArray array = new JSONArray(data);

            for (int i = 0; i < array.length(); i++) {
                Upload upload = Upload.fromJson(array.optJSONObject(i));

                if (upload != null) {
                    result.add(upload);
                }
            }
        } catch (JSONException e) {
            // Not ours: none
        }

        return result;
    }

    public synchronized void addUpload(Upload upload) {
        List<Upload> uploads = new ArrayList<>(getUploads());
        uploads.add(0, upload);
        setUploads(uploads.size() > MAX_UPLOADS ? uploads.subList(0, MAX_UPLOADS) : uploads);
    }

    /**
     * Of the link (deleted from Imgur, or only taken off the list)
     */
    public synchronized void removeUpload(String link) {
        List<Upload> uploads = new ArrayList<>(getUploads());

        for (int i = uploads.size() - 1; i >= 0; i--) {
            if (uploads.get(i).link.equals(link)) {
                uploads.remove(i);
            }
        }

        setUploads(uploads);
    }

    private void setUploads(List<Upload> uploads) {
        JSONArray array = new JSONArray();

        try {
            for (Upload upload : uploads) {
                array.put(upload.toJson());
            }
        } catch (JSONException e) {
            return;
        }

        setString(UPLOADS, array.toString());
    }
}
