package com.liskovsoft.smartyoutubetv2.tv.ui.settingscards;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.ListView;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * The list under the search bar of the settings screens (see SettingsSearchBar): as high as its rows, up to
 * settings_search_results_height or the room it has, and it scrolls past that. The rows are as high as their texts: neither a blank
 * end under a few low ones, nor a list that goes on under the screen with a few high ones.
 */
public class SettingsSearchList extends ListView {
    private int mMaxHeight;

    public SettingsSearchList(Context context, AttributeSet attrs) {
        super(context, attrs);
        mMaxHeight = getResources().getDimensionPixelSize(R.dimen.settings_search_results_height);
    }

    /**
     * @param room from its top to where it ends at the latest
     */
    public void setRoom(int room) {
        int maxHeight = Math.min(room, getResources().getDimensionPixelSize(R.dimen.settings_search_results_height));

        if (maxHeight > 0 && maxHeight != mMaxHeight) {
            mMaxHeight = maxHeight;
            requestLayout();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int height = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED ?
                mMaxHeight : Math.min(mMaxHeight, MeasureSpec.getSize(heightMeasureSpec));
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
    }
}
