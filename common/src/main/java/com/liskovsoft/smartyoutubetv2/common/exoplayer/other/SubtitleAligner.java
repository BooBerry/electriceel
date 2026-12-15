package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.text.Cue;
import com.google.android.exoplayer2.text.Subtitle;
import com.google.android.exoplayer2.util.Util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A translation of the first subtitles, put in step with them (see SecondSubtitles). YouTube's translation of a caption track keeps
 * its times but not its lines: it translates the text as a whole and pours it back over the cues, so a cue holds the end of one
 * line and the start of the next ("et ne te ferai jamais de mal ♪ ♪ Je ne" under "Never gonna tell a lie and hurt you").<br/>
 * Both are cut into units, the lines between music notes of a song or else sentences, the units paired by their lengths (Gale and
 * Church, 1993: a translation's sentence is about as long as its original, give or take), and each translated unit shown while the
 * first shows its original, spread over the first's cues when it's long.<br/>
 * Measured on 20 videos (2026-12-14): songs showed a complete matching line 87% of the time as YouTube gave them, 99% aligned
 * (Arabic 63% to 99.5%, Armenian 73% to 94%); talks ended a sentence with the original 85-92% of the time, 99.8% aligned.
 * Unpunctuated automatic captions have no sentences to go by: those are left as YouTube gave them.<br/>
 * A video's own captions in another language are only shifted, when they're off by one time (see #shift).
 */
public final class SubtitleAligner {
    private static final String NOTE = "\u266a";
    // Sentence ends, also Chinese and Japanese, Armenian's full stop, Arabic's question mark and full stop
    private static final String ENDS = ".!?\u2026\u3002\uff01\uff1f\u0589\u061f\u06d4";
    private static final Pattern SENTENCE_SPLIT = Pattern.compile("(?<=[" + Pattern.quote(ENDS) + "])[\"\u201d\u00bb')\\]]*\\s+");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]");
    private static final Pattern LINE_BREAK = Pattern.compile("\\s*\n\\s*");
    // The moment of the line before alone between two rolling cues of automatic captions (10 ms)
    private static final long ROLL_GAP_US = 20_000;
    // A song: at least so many music notes
    private static final int MIN_NOTES = 4;
    // Fewer units than a quarter of the cues: unpunctuated, nothing to go by
    private static final int MIN_CUES_PER_UNIT = 4;
    // A longer group is spread over the first's cues it spans
    @VisibleForTesting
    static final int SPREAD_CHARS = 80;
    // The pairings the alignment allows, and how unlikely each is (-log of its share in Gale and Church's data)
    private static final int[][] STEPS = {{1, 1}, {1, 0}, {0, 1}, {2, 1}, {1, 2}, {2, 2}};
    private static final double[] PRIORS = {0, 4.6, 4.6, 2.3, 2.3, 3.0};
    // The variance of a translation's length per character of the original (Gale and Church)
    private static final double VARIANCE = 6.8;
    // How far from the diagonal the alignment looks: at least, and at most (a 3 hour talk's 6000 sentences, 3.6 MB of steps)
    private static final int MIN_BAND = 40;
    private static final int MAX_BAND = 300;
    // A video's own captions off from the first by one time: one shift starts at least this share of the first's cues with one of
    // theirs, under the other share as they came (measured on 139 pairs: 4 off, TED's 8.5 s, none taken for off wrongly)
    private static final double SHIFTED_SHARE = 0.7;
    private static final double IN_STEP_SHARE = 0.5;
    // Two cues start together this close. Shifts are looked for by the step, as far as the most.
    private static final long TOGETHER_US = 300_000;
    private static final long SHIFT_STEP_US = 100_000;
    private static final long MAX_SHIFT_US = 60_000_000;

    private SubtitleAligner() {
    }

    /**
     * The translation in step with the first subtitles, null when they can't be put in step (then the translation is shown as it
     * came)
     *
     * @param first the first subtitles' file
     * @param translation their translation's file
     * @param firstRolls the first are automatic captions in WebVTT: each cue repeats the line before (see SubtitleManager.Lane)
     */
    @Nullable
    public static Subtitle align(@NonNull Subtitle first, @NonNull Subtitle translation, boolean firstRolls) {
        List<Segment> a = segments(first, firstRolls);
        List<Segment> b = segments(translation, false);

        if (a.isEmpty() || b.isEmpty()) {
            return null;
        }

        Text textA = new Text(a);
        Text textB = new Text(b);
        boolean byNotes = count(textA.text, NOTE) >= MIN_NOTES && count(textB.text, NOTE) >= MIN_NOTES;
        List<int[]> unitsA = units(textA.text, byNotes);
        List<int[]> unitsB = units(textB.text, byNotes);

        if (unitsA.size() < 2 || unitsB.size() < 2 || unitsA.size() * MIN_CUES_PER_UNIT < a.size()) {
            return null;
        }

        List<int[][]> groups = pair(lengths(unitsA), lengths(unitsB));

        if (groups == null) {
            return null;
        }

        List<Segment> result = new ArrayList<>();

        for (int[][] group : groups) {
            int[] ia = group[0];
            int[] ib = group[1];

            if (ia.length == 0 || ib.length == 0) {
                continue;
            }

            StringBuilder text = new StringBuilder();

            for (int j : ib) {
                String unit = textB.text.substring(unitsB.get(j)[0], unitsB.get(j)[1]);

                if (text.length() > 0) {
                    text.append(' ');
                }

                text.append(byNotes ? NOTE + " " + unit + " " + NOTE : unit);
            }

            int from = textA.segmentAt(unitsA.get(ia[0])[0]);
            int to = textA.segmentAt(unitsA.get(ia[ia.length - 1])[1] - 1);
            show(result, a.subList(from, to + 1), text.toString());
        }

        return result.isEmpty() ? null : new Timeline(result);
    }

    /**
     * The video's own captions in another language, shifted into step with the first when they're off from them by one time (the
     * translations of some TED talks start 8.5 s early). Their cues stay as their translators made them: re-paired by length like
     * a translation, a sentence of another length lands under the wrong original, and a language that doesn't end its sentences
     * with stops (Japanese, Chinese) has none to pair. Null when they're in step, or off by no one time.
     *
     * @param first the first subtitles' file
     * @param second the video's own captions in another language
     * @param firstRolls the first are automatic captions in WebVTT (see #align)
     */
    @Nullable
    public static Subtitle shift(@NonNull Subtitle first, @NonNull Subtitle second, boolean firstRolls) {
        long[] a = starts(segments(first, firstRolls));
        long[] b = starts(segments(second, false));

        if (a.length == 0 || b.length == 0 || together(a, b, 0) >= IN_STEP_SHARE * a.length) {
            return null;
        }

        // The differences between their starts, by step: the shift most of them agree on
        int steps = (int) (MAX_SHIFT_US / SHIFT_STEP_US);
        int[] counts = new int[2 * steps + 1];
        int from = 0;

        for (long start : a) {
            while (from < b.length && b[from] < start - MAX_SHIFT_US) {
                from++;
            }

            for (int j = from; j < b.length && b[j] <= start + MAX_SHIFT_US; j++) {
                counts[(int) Math.round((double) (b[j] - start) / SHIFT_STEP_US) + steps]++;
            }
        }

        int near = (int) (TOGETHER_US / SHIFT_STEP_US);
        int bestStep = 0;
        int bestCount = -1;

        for (int k = 0; k < counts.length; k++) {
            int count = 0;

            for (int w = Math.max(0, k - near); w <= Math.min(counts.length - 1, k + near); w++) {
                count += counts[w];
            }

            // Of windows as full, the one around the most differences of a step: exact times all differ by the same
            if (count > bestCount || count == bestCount && counts[k] > counts[bestStep]) {
                bestCount = count;
                bestStep = k;
            }
        }

        // The shift: the middle of the differences in the window, each start's nearest
        long centerUs = (bestStep - steps) * SHIFT_STEP_US;
        long reachUs = near * SHIFT_STEP_US + SHIFT_STEP_US / 2;
        long[] differences = new long[a.length];
        int found = 0;

        for (long start : a) {
            int index = Util.binarySearchCeil(b, start + centerUs - reachUs, /* inclusive= */ true, /* stayInBounds= */ false);
            long nearest = Long.MAX_VALUE;

            for (int j = index; j < b.length && b[j] <= start + centerUs + reachUs; j++) {
                long difference = b[j] - start;

                if (nearest == Long.MAX_VALUE || Math.abs(difference - centerUs) < Math.abs(nearest - centerUs)) {
                    nearest = difference;
                }
            }

            if (nearest != Long.MAX_VALUE) {
                differences[found++] = nearest;
            }
        }

        if (found == 0) {
            return null;
        }

        Arrays.sort(differences, 0, found);
        long shiftUs = differences[found / 2];

        return together(a, b, shiftUs) >= SHIFTED_SHARE * a.length ? new Shifted(second, -shiftUs) : null;
    }

    private static long[] starts(List<Segment> segments) {
        long[] result = new long[segments.size()];

        for (int i = 0; i < result.length; i++) {
            result[i] = segments.get(i).startUs;
        }

        return result;
    }

    /**
     * How many of the starts a have one of b with them, b shifted back by shiftUs
     */
    private static int together(long[] a, long[] b, long shiftUs) {
        int result = 0;

        for (long start : a) {
            int index = Util.binarySearchCeil(b, start + shiftUs - TOGETHER_US, /* inclusive= */ true, /* stayInBounds= */ false);

            if (index < b.length && b[index] <= start + shiftUs + TOGETHER_US) {
                result++;
            }
        }

        return result;
    }

    /**
     * The text over the cues: the whole of it over all of them, or a long one spread over them by their share of the first's text
     */
    private static void show(List<Segment> out, List<Segment> span, String text) {
        if (text.length() <= SPREAD_CHARS || span.size() < 2) {
            out.add(new Segment(span.get(0).startUs, span.get(span.size() - 1).endUs, text));
            return;
        }

        String[] words = text.split(" ");
        int total = 0;

        for (Segment segment : span) {
            total += Math.max(1, segment.text.length());
        }

        int done = 0;
        int share = 0;

        for (int i = 0; i < span.size(); i++) {
            Segment segment = span.get(i);
            share += Math.max(1, segment.text.length());
            int upTo = i == span.size() - 1 ? words.length : Math.max(done, Math.round((float) share / total * words.length));

            if (upTo > done) {
                out.add(new Segment(segment.startUs, segment.endUs, join(words, done, upTo)));
                done = upTo;
            }
        }
    }

    /**
     * What the subtitle shows between each two of its events, in order. Automatic captions that roll show each line once: a cue
     * is the line before (its lines are joined, see WebvttCueParser) then the new one, and a moment of the line before alone
     * comes between them.
     */
    @VisibleForTesting
    static List<Segment> segments(Subtitle subtitle, boolean rolls) {
        List<Segment> result = new ArrayList<>();
        String previousNew = null;
        int count = subtitle.getEventTimeCount();

        for (int i = 0; i < count - 1; i++) {
            long startUs = subtitle.getEventTime(i);
            long endUs = subtitle.getEventTime(i + 1);

            // A time is there once for each cue that starts or ends at it
            if (endUs <= startUs) {
                continue;
            }

            StringBuilder builder = new StringBuilder();

            for (Cue cue : subtitle.getCues(startUs)) {
                if (cue.text != null) {
                    for (String line : LINE_BREAK.split(cue.text.toString().trim())) {
                        if (!line.isEmpty()) {
                            builder.append(builder.length() > 0 ? " " : "").append(line);
                        }
                    }
                }
            }

            String text = builder.toString();

            if (text.isEmpty()) {
                continue;
            }

            if (rolls) {
                if (endUs - startUs <= ROLL_GAP_US) {
                    continue;
                }

                if (previousNew != null && text.startsWith(previousNew)) {
                    text = text.substring(previousNew.length()).trim();
                }

                if (text.isEmpty()) {
                    continue;
                }

                previousNew = text;
            }

            Segment previous = result.isEmpty() ? null : result.get(result.size() - 1);

            // A cue's text shown on, while another starts or ends beside it
            if (previous != null && previous.endUs == startUs && previous.text.equals(text)) {
                result.set(result.size() - 1, new Segment(previous.startUs, endUs, text));
            } else {
                result.add(new Segment(startUs, endUs, text));
            }
        }

        return result;
    }

    /**
     * The units' character ranges: the lines between music notes, or the sentences
     */
    @VisibleForTesting
    static List<int[]> units(String text, boolean byNotes) {
        List<int[]> result = new ArrayList<>();

        if (byNotes) {
            int start = 0;

            while (start <= text.length()) {
                int end = text.indexOf(NOTE, start);
                end = end < 0 ? text.length() : end;
                addUnit(result, text, start, end);
                start = end + NOTE.length();
            }
        } else {
            Matcher matcher = SENTENCE_SPLIT.matcher(text);
            int start = 0;

            while (matcher.find()) {
                addUnit(result, text, start, matcher.start());
                start = matcher.end();
            }

            addUnit(result, text, start, text.length());
        }

        return result;
    }

    private static void addUnit(List<int[]> units, String text, int start, int end) {
        while (start < end && Character.isWhitespace(text.charAt(start))) {
            start++;
        }

        while (end > start && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }

        // Only words: not a note, a space or a dash alone
        if (end > start && WORD.matcher(text.substring(start, end)).find()) {
            units.add(new int[] {start, end});
        }
    }

    private static int[] lengths(List<int[]> units) {
        int[] result = new int[units.size()];

        for (int i = 0; i < result.length; i++) {
            result[i] = units.get(i)[1] - units.get(i)[0];
        }

        return result;
    }

    /**
     * The units paired by their lengths (Gale and Church): groups of the original's units and the translation's, in order. Looked
     * for near the diagonal only, and with three rows of costs, so a long video's thousands of sentences take little time and
     * memory. Null when the alignment leaves the band (counts too far apart).
     */
    @VisibleForTesting
    @Nullable
    static List<int[][]> pair(int[] a, int[] b) {
        int n = a.length;
        int m = b.length;
        long totalA = 0;
        long totalB = 0;

        for (int x : a) {
            totalA += x;
        }

        for (int x : b) {
            totalB += x;
        }

        double ratio = (double) Math.max(1, totalB) / Math.max(1, totalA);
        int band = Math.min(MAX_BAND, Math.max(MIN_BAND, Math.abs(n - m) + Math.max(n, m) / 10));
        int width = 2 * band + 1;
        // Of rows i, i - 1 and i - 2, by i % 3: a step goes back two rows at most
        double[][] costs = new double[3][width];
        byte[][] steps = new byte[n + 1][width];

        for (int i = 0; i <= n; i++) {
            double[] row = costs[i % 3];
            Arrays.fill(row, Double.POSITIVE_INFINITY);
            int center = diagonal(i, n, m);

            for (int j = Math.max(0, center - band); j <= Math.min(m, center + band); j++) {
                int col = j - center + band;

                if (i == 0 && j == 0) {
                    row[col] = 0;
                    continue;
                }

                double best = Double.POSITIVE_INFINITY;
                int bestStep = -1;

                for (int s = 0; s < STEPS.length; s++) {
                    int pi = i - STEPS[s][0];
                    int pj = j - STEPS[s][1];

                    if (pi < 0 || pj < 0) {
                        continue;
                    }

                    int pc = column(pi, pj, n, m, band);

                    if (pc < 0) {
                        continue;
                    }

                    double previous = costs[pi % 3][pc];

                    if (previous == Double.POSITIVE_INFINITY) {
                        continue;
                    }

                    double cost = previous + PRIORS[s] + match(sum(a, pi, STEPS[s][0]), sum(b, pj, STEPS[s][1]), ratio);

                    if (cost < best) {
                        best = cost;
                        bestStep = s;
                    }
                }

                row[col] = best;
                steps[i][col] = (byte) bestStep;
            }
        }

        int end = column(n, m, n, m, band);

        if (end < 0 || costs[n % 3][end] == Double.POSITIVE_INFINITY) {
            return null;
        }

        List<int[][]> groups = new ArrayList<>();
        int i = n;
        int j = m;

        while (i > 0 || j > 0) {
            int s = steps[i][column(i, j, n, m, band)];
            int di = STEPS[s][0];
            int dj = STEPS[s][1];
            groups.add(new int[][] {range(i - di, i), range(j - dj, j)});
            i -= di;
            j -= dj;
        }

        Collections.reverse(groups);

        return groups;
    }

    /**
     * How unlikely a translation of length lengthB is for an original of length lengthA (Gale and Church)
     */
    private static double match(int lengthA, int lengthB, double ratio) {
        if (lengthA == 0 && lengthB == 0) {
            return 0;
        }

        double mean = Math.max(1, (lengthA + lengthB / ratio) / 2);
        double delta = (lengthB - lengthA * ratio) / Math.sqrt(mean * VARIANCE);

        return delta * delta / 2;
    }

    private static int diagonal(int i, int n, int m) {
        return n == 0 ? 0 : (int) ((long) i * m / n);
    }

    /**
     * The column of (i, j) in its row of the band, -1 outside it
     */
    private static int column(int i, int j, int n, int m, int band) {
        int col = j - diagonal(i, n, m) + band;
        return col >= 0 && col <= 2 * band ? col : -1;
    }

    private static int sum(int[] values, int from, int count) {
        int result = 0;

        for (int k = from; k < from + count; k++) {
            result += values[k];
        }

        return result;
    }

    private static int[] range(int from, int to) {
        int[] result = new int[to - from];

        for (int k = 0; k < result.length; k++) {
            result[k] = from + k;
        }

        return result;
    }

    private static int count(String text, String part) {
        int result = 0;

        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + part.length())) {
            result++;
        }

        return result;
    }

    private static String join(String[] parts, int from, int to) {
        StringBuilder result = new StringBuilder();

        for (int k = from; k < to; k++) {
            if (result.length() > 0) {
                result.append(' ');
            }

            result.append(parts[k]);
        }

        return result.toString();
    }

    /**
     * A text shown from one time to another
     */
    @VisibleForTesting
    static final class Segment {
        final long startUs;
        final long endUs;
        @NonNull
        final String text;

        Segment(long startUs, long endUs, @NonNull String text) {
            this.startUs = startUs;
            this.endUs = endUs;
            this.text = text;
        }
    }

    /**
     * The segments' text in one, with where each one's text starts
     */
    private static final class Text {
        final String text;
        final int[] starts;

        Text(List<Segment> segments) {
            StringBuilder builder = new StringBuilder();
            starts = new int[segments.size()];

            for (int i = 0; i < segments.size(); i++) {
                if (builder.length() > 0) {
                    builder.append(' ');
                }

                starts[i] = builder.length();
                builder.append(segments.get(i).text);
            }

            text = builder.toString();
        }

        /**
         * The segment the character is in
         */
        int segmentAt(int index) {
            int found = Arrays.binarySearch(starts, index);
            return found >= 0 ? found : Math.max(0, -found - 2);
        }
    }

    /**
     * Segments as a subtitle: those at a time shown together, in order
     */
    @VisibleForTesting
    static final class Timeline implements Subtitle {
        private final List<Segment> mSegments;
        private final long[] mEventTimesUs;

        Timeline(List<Segment> segments) {
            mSegments = segments;
            long[] times = new long[segments.size() * 2];

            for (int i = 0; i < segments.size(); i++) {
                times[2 * i] = segments.get(i).startUs;
                times[2 * i + 1] = segments.get(i).endUs;
            }

            Arrays.sort(times);
            int count = 0;

            for (int i = 0; i < times.length; i++) {
                if (count == 0 || times[i] != times[count - 1]) {
                    times[count++] = times[i];
                }
            }

            mEventTimesUs = Arrays.copyOf(times, count);
        }

        @Override
        public int getNextEventTimeIndex(long timeUs) {
            int index = Util.binarySearchCeil(mEventTimesUs, timeUs, /* inclusive= */ false, /* stayInBounds= */ false);
            return index < mEventTimesUs.length ? index : C.INDEX_UNSET;
        }

        @Override
        public int getEventTimeCount() {
            return mEventTimesUs.length;
        }

        @Override
        public long getEventTime(int index) {
            return mEventTimesUs[index];
        }

        @Override
        public List<Cue> getCues(long timeUs) {
            StringBuilder text = null;

            for (Segment segment : mSegments) {
                if (segment.startUs <= timeUs && timeUs < segment.endUs) {
                    text = text == null ? new StringBuilder(segment.text) : text.append('\n').append(segment.text);
                }
            }

            return text == null ? Collections.emptyList() : Collections.singletonList(new Cue(text.toString()));
        }
    }

    /**
     * A subtitle shown so much later, earlier when it's negative
     */
    private static final class Shifted implements Subtitle {
        private final Subtitle mSubtitle;
        private final long mByUs;

        Shifted(Subtitle subtitle, long byUs) {
            mSubtitle = subtitle;
            mByUs = byUs;
        }

        @Override
        public int getNextEventTimeIndex(long timeUs) {
            return mSubtitle.getNextEventTimeIndex(timeUs - mByUs);
        }

        @Override
        public int getEventTimeCount() {
            return mSubtitle.getEventTimeCount();
        }

        @Override
        public long getEventTime(int index) {
            return mSubtitle.getEventTime(index) + mByUs;
        }

        @Override
        public List<Cue> getCues(long timeUs) {
            return mSubtitle.getCues(timeUs - mByUs);
        }
    }
}
