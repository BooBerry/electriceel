package com.liskovsoft.smartyoutubetv2.tv.ui.channeluploads;

import android.app.Activity;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.leanback.widget.SearchOrbView;
import androidx.leanback.widget.VerticalGridView;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.ChannelUploadsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.SearchPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.interfaces.VideoGroupPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelUploadsView;
import com.liskovsoft.smartyoutubetv2.common.utils.SimpleEditDialog;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.video.VideoGridFragment;
import com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.misc.ProgressBarManager;

/**
 * A channel's uploads or a playlist, as a grid. Over it, the buttons of the classic title (see fragment_channel_uploads): the search
 * button, and a playlist's Videos/Shorts toggle (see ChannelUploadsPresenter.toggleKind) right after it.
 */
public class ChannelUploadsFragment extends VideoGridFragment implements ChannelUploadsView {
    private static final String SELECTED_ITEM_INDEX = "SelectedItemIndex";
    private ProgressBarManager mProgressBarManager;
    private ChannelUploadsPresenter mChannelUploadsPresenter;
    private boolean mIsFragmentCreated;
    private int mRestoredItemIndex = -1;
    // The buttons of the title (see setupTitle), and the Videos/Shorts toggle of the playlist shown (see setKind)
    private View mTitle;
    private SearchOrbView mSearchOrb;
    private SearchOrbView mKindOrb;
    private boolean mHasKindToggle;
    private boolean mIsShortsKind;
    // The orb shows them (see updateKindOrb)
    private boolean mIsKindOrbShown;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(null); // Real restore takes place in the presenter

        mRestoredItemIndex = savedInstanceState != null ? savedInstanceState.getInt(SELECTED_ITEM_INDEX, -1) : -1;
        mIsFragmentCreated = true;
        mChannelUploadsPresenter = ChannelUploadsPresenter.instance(getContext());
        mChannelUploadsPresenter.setView(this);

