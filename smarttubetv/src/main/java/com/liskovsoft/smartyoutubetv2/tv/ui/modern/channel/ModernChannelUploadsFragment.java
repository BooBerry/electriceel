package com.liskovsoft.smartyoutubetv2.tv.ui.modern.channel;

import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.leanback.widget.SinglePresenterSelector;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.ChannelUploadsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelUploadsView;
import com.liskovsoft.smartyoutubetv2.common.utils.SimpleEditDialog;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.presenter.CardHold;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.browse.ModernGridView;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernSpinner;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.search.ModernVoiceMic;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.search.ModernVoiceSearch;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets.ModernCardPresenter;

/**
 * Uploads of a channel opened from the channels section, or a playlist: grid of tiles. A playlist has the mic and the search box of
 * the main screen, on the same pixels as in its top bar (modern_top_bar), searching inside it (see ChannelUploadsPresenter): the
 * results take the place of its tiles, Back brings them back.
 */
public class ModernChannelUploadsFragment extends Fragment implements ChannelUploadsView {
    private static final String SELECTED_ITEM_INDEX = "SelectedItemIndex";
    private ChannelUploadsPresenter mPresenter;
    private ModernGridView mGrid;
    private View mProgress;
    private View mSearchGroup;
    private TextView mSearchBox;
    private ModernVoiceMic mVoiceMic;
    private ModernVoiceSearch mVoice;
    private boolean mIsFragmentCreated;
    private int mRestoredItemIndex = -1;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(null);
        mRestoredItemIndex = savedInstanceState != null ? savedInstanceState.getInt(SELECTED_ITEM_INDEX, -1) : -1;
        mIsFragmentCreated = true;
        mPresenter = ChannelUploadsPresenter.instance(getContext());
        mPresenter.setView(this);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        FrameLayout root = new FrameLayout(requireContext());
        // Not clipping: the mic throbs past its edges while it listens (see ModernVoiceMic). The grid clips itself.
        root.setClipChildren(false);
        // A gradient color scheme shows its gradient, as behind the other screens
        Drawable gradient = ModernColorScheme.backgroundDrawable(requireContext());

        if (gradient != null) {
            root.setBackground(gradient);
        } else {
            root.setBackgroundColor(ModernColorScheme.shelfBackground(requireContext()));
        }

        Resources res = getResources();
        ModernCardPresenter cardPresenter = new ModernCardPresenter();
        // As the classic screens: the cards bound together show together, with their images (see CardHold)
        cardPresenter.enableImageHold(new CardHold());
        cardPresenter.setOnItemViewLongPressedListener((viewHolder, item) -> {
            if (item instanceof Video) {
                mPresenter.onVideoItemLongClicked((Video) item);
            }
        });
        mGrid = new ModernGridView(requireContext(), mPresenter, new SinglePresenterSelector(cardPresenter));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        params.topMargin = res.getDimensionPixelSize(R.dimen.modern_first_shelf_y);
        root.addView(mGrid, params);

        addSearchGroup(inflater, root);

        ProgressBar progress = ModernSpinner.create(requireContext());
        progress.setVisibility(View.GONE);
        int spinnerSize = res.getDimensionPixelSize(R.dimen.modern_spinner_size);
        root.addView(progress, new FrameLayout.LayoutParams(spinnerSize, spinnerSize, android.view.Gravity.CENTER));
        mProgress = progress;

