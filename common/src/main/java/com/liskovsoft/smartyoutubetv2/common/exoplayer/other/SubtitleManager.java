package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build.VERSION;
import android.util.TypedValue;
import android.view.View;
import android.view.accessibility.CaptioningManager;
import android.view.accessibility.CaptioningManager.CaptionStyle;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;
import com.google.android.exoplayer2.text.CaptionStyleCompat;
import com.google.android.exoplayer2.text.Cue;
import com.google.android.exoplayer2.text.TextOutput;
import com.google.android.exoplayer2.ui.SubtitleView;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.CaptionStylesData;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataChangeBase.OnDataChange;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import java.util.ArrayList;
import java.util.List;

public class SubtitleManager implements TextOutput, OnDataChange {
    private static final String TAG = SubtitleManager.class.getSimpleName();
    private final SubtitleView mSubtitleView;
    private final Context mContext;
    private final List<SubtitleStyle> mSubtitleStyles = new ArrayList<>();
    private final AppPrefs mPrefs;
    private final PlayerData mPlayerData;
    private final CaptionStylesData mCaptionStylesData;
    // The first track's cues and the second's shown under them (see SecondSubtitles)
    private final Lane mFirstLane = new Lane();
    private final Lane mSecondLane = new Lane();

    public static class SubtitleStyle {
        public final int nameResId;
        public final int subsColorResId;
        public final int backgroundColorResId;
        public final int captionStyle;

        public SubtitleStyle(int nameResId) {
            this(nameResId, -1, -1, -1);
        }

        public SubtitleStyle(int nameResId, int subsColorResId, int backgroundColorResId, int captionStyle) {
            this.nameResId = nameResId;
            this.subsColorResId = subsColorResId;
            this.backgroundColorResId = backgroundColorResId;
            this.captionStyle = captionStyle;
        }

        public boolean isSystem() {
            return subsColorResId == -1 && backgroundColorResId == -1 && captionStyle == -1;
        }
    }

    public SubtitleManager(SubtitleView subtitleView) {
        mContext = subtitleView.getContext();
        mSubtitleView = subtitleView;
        mPrefs = AppPrefs.instance(mContext);
        mPlayerData = PlayerData.instance(mContext);
        mPlayerData.setOnChange(this);
        mCaptionStylesData = CaptionStylesData.instance(mContext);
        mCaptionStylesData.setOnChange(this);
        configureSubtitleView();
    }

    @Override
    public void onDataChange() {
        configureSubtitleView();
    }

    @Override
    public void onCues(List<Cue> cues) {
        if (mSubtitleView == null) {
            return;
        }

        List<Cue> first = new ArrayList<>(cues.size());
        List<Cue> second = new ArrayList<>();
        SecondSubtitles.split(cues, first, second);
        // A second track's, in the middle at the bottom under the first's
        List<Cue> under = mSecondLane.align(StyledCaptions.withJoinedLines(second));

        // In the colors, italics and places their author gave them (see StyledCaptions)
        if (mCaptionStylesData.isApplied() && StyledCaptions.containsStyled(first)) {
            List<Cue> placed = StyledCaptions.withUnder(StyledCaptions.place(first), under);

            // One at the top and one at the bottom. When the subtitle position setting raises the bottom one near the top one: together
            // where it's raised, one under the other, not drawn over each other
            mSubtitleView.setCues(StyledCaptions.areApart(placed, mPlayerData.getSubtitlePosition())
                    ? placed : StyledCaptions.together(placed));
            mFirstLane.reset();
        } else {
            List<Cue> shown = new ArrayList<>(mFirstLane.align(StyledCaptions.withJoinedLines(first)));
            shown.addAll(under);
            // All in the middle at the bottom: together, one under the other, not drawn over each other
            mSubtitleView.setCues(StyledCaptions.together(shown));
        }
    }

    public void show(boolean show) {
        if (mSubtitleView != null) {
            mSubtitleView.setVisibility(show ? View.VISIBLE : View.GONE);
        }
    }

    private List<SubtitleStyle> getSubtitleStyles() {
        return mSubtitleStyles;
    }

    private SubtitleStyle getSubtitleStyle() {
        return mPlayerData.getSubtitleStyle();
    }

    private void setSubtitleStyle(SubtitleStyle subtitleStyle) {
        mPlayerData.setSubtitleStyle(subtitleStyle);
        configureSubtitleView();
    }

    /**
     * One track's cues, all in the middle at the bottom (see #align). The same cues again give what they gave: they're sent again
     * when only the other track's change (see SecondSubtitles), and the repeated lines fix taken twice cut a line out of itself.
     */
    @VisibleForTesting
    static final class Lane {
        @Nullable
        private CharSequence mBuffer;
        @Nullable
        private List<String> mLastKeys;
        @Nullable
        private List<Cue> mLastAligned;

