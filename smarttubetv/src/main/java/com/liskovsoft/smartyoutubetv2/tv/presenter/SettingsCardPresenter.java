package com.liskovsoft.smartyoutubetv2.tv.presenter;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Build.VERSION;
import android.text.Layout;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.View.MeasureSpec;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.leanback.widget.Presenter;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;
import com.liskovsoft.smartyoutubetv2.tv.ui.settingscards.SettingsCardLongPress;
import com.liskovsoft.smartyoutubetv2.tv.util.ViewUtil;

public class SettingsCardPresenter extends Presenter {
    private int mDefaultBackgroundColor;
    private int mDefaultTextColor;
    private int mSelectedBackgroundColor;
    private int mSelectedTextColor;
    private OnCardLongPressedListener mLongPressedListener;

    public interface OnCardLongPressedListener {
        /**
         * @return the press was used: the card isn't opened (see SettingsCardLongPress)
         */
        boolean onCardLongPressed(SettingsItem item);
    }

    /**
     * A long press of OK on a card, or the Menu key
     */
    public void setOnCardLongPressedListener(OnCardLongPressedListener listener) {
        mLongPressedListener = listener;
    }

    @Override
    public ViewHolder onCreateViewHolder(ViewGroup parent) {
        Context context = parent.getContext();

        mDefaultBackgroundColor = ModernColorScheme.cardBackground(context, false);
        mDefaultTextColor =
                ContextCompat.getColor(context, R.color.card_default_text);
        mSelectedBackgroundColor =
                ContextCompat.getColor(context, R.color.card_selected_background_white);
        mSelectedTextColor =
                ContextCompat.getColor(context, R.color.card_selected_text_grey);

        @SuppressLint("InflateParams")
        View container = LayoutInflater.from(context).inflate(R.layout.settings_card, null);
        container.setBackgroundColor(mDefaultBackgroundColor);
        //if (VERSION.SDK_INT >= 23 && MainUIData.instance(context).isUiTweakEnabled(MainUIData.UI_TWEAK_ROUNDED_CORNERS)) {
        //    container.setForeground(ContextCompat.getDrawable(context, R.drawable.lb_card_outline));
        //}

        TextView textView = container.findViewById(R.id.settings_title);
        textView.setBackgroundColor(mDefaultBackgroundColor);
        textView.setTextColor(mDefaultTextColor);

        ViewUtil.setTextScrollSpeed(textView, getCardTextScrollSpeed(context));

        container.setOnFocusChangeListener((v, hasFocus) -> {
            int backgroundColor = hasFocus ? mSelectedBackgroundColor : mDefaultBackgroundColor;
            int textColor = hasFocus ? mSelectedTextColor : mDefaultTextColor;
            
            textView.setBackgroundColor(backgroundColor);
            textView.setTextColor(textColor);

            if (hasFocus) {
                ViewUtil.enableMarquee(textView);
            } else {
                ViewUtil.disableMarquee(textView);
            }
        });

        return new CardViewHolder(container, textView);
    }

    @Override
    public void onBindViewHolder(ViewHolder viewHolder, Object item) {
        SettingsItem settingsItem = (SettingsItem) item;

        ((CardViewHolder) viewHolder).setTitle(settingsItem.title);

        if (settingsItem.imageResId > 0) {
            Context context = viewHolder.view.getContext();
            ImageView imageView = viewHolder.view.findViewById(R.id.settings_image);
            imageView.setImageDrawable(ContextCompat.getDrawable(context, settingsItem.imageResId));
            imageView.setVisibility(View.VISIBLE);
        }

        SettingsCardLongPress.attach(viewHolder.view,
                () -> mLongPressedListener != null && mLongPressedListener.onCardLongPressed(settingsItem));
    }

    @Override
    public void onUnbindViewHolder(ViewHolder viewHolder) {
        SettingsCardLongPress.detach(viewHolder.view);
    }

    protected boolean isCardTextAutoScrollEnabled(Context context) {
        return MainUIData.instance(context).isCardTextAutoScrollEnabled();
    }

    protected float getCardTextScrollSpeed(Context context) {
        return MainUIData.instance(context).getCardTextScrollSpeed();
    }

    /**
     * The title is whole: a longer one (e.g. in Armenian) is smaller, to two thirds of its size in one line, as the titles of the screens
     * (see ModernSettingsTitle), then in two lines. The card stays as high, and a title in one line is on the same line as the other
     * cards'.
     */
    private static final class CardViewHolder extends ViewHolder {
        private final TextView mTitle;
        private final int mTitleWidth;
        /**
         * As laid out: changed only for a title that doesn't fit
         */
        private final float mTitleSize;
        private final int mTitlePadding;

        CardViewHolder(View view, TextView title) {
            super(view);
            mTitle = title;
            mTitleWidth = title.getResources().getDimensionPixelSize(R.dimen.settings_card_width);
            mTitleSize = title.getTextSize();
            mTitlePadding = title.getPaddingTop();
        }

        void setTitle(@Nullable String title) {
            // The card may have had another title
            mTitle.setSingleLine(true);
            setTitlePadding(mTitlePadding, mTitlePadding);
            setTitleSize(mTitleSize);
            mTitle.setText(title);

            if (title == null || isTitleWhole()) {
                return;
            }

            int height = mTitle.getMeasuredHeight();
            int baseline = mTitle.getBaseline();

            for (float size = mTitleSize - 1; size >= mTitleSize * 2 / 3; size--) {
                setTitleSize(size);

                if (isTitleWhole()) {
                    int above = baseline - mTitle.getBaseline();
                    int below = height - mTitle.getMeasuredHeight() - above;
                    setTitlePadding(mTitlePadding + above, mTitlePadding + below);
                    return;
                }
            }

            mTitle.setSingleLine(false);
            mTitle.setMaxLines(2);
            setTitlePadding(0, 0);

            for (float size = mTitle.getTextSize(); (!isTitleWhole() || mTitle.getMeasuredHeight() > height) && size > mTitleSize / 2; ) {
                setTitleSize(--size);
            }

            int room = Math.max(0, height - mTitle.getMeasuredHeight());
            setTitlePadding(room / 2, room - room / 2);
        }

        private void setTitleSize(float size) {
            mTitle.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        }

        private void setTitlePadding(int top, int bottom) {
            mTitle.setPadding(mTitlePadding, top, mTitlePadding, bottom);
        }

        /**
         * Measured as in the card
         */
        private boolean isTitleWhole() {
            mTitle.measure(MeasureSpec.makeMeasureSpec(mTitleWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            Layout layout = mTitle.getLayout();

            return layout == null || layout.getEllipsisCount(layout.getLineCount() - 1) == 0;
        }
    }
}
