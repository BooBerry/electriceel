package com.liskovsoft.smartyoutubetv2.common.settingssearch;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import org.apache.commons.text.similarity.DamerauLevenshteinDistance;
import org.apache.commons.text.similarity.SimilarityInput;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * The settings search: the settings with each word typed, in any order, in their name, their choices or the place they're in
 * (e.g. "player buffer": Video buffer, in Player). A word may be part of a word, and from 5 letters have a typo (two from 9).
 * Case and accents don't matter. When the app isn't in English, the English names are searched too.<br/>
 * The order: the name that starts with the text typed, has it, has each word; a choice that has the text; each word anywhere;
 * then the same with typos. Inside each, the settings found in the language of the app before the ones found by their English
 * name only, then the order of the settings.
 */
public final class SettingsSearch {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern NOT_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final int TITLE_STARTS = 0;
    private static final int TITLE_HAS = 1;
    private static final int WORDS_IN_TITLE = 2;
    private static final int CHOICE_HAS = 3;
    private static final int WORDS_FOUND = 4;
    private static final int TYPOS_IN_TITLE = 5;
    private static final int TYPOS_FOUND = 6;
    private static final int NO_MATCH = 7;
    /**
     * Words this long have one typo, then two (the defaults of Meilisearch): shorter ones collide, e.g. hide and side
     */
    private static final int ONE_TYPO_LENGTH = 5;
    private static final int TWO_TYPOS_LENGTH = 9;
    private static final DamerauLevenshteinDistance ONE_TYPO = new DamerauLevenshteinDistance(1);
    private static final DamerauLevenshteinDistance TWO_TYPOS = new DamerauLevenshteinDistance(2);

    private SettingsSearch() {
    }

    /**
     * @return at most max: none when no setting has the text
     */
    public static List<SettingEntry> find(List<SettingEntry> entries, String text, int max) {
        String query = normalize(text);

        if (query.isEmpty() || entries.isEmpty()) {
            return Collections.emptyList();
        }

        Query parsed = new Query(query);
        // Each rank twice: found in the language of the app, then by the English name only
        List<List<SettingEntry>> groups = new ArrayList<>();

        for (int i = 0; i < NO_MATCH * 2; i++) {
            groups.add(new ArrayList<>());
        }

        for (SettingEntry entry : entries) {
            int match = match(entry.texts, parsed);

            // Its English names only when they have one of the words typed: otherwise they can't find it higher
            if (match > TITLE_STARTS && entry.english != null && entry.withEnglish != null && parsed.isIn(entry.english)) {
                int english = match(entry.withEnglish, parsed);

                if (english < match) {
                    groups.get(english * 2 + 1).add(entry);
                    continue;
                }
            }

            if (match != NO_MATCH) {
                groups.get(match * 2).add(entry);
            }
        }

        List<SettingEntry> result = new ArrayList<>();
        Set<String> shown = new HashSet<>();

        for (List<SettingEntry> group : groups) {
            for (SettingEntry entry : group) {
                if (result.size() >= max) {
                    return result;
                }

                // A card and the untitled list of its panel are one setting: the list is named as its card
                if (shown.add(entry.sameKey)) {
                    result.add(entry);
                }
            }
        }

        return result;
    }

    private static int match(Texts texts, Query query) {
        String text = query.text;

        if (startsWith(texts.titles, text)) {
            return TITLE_STARTS;
        }

        if (contains(texts.titles, text)) {
            return TITLE_HAS;
        }

        int count = query.words.size();
        boolean[] inTitle = new boolean[count];
        boolean[] inChoice = new boolean[count];
        boolean[] inPath = new boolean[count];
        boolean isAllInTitle = count > 0;

        for (int i = 0; i < count; i++) {
            String word = query.words.get(i);
            inTitle[i] = contains(texts.titles, word);
            inChoice[i] = !inTitle[i] && contains(texts.choices, word);
            inPath[i] = !inTitle[i] && !inChoice[i] && contains(texts.paths, word);
            isAllInTitle &= inTitle[i];
        }

        if (isAllInTitle) {
            return WORDS_IN_TITLE;
        }

        if (contains(texts.choices, text)) {
            return CHOICE_HAS;
        }

        if (count == 0) {
            return NO_MATCH;
        }

        if (isFound(inTitle, inChoice, inPath)) {
            return WORDS_FOUND;
        }

        boolean isTitleByTypo = true;

        for (int i = 0; i < count && isTitleByTypo; i++) {
            isTitleByTypo = inTitle[i] || query.isNear(i, texts.titleWords);
        }

        if (isTitleByTypo) {
            return TYPOS_IN_TITLE;
        }

        // Each word found, with a typo or not, one of them at least in the name or a choice: the place only helps
        boolean isNamed = false;

        for (int i = 0; i < count; i++) {
            boolean isInName = inTitle[i] || inChoice[i] || query.isNear(i, texts.titleWords) || query.isNear(i, texts.choiceWords);

            if (!isInName && !inPath[i] && !query.isNear(i, texts.pathWords)) {
                return NO_MATCH;
            }

            isNamed |= isInName;
        }

        return isNamed ? TYPOS_FOUND : NO_MATCH;
    }