        List<Cue> align(List<Cue> cues) {
            List<String> keys = keysOf(cues);

            if (mLastAligned != null && keys.equals(mLastKeys)) {
                return mLastAligned;
            }

            List<Cue> aligned = forceCenterAlignment(cues);
            mLastKeys = keys;
            mLastAligned = aligned;

            return aligned;
        }

        /**
         * The cues before are no longer the ones shown before the next
         */
        void reset() {
            mBuffer = null;
            mLastKeys = null;
            mLastAligned = null;
        }

        private static List<String> keysOf(List<Cue> cues) {
            List<String> keys = new ArrayList<>(cues.size());

            for (Cue cue : cues) {
                keys.add((cue instanceof Sentences.SentenceCue ? "s:" : "c:") + cue.text);
            }

            return keys;
        }

        private List<Cue> forceCenterAlignment(List<Cue> cues) {
            List<Cue> result = new ArrayList<>();

            for (Cue cue : cues) {
                // An image (e.g. TTML's): nothing to put in the middle
                if (cue.text == null) {
                    continue;
                }

                // Already one sentence of the text as said, centered (see Sentences)
                if (cue instanceof Sentences.SentenceCue) {
                    result.add(cue);
                    mBuffer = null;
                    continue;
                }

                // Autogenerated subs repeated lines fix
                final String textStr = cue.text.toString();
                if (Helpers.endsWithAny(textStr, "\n", " ")) { // vtt subs format
                    mBuffer = textStr;
                } else if (textStr.contains("\n")) { // ttml subs format
                    CharSequence text;

                    if (mBuffer != null && textStr.contains(mBuffer)) {
                        text = textStr.replace(mBuffer, "").replace("\n", "");
                    } else {
                        text = textStr;
                    }

                    result.add(new Cue(text)); // sub centered by default

                    String[] split = textStr.split("\n");
                    mBuffer = split.length == 2 ? split[1] : textStr;
                } else {
                    CharSequence text = mBuffer != null ? textStr.replace(mBuffer, "") : textStr;
                    result.add(new Cue(text)); // sub centered by default
                    mBuffer = text;
                }
            }

            return result;
        }
    }

    private void configureSubtitleView() {
        if (mSubtitleView != null) {
            // Only the colors and italics of the captions that have them (see StyledCaptions), not their sizes: the size setting's kept
            mSubtitleView.setApplyEmbeddedStyles(mCaptionStylesData.isApplied());
            mSubtitleView.setApplyEmbeddedFontSizes(false);

            SubtitleStyle subtitleStyle = getSubtitleStyle();

            if (subtitleStyle.isSystem()) {
                if (VERSION.SDK_INT >= 19) {
                    applySystemStyle();
                }
            } else {
                applyStyle(subtitleStyle);
            }

            mSubtitleView.setBottomPaddingFraction(mPlayerData.getSubtitlePosition());
        }
    }

    private void applyStyle(SubtitleStyle subtitleStyle) {
        int textColor = ContextCompat.getColor(mContext, subtitleStyle.subsColorResId);
        int outlineColor = ContextCompat.getColor(mContext, R.color.black);
        int backgroundColor = ContextCompat.getColor(mContext, subtitleStyle.backgroundColorResId);

        CaptionStyleCompat style =
                new CaptionStyleCompat(textColor,
                        backgroundColor, Color.TRANSPARENT,
                        subtitleStyle.captionStyle,
                        outlineColor, Typeface.DEFAULT_BOLD);
        mSubtitleView.setStyle(style);

        float textSize = getTextSizePx();
        mSubtitleView.setFixedTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);
    }

    @RequiresApi(19)
    private void applySystemStyle() {
        CaptioningManager captioningManager =
                (CaptioningManager) mContext.getSystemService(Context.CAPTIONING_SERVICE);

        if (captioningManager != null) {
            CaptionStyle userStyle = captioningManager.getUserStyle();

            CaptionStyleCompat style =
                    new CaptionStyleCompat(userStyle.foregroundColor,
                            userStyle.backgroundColor, VERSION.SDK_INT >= 21 ? userStyle.windowColor : Color.TRANSPARENT,
                            userStyle.edgeType,
                            userStyle.edgeColor, userStyle.getTypeface());
            mSubtitleView.setStyle(style);

            float textSizePx = getTextSizePx();
            mSubtitleView.setFixedTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx * captioningManager.getFontScale());
        }
    }

    private float getTextSizePx() {
        float textSizePx = mSubtitleView.getContext().getResources().getDimension(R.dimen.subtitle_text_size);
        return textSizePx * mPlayerData.getSubtitleScale();
    }
}
