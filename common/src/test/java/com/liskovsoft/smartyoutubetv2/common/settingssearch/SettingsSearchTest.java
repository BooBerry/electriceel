package com.liskovsoft.smartyoutubetv2.common.settingssearch;

import androidx.annotation.Nullable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The search on settings made here: the words in any order, typos, the place, English names
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SettingsSearchTest {
    @Test
    public void words_anyOrder_eachOneNeeded() {
        List<SettingEntry> entries = Arrays.asList(entry("Hide shorts everywhere"), entry("Hide watched videos"), entry("Shorts shelf"));

        assertEquals(Collections.singletonList("Hide shorts everywhere"), find(entries, "shorts hide"));
        assertEquals(Collections.singletonList("Hide shorts everywhere"), find(entries, "everywhere SHORTS hide"));
        assertEquals(Arrays.asList("Hide shorts everywhere", "Hide watched videos"), find(entries, "hide"));
        assertTrue(find(entries, "hide shorts zzqx").isEmpty());
        assertTrue(find(entries, "zzqx").isEmpty());
    }

    @Test
    public void words_partOfAWord() {
        List<SettingEntry> entries = Arrays.asList(entry("Auto-frame rate"), entry("Video buffer"));

        assertEquals(Collections.singletonList("Auto-frame rate"), find(entries, "fram aut"));
        assertEquals(Collections.singletonList("Video buffer"), find(entries, "buf vid"));
    }

    /**
     * One typo from 5 letters, two from 9, none under 5; two letters swapped are one typo
     */
    @Test
    public void typos_byTheLengthOfTheWord() {
        List<SettingEntry> entries = Arrays.asList(entry("Video buffer"), entry("Notifications"), entry("Language"));

        assertEquals(Collections.singletonList("Video buffer"), find(entries, "vidoe"));
        assertEquals(Collections.singletonList("Video buffer"), find(entries, "buffr"));
        assertTrue(find(entries, "vdeo").isEmpty());
        assertTrue(find(entries, "vidoe bfufer zzqx").isEmpty());
        // Two typos from 9 letters
        assertEquals(Collections.singletonList("Notifications"), find(entries, "notifcatons"));
        // Not under 9
        assertTrue(find(entries, "lnaguge").isEmpty());
        assertEquals(Collections.singletonList("Language"), find(entries, "lnaguage"));
    }

    /**
     * The start of a word with a typo, as it's typed
     */
    @Test
    public void typos_whileTyping() {
        List<SettingEntry> entries = Arrays.asList(entry("Subtitles"), entry("Video buffer"));

        assertEquals(Collections.singletonList("Subtitles"), find(entries, "subtitel"));
        assertEquals(Collections.singletonList("Subtitles"), find(entries, "sbutit"));
    }

    @Test
    public void typos_pastAscii() {
        List<SettingEntry> entries = Arrays.asList(entry("Субтитры"), entry("Видеобуфер"), entry("Παράμετροι βίντεο"));

        assertEquals(Collections.singletonList("Субтитры"), find(entries, "субтитрв"));
        assertEquals(Collections.singletonList("Субтитры"), find(entries, "субтитыр"));
        assertEquals(Collections.singletonList("Παράμετροι βίντεο"), find(entries, "παραμετορι"));
        assertTrue(find(entries, "субтвтрв").isEmpty());
    }

    /**
     * Names that start with the text, have it, have each word; a choice that has it; each word anywhere; the same with typos.
     * The order of the settings inside each.
     */
    @Test
    public void order_ofTheRanks() {
        List<SettingEntry> entries = Arrays.asList(
                entry("Size", "Buffer", "Vidoe"), // A typo, and a word only in the place
                entry("Vidoe bufer"), // Typos in the name
                entry("Video quality", "Player › Buffer"), // Each word, one only in the place
                entry("Network", "", "Video buffer large"), // A choice
                entry("Buffer for video"), // Each word in the name
                entry("Large video buffer"), // The name has the text
                entry("Video buffer size"), // The name starts with the text
                entry("Video buffer"));

        assertEquals(Arrays.asList("Video buffer size", "Video buffer", "Large video buffer", "Buffer for video", "Network",
                "Video quality", "Vidoe bufer", "Size"), find(entries, "video buffer"));
    }

    /**
     * A single word: as before the words, then typos
     */
    @Test
    public void order_singleWord() {
        List<SettingEntry> entries = Arrays.asList(entry("Seek with buttons"), entry("Network", "", "Seekbar"), entry("Speed"),
                entry("Seeking"));

        assertEquals(Arrays.asList("Seek with buttons", "Seeking", "Network"), find(entries, "seek"));
        // From 5 letters: a typo, after the names that have it
        assertEquals(Arrays.asList("Seeking", "Seek with buttons", "Network"), find(entries, "seeki"));
    }

    /**
     * The place only helps: one word at least in the name or a choice
     */
    @Test
    public void path_onlyHelps() {
        List<SettingEntry> entries = Arrays.asList(entry("Video buffer", "Player › Video"), entry("Player buttons", "Player › General"),
                entry("Seek", "Player › General"));

        assertEquals(Collections.singletonList("Video buffer"), find(entries, "player buffer"));
        assertEquals(Collections.singletonList("Player buttons"), find(entries, "player"));
        assertEquals(Collections.singletonList("Seek"), find(entries, "general seek"));
        assertTrue(find(entries, "general").isEmpty());
    }

    @Test
    public void languages() {
        List<SettingEntry> entries = Arrays.asList(entry("Vidéo", "Lecteur"), entry("Video", "Player"), entry("隐藏短视频"),
                entry("ショートを非表示"));

        assertEquals(Arrays.asList("Vidéo", "Video"), find(entries, "video"));
        assertEquals(Arrays.asList("Vidéo", "Video"), find(entries, "VIDÉO"));
        assertEquals(Collections.singletonList("隐藏短视频"), find(entries, "短视频"));
        assertEquals(Collections.singletonList("ショートを非表示"), find(entries, "非表示"));
    }

    /**
     * A card and the untitled list of its panel are one setting; at most max
     */
    @Test
    public void sameSettingOnce_atMostMax() {
        List<SettingEntry> entries = Arrays.asList(entry("Video buffer", "Player"), entry("Video buffer", "Player › Video buffer"),
                entry("Video speed"), entry("Video quality"));

        assertEquals(Arrays.asList("Video buffer", "Video speed", "Video quality"), find(entries, "video"));
        assertEquals(Arrays.asList("Video buffer", "Video speed"), titles(SettingsSearch.find(entries, "video", 2)));
    }

    /**
     * When the app isn't in English, the English names: after the ones found in its language
     */
    @Test
    public void english_afterTheLanguageOfTheApp() {
        Map<String, List<String>> map = new HashMap<>();
        map.put("видеобуфер", Collections.singletonList("video buffer"));
        map.put("плеер", Collections.singletonList("player"));
        SettingsEnglishNames english = new SettingsEnglishNames(map);
        List<SettingEntry> entries = Arrays.asList(entry("Видеобуфер", "Плеер", english), entry("Large buffer", "", english),
                entry("Буфер", "", english));

        assertEquals(Arrays.asList("Large buffer", "Видеобуфер"), find(entries, "buffer"));
        assertEquals(Collections.singletonList("Видеобуфер"), find(entries, "player buffer"));
        assertEquals(Arrays.asList("Буфер", "Видеобуфер"), find(entries, "буфер"));
        assertNotNull(entries.get(0).withEnglish);
        assertNull(entries.get(2).withEnglish);
    }

    private static List<String> find(List<SettingEntry> entries, String text) {
        return titles(SettingsSearch.find(entries, text, 50));
    }

    private static List<String> titles(List<SettingEntry> entries) {
        List<String> result = new ArrayList<>();

        for (SettingEntry entry : entries) {
            result.add(entry.title);
        }

        return result;
    }

    private static SettingEntry entry(String title) {
        return entry(title, "");
    }

    /**
     * @param path its parts separated by " › "
     */
    private static SettingEntry entry(String title, String path, String... choices) {
        return entry(title, path, null, choices);
    }

    private static SettingEntry entry(String title, String path, @Nullable SettingsEnglishNames english, String... choices) {
        List<String> parts = path.isEmpty() ? Collections.emptyList() : Arrays.asList(path.split(" › "));
        return new SettingEntry(SettingEntry.KIND_TOGGLE, title, parts, Arrays.asList(choices), new int[0], true, null, title, null,
                null, english);
    }
}
