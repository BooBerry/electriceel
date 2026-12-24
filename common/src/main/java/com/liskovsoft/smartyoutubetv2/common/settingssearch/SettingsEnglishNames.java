package com.liskovsoft.smartyoutubetv2.common.settingssearch;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The English names of the settings when the app is in another language, so a setting is found by its English name too (e.g.
 * "buffer" while the app is in Russian: Видеобуфер). By their text: the strings of the app (R.string, with the strings of the
 * modules it uses) in its language, each to the same string in English. A name made of several strings or with a value in it
 * (e.g. "Exit from the player: Double back") isn't one of them: found in the language of the app only.<br/>
 * A second catalog listed in English wouldn't do: most panels take their names from their presenters, in the language of the
 * app.
 */
final class SettingsEnglishNames {
    private static final String TAG = SettingsEnglishNames.class.getSimpleName();
    /**
     * Of the language read last: the strings don't change while the app runs, the settings do (the catalog is listed again)
     */
    @Nullable
    private static SettingsEnglishNames sCached;
    @Nullable
    private static String sCachedLocale;
    /**
     * Normalized (see SettingsSearch.normalize): a text of the app to the English texts of its strings, when they differ
     */
    private final Map<String, List<String>> mEnglish;

    SettingsEnglishNames(Map<String, List<String>> english) {
        mEnglish = english;
    }

    /**
     * Read in the background as the settings show (see {@link #prefetch}), so the first search doesn't wait for them
     */
    static void prefetch(Context context) {
        RxHelper.runAsync(() -> create(context));
    }

    /**
     * Read once per language, then kept. The settings listed on the main thread wait for a reading in the background to end.
     *
     * @return null when the app is in English, or the strings can't be read
     */
    // Only reads strings in English, the default strings (values): in the app whatever its languages
    @SuppressLint("AppBundleLocaleChanges")
    @Nullable
    static synchronized SettingsEnglishNames create(Context context) {
        Resources resources = context.getResources();
        Locale locale = resources.getConfiguration().locale;

        if (locale == null || Locale.ENGLISH.getLanguage().equals(locale.getLanguage())) {
            return null;
        }

        if (sCached != null && locale.toString().equals(sCachedLocale)) {
            return sCached;
        }

        try {
            Configuration config = new Configuration(resources.getConfiguration());
            config.setLocale(Locale.ENGLISH);
            Resources english = context.createConfigurationContext(config).getResources();
            Map<String, List<String>> result = new HashMap<>();

            for (Field field : R.string.class.getFields()) {
                if (field.getType() != int.class || !Modifier.isStatic(field.getModifiers())) {
                    continue;
                }

                int id = field.getInt(null);
                String text = resources.getString(id);
                String englishText = english.getString(id);

                // Not translated
                if (text.equals(englishText)) {
                    continue;
                }

                text = SettingsSearch.normalize(text);
                englishText = SettingsSearch.normalize(englishText);

                if (text.isEmpty() || englishText.isEmpty() || text.equals(englishText)) {
                    continue;
                }

                List<String> texts = result.get(text);

                if (texts == null) {
                    texts = new ArrayList<>(1);
                    result.put(text, texts);
                }

                if (!texts.contains(englishText)) {
                    texts.add(englishText);
                }
            }

            sCached = new SettingsEnglishNames(result);
            sCachedLocale = locale.toString();
            return sCached;
        } catch (IllegalAccessException | RuntimeException e) {
            Log.e(TAG, "Can't read the English names: " + e);
            return null;
        }
    }

    /**
     * @param texts normalized
     * @return the English texts of these, not among them
     */
    List<String> get(List<String> texts) {
        List<String> result = null;

        for (String text : texts) {
            List<String> english = mEnglish.get(text);

            if (english == null) {
                continue;
            }

            for (String item : english) {
                if (!texts.contains(item) && (result == null || !result.contains(item))) {
                    if (result == null) {
                        result = new ArrayList<>(1);
                    }

                    result.add(item);
                }
            }
        }

        return result != null ? result : Collections.emptyList();
    }
}