        return root;
    }

    /**
     * The mic and the search box, as on the channel screen (modern_channel). Above the grid, which starts below them: shown or not,
     * nothing else moves. Hidden until a playlist that can be searched is shown (see setSearchEnabled).
     */
    private void addSearchGroup(LayoutInflater inflater, FrameLayout root) {
        Resources res = getResources();
        LinearLayout searchGroup = new LinearLayout(requireContext());
        searchGroup.setOrientation(LinearLayout.HORIZONTAL);
        searchGroup.setClipChildren(false);
        inflater.inflate(R.layout.modern_search_box, searchGroup, true);
        searchGroup.setVisibility(View.INVISIBLE);

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                res.getDimensionPixelSize(R.dimen.modern_search_box_height));
        params.setMarginStart(res.getDimensionPixelSize(R.dimen.modern_content_left));
        params.topMargin = res.getDimensionPixelSize(R.dimen.modern_topbar_top);
        root.addView(searchGroup, params);
        mSearchGroup = searchGroup;

        mSearchBox = searchGroup.findViewById(R.id.modern_top_bar_search);
        // Before a query: what it searches, not the main screen's Search (see setSearchQuery)
        mSearchBox.setText(R.string.search_box_playlists);
        mSearchBox.setOnClickListener(v -> showSearchKeyboard());
        ImageView mic = searchGroup.findViewById(R.id.modern_top_bar_mic);
        // Listening in the accent of the scheme and throbbing, as the mic of the search screen
        mVoiceMic = new ModernVoiceMic(mic);
        mic.setOnClickListener(v -> mVoice.start());
        mVoice = new ModernVoiceSearch(requireContext(), new ModernVoiceSearch.Callback() {
            @Override
            public void onListening(boolean listening) {
                mVoiceMic.setListening(listening);

                if (listening) {
                    mSearchBox.setText(R.string.lb_search_bar_hint_speech);
                } else {
                    setSearchQuery(mPresenter.getSearchQuery());
                }
            }

            @Override
            public void onPartialResult(String text) {
                mSearchBox.setText(text);
            }

            @Override
            public void onResult(String text) {
                if (!TextUtils.isEmpty(text)) {
                    mPresenter.onSearchSubmit(text);
                }
            }

            @Override
            public void onUnavailable() {
                // As the search screen: the keyboard, with its own voice input where it has one
                showSearchKeyboard();
            }
        });
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mPresenter.onViewInitialized();
        mGrid.setPosition(mRestoredItemIndex);
        mRestoredItemIndex = -1;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(SELECTED_ITEM_INDEX, mGrid.getPosition());
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!mIsFragmentCreated) {
            mPresenter.onViewResumed();
        }
        mIsFragmentCreated = false;
    }

    @Override
    public void onPause() {
        super.onPause();
        mVoice.stop();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        // The activity of another skin may have taken its place already (see Skins)
        if (!mPresenter.isReplacedView(this)) {
            mPresenter.onViewDestroyed();
        }
    }

    public void onFinish() {
        mPresenter.onFinish();
    }

    /**
     * Up from the first row goes to the search box (the grid doesn't let the focus out by itself), as on the main screen
     * @return true if consumed
     */
    public boolean onUpKey() {
        if (mGrid == null || mSearchGroup == null || mSearchGroup.getVisibility() != View.VISIBLE || !mGrid.isFocusInFirstRow()) {
            return false;
        }

        return mSearchBox.requestFocus();
    }

    /**
     * @return true if consumed: the results of a search close, the playlist is back
     */
    public boolean onBackPressed() {
        return mPresenter.onBack();
    }

    @Override
    public void update(VideoGroup videoGroup) {
        mGrid.update(videoGroup);
        // On the search box, only the cards that take the place of the ones shown (the results, or the playlist back) take the focus,
        // not the next page or a card changed meanwhile
        boolean isSearchFocused = mSearchGroup != null && mSearchGroup.hasFocus();
        if (!mGrid.hasFocus() && (!isSearchFocused || videoGroup.getAction() == VideoGroup.ACTION_REPLACE)) {
            mGrid.focusContent();
        }
    }

    @Override
    public void showProgressBar(boolean show) {
        if (mProgress != null) {
            mProgress.setVisibility(show ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    public void clear() {
        mGrid.clear();
    }

    @Override
    public int getPosition() {
        return mGrid.getPosition();
    }

    @Override
    public void setPosition(int index) {
        // Once the cards just added are laid out (the post runs after the layout they asked for). Selected before, a card past the
        // first column of the first row lays its row out from itself, and the grid never adds the cards before it: the playlist
        // came back from the results with its first card missing.
        mGrid.post(() -> mGrid.setPosition(index));
    }

    @Override
    public void setSearchEnabled(boolean enabled) {
        if (mSearchGroup == null) {
            return;
        }

        // Kept in place when hidden (e.g. the uploads of a channel, a mix): the screen is the same either way
        if (!enabled && mSearchGroup.hasFocus()) {
            mGrid.focusContent();
        }

        mSearchGroup.setVisibility(enabled ? View.VISIBLE : View.INVISIBLE);
    }

    @Override
    public void setSearchQuery(@Nullable String query) {
        if (mSearchBox == null) {
            return;
        }

        if (query != null) {
            mSearchBox.setText(query);
        } else {
            mSearchBox.setText(R.string.search_box_playlists);
        }
    }

    private void showSearchKeyboard() {
        SimpleEditDialog.showSearch(getContext(), getString(R.string.search_in_playlist), mPresenter.getSearchQuery(), query -> {
            if (!TextUtils.isEmpty(query)) {
                mPresenter.onSearchSubmit(query);
            }
            return true;
        });
    }
}
