package com.liskovsoft.smartyoutubetv2.tv.ui.search;

import android.app.Application;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.content.res.XmlResourceParser;

import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.xmlpull.v1.XmlPullParser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * The system's global search (the voice search of the remote) asks the provider that searchable.xml names. Since the app's rename that
 * was SmartTube's, org.smarttube.stable, and the app's own refused its own address: it had no results there (#268). Three places have
 * to agree for each flavor: the application id (the provider's authority), searchable.xml and search_authority.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class GlobalSearchTest {
    private static final String NS_ANDROID = "http://schemas.android.com/apk/res/android";

    @Test
    public void theSystemAsksThisAppsProvider() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        String authority;
        String intentData;

        try (XmlResourceParser parser = context.getResources().getXml(R.xml.searchable)) {
            while (parser.getEventType() != XmlPullParser.START_TAG) {
                parser.next();
            }

            assertEquals("searchable", parser.getName());
            authority = parser.getAttributeValue(NS_ANDROID, "searchSuggestAuthority");
            intentData = parser.getAttributeValue(NS_ANDROID, "searchSuggestIntentData");
        }

        ProviderInfo provider = context.getPackageManager().resolveContentProvider(authority, 0);

        assertNotNull("No provider of " + authority, provider);
        assertEquals(context.getPackageName(), provider.packageName);
        assertEquals("com.liskovsoft.leanbackassistant.search.VideoContentProvider", provider.name);
        // What the provider answers to (see VideoContentProvider#buildUriMatcher)
        assertEquals(authority, context.getString(R.string.search_authority));
        assertEquals("content://" + authority + "/video", intentData);
    }
}