        mProgressBarManager = new ProgressBarManager();
    }

    @Override
    protected VideoGroupPresenter getMainPresenter() {
        return ChannelUploadsPresenter.instance(getContext());
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);

        // Not robust. Because tab content often changed after reloading.
        outState.putInt(SELECTED_ITEM_INDEX, getPosition());
    }

    @Override
    public void onActivityCreated(@Nullable Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);

        // Don't move to onCreateView
        mProgressBarManager.setRootView((ViewGroup) getActivity().findViewById(android.R.id.content).getRootView());

        setupTitle();

        mChannelUploadsPresenter.onViewInitialized();

        // Restore state after crash
        setPosition(mRestoredItemIndex);
        mRestoredItemIndex = -1;
    }

    /**
     * Up from the first row goes to the search button of the title (the grid doesn't let the focus out by itself), as on the main screen.
     * The title shows while the first row is selected (see showOrHideTitle).
     * @return true if consumed
     */
    public boolean onUpKey() {
        VerticalGridView grid = getBrowseGrid();

        if (grid == null || mTitle == null || mSearchOrb == null || !grid.hasFocus() || mTitle.getVisibility() != View.VISIBLE) {
            return false;
        }

        return mSearchOrb.requestFocus();
    }

    /**
     * The buttons of the title, as the browse title has them: the search button in its colors, the Videos/Shorts toggle in the colors of
     * the others
     */
    private void setupTitle() {
        Activity activity = getActivity();

        if (activity == null) {
            return;
        }

        mTitle = activity.findViewById(R.id.channel_uploads_title);
        mSearchOrb = activity.findViewById(R.id.channel_uploads_search_orb);
        mKindOrb = activity.findViewById(R.id.channel_uploads_kind_orb);

        if (mTitle == null || mSearchOrb == null || mKindOrb == null) {
            return;
        }

        // As the browse title's search button (see BrowseFragment.setupUi)
        int accentColorRes = Helpers.getThemeAttr(activity, R.attr.brandAccentColor);
        mSearchOrb.setOrbColors(new SearchOrbView.Colors(ContextCompat.getColor(activity, accentColorRes)));
        mSearchOrb.setOnOrbClickedListener(v -> onSearchClicked());
        mKindOrb.setOnOrbClickedListener(v -> mChannelUploadsPresenter.toggleKind());
        updateKindOrb();
    }

    /**
     * Inside the playlist shown, as Search in playlist of its cards' menu does (see ChannelUploadsPresenter.onSearchSubmit), the query
     * of its results shown to change it. YouTube's search otherwise (e.g. the uploads of a channel, a mix), as the browse title's.
     */
    private void onSearchClicked() {
        if (!mChannelUploadsPresenter.canSearch()) {
            SearchPresenter.instance(getContext()).startSearch(null);
            return;
        }

        SimpleEditDialog.showSearch(getContext(), getString(R.string.search_in_playlist), mChannelUploadsPresenter.getSearchQuery(), query -> {
            if (!TextUtils.isEmpty(query)) {
                mChannelUploadsPresenter.onSearchSubmit(query);
            }
            return true;
        });
    }

    /**
     * The kind the playlist shows, by its icon. Right after the search button, spaced as the browse title's buttons; gone without the
     * toggle (e.g. the uploads of a channel).
     */
    private void updateKindOrb() {
        if (mKindOrb == null || getContext() == null) {
            return;
        }

        if (!mHasKindToggle && mKindOrb.hasFocus() && mSearchOrb != null) {
            mSearchOrb.requestFocus();
        }

        mKindOrb.setVisibility(mHasKindToggle ? View.VISIBLE : View.GONE);
        mKindOrb.setOrbIcon(ContextCompat.getDrawable(getContext(), mIsShortsKind ? R.drawable.modern_ic_shorts : R.drawable.modern_ic_smart_display));
        // By its icon alone, no tooltip. Its name only for what reads the screen aloud.
        mKindOrb.setContentDescription(getString(mIsShortsKind ? R.string.header_shorts : R.string.context_menu_videos));
        mIsKindOrbShown = true;
    }

    /**
     * The buttons of the title go with the first row, as the browse title does (see GridFragment.showOrHideTitle): the rows below it
     * scroll through their place
     */
    @Override
    protected void showOrHideTitle() {
        super.showOrHideTitle();

        VerticalGridView grid = getBrowseGrid();
        int position = getSelectedPosition();

        if (mTitle == null || grid == null || grid.findViewHolderForAdapterPosition(position) == null) {
            return;
        }

        mTitle.setVisibility(grid.hasPreviousViewInSameRow(position) ? View.INVISIBLE : View.VISIBLE);
    }

    /**
     * The first cards, and the ones that take the place of the cards shown (the results of a search, the playlist back), take the
     * focus from the search button, as the modern skins' search box gives it. Not from the Videos/Shorts toggle: it can be pressed
     * again.
     */
    @Override
    public void update(VideoGroup group) {
        boolean wasEmpty = isEmpty();

        super.update(group);

        VerticalGridView grid = getBrowseGrid();

        if (grid != null && !grid.hasFocus() && !isEmpty() && (wasEmpty || group.getAction() == VideoGroup.ACTION_REPLACE)
                && (mKindOrb == null || !mKindOrb.hasFocus())) {
            grid.requestFocus();
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        // The activity of another skin may have taken its place already (see Skins)
        if (!mChannelUploadsPresenter.isReplacedView(this)) {
            mChannelUploadsPresenter.onViewDestroyed();
        }
    }

    public void onFinish() {
        mChannelUploadsPresenter.onFinish();
    }

    /**
     * @return true if consumed: the results of a search close, the playlist is back
     */
    public boolean onBackPressed() {
        return mChannelUploadsPresenter.onBack();
    }

    /**
     * No search box here: the search is the search button of the title (see onSearchClicked) and the Search in playlist item of the
     * cards' menu (see VideoMenuPresenter)
     */
    @Override
    public void setSearchEnabled(boolean enabled) {
        // NOP
    }

    @Override
    public void setSearchQuery(@Nullable String query) {
        // NOP
    }

    /**
     * The toggle shows the kind. The grid is made again for the cards of the other kind, empty: the presenter shows them (see
     * ChannelUploadsPresenter.toggleKind).
     */
    @Override
    public void setKind(boolean hasToggle, boolean isShorts) {
        boolean isShortsKind = hasToggle && isShorts;
        // Told again with each page: its tooltip isn't set again then
        boolean isChanged = !mIsKindOrbShown || hasToggle != mHasKindToggle || isShortsKind != mIsShortsKind;
        mHasKindToggle = hasToggle;
        mIsShortsKind = isShortsKind;

        if (isChanged) {
            updateKindOrb();
        }

        setShortsCards(isShortsKind);
    }

    @Override
    public void onResume() {
        super.onResume();

        if (!mIsFragmentCreated) {
            mChannelUploadsPresenter.onViewResumed();
        }

        mIsFragmentCreated = false;
    }

    @Override
    public void showProgressBar(boolean show) {
        if (show) {
            mProgressBarManager.show();
        } else {
            mProgressBarManager.hide();
        }
    }
}