    /**
     * Each word found, one of them at least in the name or a choice
     */
    private static boolean isFound(boolean[] inTitle, boolean[] inChoice, boolean[] inPath) {
        boolean isNamed = false;

        for (int i = 0; i < inTitle.length; i++) {
            if (!inTitle[i] && !inChoice[i] && !inPath[i]) {
                return false;
            }

            isNamed |= inTitle[i] || inChoice[i];
        }

        return isNamed;
    }

    private static boolean startsWith(List<String> texts, String text) {
        for (String item : texts) {
            if (item.startsWith(text)) {
                return true;
            }
        }

        return false;
    }

    private static boolean contains(List<String> texts, String text) {
        for (String item : texts) {
            if (item.contains(text)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Lower case, without accents, spaces as one, e.g. " Vidéo  buffer" → "video buffer"
     */
    static String normalize(@Nullable String text) {
        if (text == null) {
            return "";
        }

        String result = MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);

        return SPACES.matcher(result).replaceAll(" ").trim();
    }

    /**
     * Its words, once each: split on anything that isn't a letter or a digit, e.g. "auto-frame rate" → auto, frame, rate
     */
    static List<String> getWords(List<String> texts) {
        Set<String> words = new LinkedHashSet<>();

        for (String text : texts) {
            for (String word : NOT_WORD.split(text)) {
                if (!word.isEmpty()) {
                    words.add(word);
                }
            }
        }

        return new ArrayList<>(words);
    }

    /**
     * The title and the place of the setting, the place without a last part named as the setting (e.g. the untitled list of the
     * Video buffer card is Player, Video buffer, Video buffer: the same as the card)
     */
    static String getSameKey(String searchTitle, List<String> path) {
        if (!path.isEmpty() && normalize(path.get(path.size() - 1)).equals(searchTitle)) {
            path = path.subList(0, path.size() - 1);
        }

        return searchTitle + "\n" + normalize(TextUtils.join("\n", path));
    }

    /**
     * The typos a word of this length may have
     */
    static int getTypoLimit(int length) {
        return length < ONE_TYPO_LENGTH ? 0 : length < TWO_TYPOS_LENGTH ? 1 : 2;
    }

    /**
     * What a setting is searched by, normalized (see normalize): its title, its choices and the parts of its place, and their
     * words. Made once per setting, not on each letter typed.
     */
    static final class Texts {
        final List<String> titles;
        final List<String> choices;
        final List<String> paths;
        final List<String> titleWords;
        final List<String> choiceWords;
        final List<String> pathWords;

        Texts(List<String> titles, List<String> choices, List<String> paths) {
            this.titles = Collections.unmodifiableList(titles);
            this.choices = Collections.unmodifiableList(choices);
            this.paths = Collections.unmodifiableList(paths);
            titleWords = getWords(titles);
            choiceWords = getWords(choices);
            pathWords = getWords(paths);
        }

        /**
         * @return null when there are none
         */
        @Nullable
        static Texts of(List<String> titles, List<String> choices, List<String> paths) {
            return titles.isEmpty() && choices.isEmpty() && paths.isEmpty() ? null : new Texts(titles, choices, paths);
        }

        Texts plus(Texts texts) {
            return new Texts(concat(titles, texts.titles), concat(choices, texts.choices), concat(paths, texts.paths));
        }

        private static List<String> concat(List<String> list1, List<String> list2) {
            List<String> result = new ArrayList<>(list1);
            result.addAll(list2);
            return result;
        }
    }

    /**
     * The text typed, its words, and whether each word is near a word of the settings by typos (worked out once per word of the
     * settings, while the text is searched)
     */
    private static final class Query {
        final String text;
        final List<String> words;
        private final Letters[] mLetters;
        private final int[] mLimits;
        private final List<Map<String, Boolean>> mNear = new ArrayList<>();
        /**
         * The letters of a word already paired with a letter typed (see countMissing)
         */
        private boolean[] mPaired = new boolean[0];

        Query(String text) {
            this.text = text;
            words = getWords(Collections.singletonList(text));
            mLetters = new Letters[words.size()];
            mLimits = new int[words.size()];

            for (int i = 0; i < words.size(); i++) {
                String word = words.get(i);
                mLetters[i] = new Letters(Letters.of(word), word.length());
                mLimits[i] = getTypoLimit(word.length());
                mNear.add(new HashMap<>());
            }
        }

        /**
         * The word typed is one of them, or the start of one (as it's typed, e.g. "subtitel": subtitles), with no more typos
         * than its length allows
         */
        boolean isNear(int index, List<String> words) {
            if (mLimits[index] == 0) {
                return false;
            }

            Map<String, Boolean> near = mNear.get(index);

            for (String word : words) {
                Boolean isNear = near.get(word);

                if (isNear == null) {
                    isNear = isNear(index, word);
                    near.put(word, isNear);
                }

                if (isNear) {
                    return true;
                }
            }

            return false;
        }

        private boolean isNear(int index, String word) {
            int limit = mLimits[index];
            String text = words.get(index);

            // Shorter than the word typed by more than its typos: neither the word nor the start of one
            if (word.length() < text.length() - limit) {
                return false;
            }

            // Each letter typed with no same letter in the part of the word a match can use costs a typo at least: more of them
            // than typos is no match. Never more than the distance, and much cheaper: most words stop here.
            if (countMissing(text, word, Math.min(word.length(), text.length() + limit), limit) > limit) {
                return false;
            }

            DamerauLevenshteinDistance distance = limit == 1 ? ONE_TYPO : TWO_TYPOS;
            Letters typed = mLetters[index];
            Character[] letters = Letters.of(word);

            // Over the limit: -1
            if (Math.abs(letters.length - typed.length()) <= limit && distance.apply(typed, new Letters(letters, letters.length)) >= 0) {
                return true;
            }

            for (int length = typed.length() - 1; length <= typed.length() + 1; length++) {
                if (length > 0 && length < letters.length && distance.apply(typed, new Letters(letters, length)) >= 0) {
                    return true;
                }
            }

            return false;
        }

        /**
         * The letters typed with none of the same letter left in the first length letters of the word, counted up to more than
         * max
         */
        private int countMissing(String text, String word, int length, int max) {
            if (mPaired.length < length) {
                mPaired = new boolean[length];
            }

            Arrays.fill(mPaired, 0, length, false);
            int missing = 0;

            for (int i = 0; i < text.length(); i++) {
                char letter = text.charAt(i);
                boolean isPaired = false;

                for (int j = 0; j < length; j++) {
                    if (!mPaired[j] && word.charAt(j) == letter) {
                        mPaired[j] = true;
                        isPaired = true;
                        break;
                    }
                }

                if (!isPaired && ++missing > max) {
                    break;
                }
            }

            return missing;
        }

        /**
         * The text typed or one of its words is in them, exact or with typos
         */
        boolean isIn(Texts texts) {
            if (contains(texts.titles, text) || contains(texts.choices, text)) {
                return true;
            }

            for (int i = 0; i < words.size(); i++) {
                String word = words.get(i);

                if (contains(texts.titles, word) || contains(texts.choices, word) || contains(texts.paths, word)
                        || isNear(i, texts.titleWords) || isNear(i, texts.choiceWords) || isNear(i, texts.pathWords)) {
                    return true;
                }
            }

            return false;
        }
    }

    /**
     * The letters of a word for DamerauLevenshteinDistance, the same letter always the same object. commons-text 1.15.0 compares
     * the letters with ==, so boxed letters past ASCII never matched (e.g. "субтитр" to "субтитры" was 8 edits, not 1).
     */
    private static final class Letters implements SimilarityInput<Character> {
        private static final Map<Character, Character> SHARED = new ConcurrentHashMap<>();
        private final Character[] mLetters;
        private final int mLength;

        /**
         * The first length letters
         */
        Letters(Character[] letters, int length) {
            mLetters = letters;
            mLength = length;
        }

        static Character[] of(String word) {
            Character[] result = new Character[word.length()];

            for (int i = 0; i < result.length; i++) {
                Character letter = word.charAt(i);
                Character shared = SHARED.putIfAbsent(letter, letter);
                result[i] = shared != null ? shared : letter;
            }

            return result;
        }

        @Override
        public Character at(int index) {
            return mLetters[index];
        }

        @Override
        public int length() {
            return mLength;
        }
    }
}
