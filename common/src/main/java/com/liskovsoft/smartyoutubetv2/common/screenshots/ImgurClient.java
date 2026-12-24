package com.liskovsoft.smartyoutubetv2.common.screenshots;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.WorkerThread;

import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.sharedutils.okhttp.OkHttpManager;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Imgur's anonymous uploads (https://apidocs.imgur.com): hidden from Imgur's gallery and search, seen by whoever has the link. The
 * client ID is R.string.imgur_client_id, imgur.com's own web uploader's: Imgur no longer registers apps, and may rotate or block it
 * (an upload refused then is saved to Pictures, see Screenshots). Imgur isn't offered while it's empty (see #isConfigured). An
 * upload is the uploader's to delete with its delete hash, which only the app keeps (see ScreenshotsData); Imgur may remove one
 * too. With the app's network settings (DNS, IPv6, proxy).
 */
final class ImgurClient {
    private static final String IMAGE_URL = "https://api.imgur.com/3/image";

    /**
     * An image uploaded
     */
    static final class Upload {
        final String link;
        final String deleteHash;

        private Upload(String link, String deleteHash) {
            this.link = link;
            this.deleteHash = deleteHash;
        }
    }

    private ImgurClient() {
    }

    static boolean isConfigured(Context context) {
        return !TextUtils.isEmpty(context.getString(R.string.imgur_client_id).trim());
    }

    /**
     * @throws IOException why, with Imgur's host, e.g. "HTTP 429: Too Many Requests (api.imgur.com)"
     */
    @WorkerThread
    static Upload upload(Context context, File png, String name) throws IOException {
        RequestBody body = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("image", name, RequestBody.create(png, MediaType.get(PicturesFolder.MIME_TYPE)))
                .addFormDataPart("type", "file")
                .addFormDataPart("name", name)
                .build();
        Request request = newRequest(context, IMAGE_URL).post(body).build();
        JSONObject data = execute(request);

        String link = data.optString("link", "");
        String deleteHash = data.optString("deletehash", "");

        if (link.isEmpty() || deleteHash.isEmpty()) {
            throw new IOException(RetrofitHelper.withHost("No link in the answer", request.url().host()));
        }

        return new Upload(link, deleteHash);
    }

    /**
     * Gone already (e.g. Imgur removed it) counts as deleted
     *
     * @throws IOException why, with Imgur's host
     */
    @WorkerThread
    static void delete(Context context, String deleteHash) throws IOException {
        Request request = newRequest(context, IMAGE_URL + "/" + deleteHash).delete().build();

        try {
            execute(request);
        } catch (HttpException e) {
            if (e.code != 404) {
                throw e;
            }
        }
    }

    private static Request.Builder newRequest(Context context, String url) {
        return new Request.Builder()
                .url(url)
                .header("Authorization", "Client-ID " + context.getString(R.string.imgur_client_id).trim());
    }

    /**
     * Imgur's answer's data
     */
    private static JSONObject execute(Request request) throws IOException {
        int code;
        String text;

        try (Response response = OkHttpManager.instance().getClient().newCall(request).execute()) {
            ResponseBody body = response.body();
            text = body != null ? body.string() : "";
            code = response.code();
        } catch (IOException e) {
            // With the URL: what the user is told names the server, e.g. "timed out (api.imgur.com)". Not a delete's own: its path
            // has the delete hash.
            throw ErrorMessages.withRequest(e, HttpUrl.get(IMAGE_URL));
        }

        String host = request.url().host();

        if (code < 200 || code >= 300) {
            throw new HttpException(code, RetrofitHelper.withHost("HTTP " + code + errorOf(text), host));
        }

        try {
            JSONObject answer = new JSONObject(text);
            JSONObject data = answer.optJSONObject("data");
            // A delete's data is true
            return data != null ? data : new JSONObject();
        } catch (JSONException e) {
            throw new IOException(RetrofitHelper.withHost("Invalid answer", host), e);
        }
    }

    /**
     * Imgur's own words, e.g. ": Invalid client_id". Its error is a text, or an object with a message.
     */
    private static String errorOf(String text) {
        try {
            JSONObject data = new JSONObject(text).optJSONObject("data");
            Object error = data != null ? data.opt("error") : null;
            String message = error instanceof JSONObject ? ((JSONObject) error).optString("message", "")
                    : error instanceof String ? (String) error : "";
            return message.isEmpty() ? "" : ": " + message;
        } catch (JSONException e) {
            return "";
        }
    }

    /**
     * Refused by Imgur
     */
    private static final class HttpException extends IOException {
        final int code;

        HttpException(int code, String message) {
            super(message);
            this.code = code;
        }
    }
}
