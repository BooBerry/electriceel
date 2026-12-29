package com.liskovsoft.leanbackassistant.search;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.common.helpers.ServiceHelper;
import com.liskovsoft.leanbackassistant.utils.AppUtil;
import com.liskovsoft.sharedutils.mylogger.Log;

public class SearchableActivity extends Activity {
    private static final String TAG = "SearchableActivity";
    private static final int VIDEO_ID_LENGTH = 11;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.d(TAG, "Search data " + getIntent().getData());

        if (getIntent() != null && getIntent().getData() != null) {
            Uri uri = getIntent().getData();

            if (uri.getLastPathSegment() != null) {
                String url = obtainVideoOrChannelUrl(uri.getLastPathSegment());

                Intent intent = AppUtil.getInstance(this).createAppIntent(url);
                Log.d(TAG, "Starting search intent: " + intent);

                // Not needed. Android 11 and 12 read them as this activity starts another one: an extra of a class only the sender knows
                // ended the app (BadParcelableException).
                getIntent().replaceExtras((Bundle) null);

                // None when the app has no enabled launcher entry (see AppUtil#createAppIntent)
                if (intent != null) {
                    startActivity(intent);
                }
            }
        }

        finish();
    }

    /**
     * @param id a video's or a channel's, see VideoContentProvider#getIntentDataId
     */
    private static String obtainVideoOrChannelUrl(String id) {
        return id.length() == VIDEO_ID_LENGTH ? ServiceHelper.videoIdToFullUrl(id) : ServiceHelper.channelIdToFullUrl(id);
    }
}
