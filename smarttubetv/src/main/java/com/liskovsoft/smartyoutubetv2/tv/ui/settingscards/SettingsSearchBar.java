package com.liskovsoft.smartyoutubetv2.tv.ui.settingscards;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.Layout;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;
import androidx.core.widget.ImageViewCompat;
import androidx.core.widget.TextViewCompat;

import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.settingssearch.SettingEntry;
import com.liskovsoft.smartyoutubetv2.common.settingssearch.SettingsCatalog;
import com.liskovsoft.smartyoutubetv2.common.settingssearch.SettingsSearch;
import com.liskovsoft.smartyoutubetv2.common.settingssearch.SettingsSearchHistory;
import com.liskovsoft.smartyoutubetv2.common.utils.TypingCorrection;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;

import java.util.ArrayList;
import java.util.List;

/**
 * The search bar of the settings screens, under their title: the settings whose name has the text are listed
 * under it as it's typed in (see SettingsSearch). One opens as its card would, its row focused (see SettingsCatalog.open): Back
 * comes back here, the text and the list as they were.<br/>
 * The list shows while the bar or the list has the focus. Back in the bar empties it.<br/>
 * The settings are listed again after the focus was elsewhere (a setting opened, a card): they may have changed.<br/>
 * The button at the end of the bar lists the texts searched before in its place (see SettingsSearchHistory): one picked is
 * searched again. A text is kept when it's searched with the keyboard's Search, or a setting it found is opened.
 */
public class SettingsSearchBar {
    private static final String TAG = SettingsSearchBar.class.getSimpleName();
    private static final int MAX_MATCHES = 50;
    private final Context mContext;
    private final View mRoot;
    private final View mContainer;
    private final TextView mTitleView;
    private final EditText mField;
    private final TextView mEmptyView;
    private final SettingsSearchList mResults;
    private final ResultsAdapter mAdapter;
    private final View mHistoryButton;
    private final HistoryAdapter mHistoryAdapter;
    /**
     * The list has the texts searched before, not the settings found: from the history button until the focus leaves both
     */
    private boolean mIsShowingHistory;
    /**
     * The text of the settings found
     */
    private String mSearchedText = "";
    private final Consumer<Runnable> mRunWithPassword;
    @Nullable
    private Consumer<CharSequence> mOnPanel;
    /**
     * The focus was out of the bar and the list since the settings were listed
     */
    private boolean mIsStale = true;
    @Nullable
    private SettingsCatalog mCatalog;
    /**
     * Between the title's text and the bar under it
     */
    private final int mTitleGap;
    private final int mBottomMargin;
    private final ViewTreeObserver.OnPreDrawListener mOnPreDraw = () -> {
        alignWithTitle();
        return true;
    };
    private final ViewTreeObserver.OnGlobalFocusChangeListener mOnFocusChange = this::onFocusChange;
    /**
     * Removed by detach: the same field may get a bar again (see ModernSettingsView.onAttachedToWindow)
     */
    private final TextWatcher mOnTextChange = new TextWatcher() {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            search(s.toString().trim());
        }
    };

    private SettingsSearchBar(View root, TextView titleView, Consumer<Runnable> runWithPassword) {
        mContext = root.getContext();
        mRunWithPassword = runWithPassword;
        mRoot = root;
        mContainer = root.findViewById(R.id.settings_search);
        mTitleView = titleView;
        mField = root.findViewById(R.id.settings_search_field);
        mEmptyView = root.findViewById(R.id.settings_search_empty);
        mResults = root.findViewById(R.id.settings_search_results);
        mAdapter = new ResultsAdapter(mContext);
        mResults.setAdapter(mAdapter);
        mHistoryButton = root.findViewById(R.id.settings_search_history_button);
        mHistoryAdapter = new HistoryAdapter(mContext);
        mTitleGap = mContext.getResources().getDimensionPixelSize(R.dimen.settings_search_title_gap);
        mBottomMargin = mContext.getResources().getDimensionPixelSize(R.dimen.settings_bottom_margin);
    }

    /**
     * Shows the bar until {@link #detach()}
     *
     * @param root a view with the bar in it (settings_search_bar): the classic cards (settings_cards), the modern settings page
     * @param titleView the title the bar sits under, where its text starts, in the same parent as the bar. The screen leaves
     * room for the bar under it (see SettingsCardsLayout, modern_settings_list_top_under_search).
     * @param runWithPassword runs a setting opened once the settings password is typed in, as a card (see SettingsPassword)
     */
    public static SettingsSearchBar attach(View root, TextView titleView, Consumer<Runnable> runWithPassword) {
        SettingsSearchBar bar = new SettingsSearchBar(root, titleView, runWithPassword);
        bar.setup();
        // Before the first search
        SettingsCatalog.prefetch(bar.mContext);

        return bar;
    }

    /**
     * Told right before a setting found opens a panel where that is (see SettingsCatalog.open)
     */
    public void setOnPanel(Consumer<CharSequence> onPanel) {
        mOnPanel = onPanel;
    }

    /**
     * A key of the grid of cards under the bar: Up from the first row comes to the bar
     *
     * @return taken
     */
    public boolean onGridKey(KeyEvent event, boolean isFirstRow) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_DPAD_UP || !isFirstRow) {
            return false;
        }

        // The key comes down and up: move once, swallow both
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            mField.requestFocus();
        }

        return true;
    }

    public void detach() {
        mRoot.getViewTreeObserver().removeOnPreDrawListener(mOnPreDraw);
        mRoot.getViewTreeObserver().removeOnGlobalFocusChangeListener(mOnFocusChange);
        mField.removeTextChangedListener(mOnTextChange);
    }

    /**
     * The field and the history button in the colors of the light or the dark tone: the scheme's as the bar is attached, then
     * the one of a scheme previewed behind it (see ModernDialogPageView.applyTone). The dark ones are the layout's own
     * (settings_search_bar), as in the classic skin. The list under the bar is the same in both.
     *
     * @param tone a context whose theme is of that tone
     */
    public void applyTone(Context tone, boolean light) {
        int background = light ? R.drawable.settings_search_field_light : R.drawable.settings_search_field;
        // None in the dark tone: the icons' own color (settings_search_icon)
        ColorStateList iconTint = light ? ColorStateList.valueOf(ModernColorScheme.iconInactive(tone)) : null;

        mField.setTextColor(light ? ModernColorScheme.textPrimary(tone) : ContextCompat.getColor(mContext, R.color.white));
        mField.setHintTextColor(ContextCompat.getColor(mContext, light ? R.color.modern_on_light_50 : R.color.white_50));
        mField.setBackgroundResource(background);
        TextViewCompat.setCompoundDrawableTintList(mField, iconTint);
        mHistoryButton.setBackgroundResource(background);
        if (mHistoryButton instanceof ImageView) {
            ImageViewCompat.setImageTintList((ImageView) mHistoryButton, iconTint);
        }
    }

    /**
     * Its other listeners are set, not added: a bar attached again replaces them
     */
    private void setup() {
        mContainer.setVisibility(View.VISIBLE);
        applyTone(mContext, ModernColorScheme.isLight(mContext));
        TypingCorrection.applySearchSetting(mField);
        mResults.setNextFocusUpId(R.id.settings_search_field);

        mField.addTextChangedListener(mOnTextChange);

        // The keyboard's Search or Enter: down to the settings found, the keyboard closed
        mField.setOnEditorActionListener((v, actionId, event) -> {
            boolean isEnterKey = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER;

            if (actionId != EditorInfo.IME_ACTION_SEARCH && actionId != EditorInfo.IME_ACTION_DONE && !isEnterKey) {
                return false;
            }

            if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) {
                hideKeyboard();
                addToHistory();

                if (mAdapter.getCount() > 0) {
                    mResults.requestFocus();
                    mResults.setSelection(0);
                }
            }

            return true;
        });

        mField.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) {
                return false;
            }

            // Down to the settings found, when there are any (the cards otherwise)
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && mResults.getVisibility() == View.VISIBLE) {
                mResults.requestFocus();
                mResults.setSelection(0);
                return true;
            }

            // Back empties the bar first
            if (keyCode == KeyEvent.KEYCODE_BACK && mField.length() > 0) {
                mField.setText("");
                return true;
            }

            // Past the end of the text: the history button. Not left to the focus search: the Browse screen of the classic
            // skin takes that key to the cards.
            if (keyCode == getKeyToEnd() && mField.getSelectionEnd() == mField.length()) {
                mHistoryButton.requestFocus();
                return true;
            }

            return false;
        });

        mResults.setOnKeyListener((v, keyCode, event) -> {
            // Where the list came from: the history from its button
            View above = mIsShowingHistory ? mHistoryButton : mField;

            // Back to the bar, the text kept
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_DOWN) {
                above.requestFocus();
                return true;
            }

            // Up from the first setting found: to the bar. The list keeps the key otherwise, and its next focus up isn't
            // followed in the Browse screen
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && mResults.getSelectedItemPosition() <= 0) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    above.requestFocus();
                }

                return true;
            }

            return false;
        });

        mResults.setOnItemClickListener((parent, view, position, id) -> {
            if (mIsShowingHistory) {
                onHistoryClick(position);
            } else {
                open(mAdapter.getItem(position));
            }
        });

        mHistoryButton.setOnClickListener(v -> showHistory());
        mHistoryButton.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) {
                return false;
            }

            // Down to the texts searched, when there are any (the cards otherwise)
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && mIsShowingHistory && mResults.getVisibility() == View.VISIBLE) {
                mResults.requestFocus();
                mResults.setSelection(0);
                return true;
            }

            // Back closes the history: to the field
            if (keyCode == KeyEvent.KEYCODE_BACK && mIsShowingHistory) {
                mField.requestFocus();
                return true;
            }

            // Back to the field: the Browse screen of the classic skin takes that key to its sidebar
            if (keyCode == getKeyToStart()) {
                mField.requestFocus();
                return true;
            }

            return false;
        });
        // The row is marked only while the list has the focus: not while typing in the bar
        mResults.setSelector(android.R.color.transparent);
        mResults.setOnFocusChangeListener((v, hasFocus) -> mResults.setSelector(hasFocus ?
                R.drawable.settings_search_row_focused : android.R.color.transparent));

        mRoot.getViewTreeObserver().addOnPreDrawListener(mOnPreDraw);
        mRoot.getViewTreeObserver().addOnGlobalFocusChangeListener(mOnFocusChange);

        // Attached again with text in the field: what it finds, in this bar's list
        if (mField.length() > 0) {
            search(mField.getText().toString().trim());
        }
    }

    private void search(String text) {
        List<SettingEntry> found = new ArrayList<>();

        if (!text.isEmpty()) {
            SettingsCatalog catalog = getCatalog();

            if (catalog != null) {
                found = SettingsSearch.find(catalog.getEntries(), text, MAX_MATCHES);
            }
        }

        mAdapter.setEntries(found);
        mSearchedText = text;
        // Typed in, or a text of the history picked
        showResults();
        // From the first one, wherever the settings found before were scrolled to
        mResults.setSelection(0);
    }

    /**
     * The settings found in the list, where the history was
     */
    private void showResults() {
        mIsShowingHistory = false;

        if (mResults.getAdapter() != mAdapter) {
            mResults.setAdapter(mAdapter);
        }

        mEmptyView.setText(mContext.getString(com.liskovsoft.smartyoutubetv2.common.R.string.find_setting_none, mSearchedText));
        updateResultsShown();
    }

    /**
     * The texts searched before in the list, the latest first, the focus on the first: the button's
     */
    private void showHistory() {
        mIsShowingHistory = true;
        mHistoryAdapter.setTexts(SettingsSearchHistory.instance(mContext).get());

        if (mResults.getAdapter() != mHistoryAdapter) {
            mResults.setAdapter(mHistoryAdapter);
        }

        mEmptyView.setText(com.liskovsoft.smartyoutubetv2.common.R.string.settings_search_history_empty);
        updateResultsShown();

        if (mHistoryAdapter.getCount() > 0) {
            mResults.requestFocus();
            mResults.setSelection(0);
        }
    }

    private void onHistoryClick(int position) {
        if (mHistoryAdapter.isClearRow(position)) {
            SettingsSearchHistory.instance(mContext).clear();
            // The list goes: the focus stays with the button, which says there's none now
            mHistoryButton.requestFocus();
            showHistory();
            return;
        }

        String text = mHistoryAdapter.getItem(position);

        if (text == null) {
            return;
        }

        // Searched again, the latest now. As the keyboard's Search: to the settings found
        mField.setText(text);
        mField.setSelection(mField.length());
        addToHistory();

        if (mAdapter.getCount() > 0) {
            mResults.requestFocus();
            mResults.setSelection(0);
        } else {
            mField.requestFocus();
        }
    }

    /**
     * Towards the end of the bar, where the history button is: right, left in a right-to-left language
     */
    private int getKeyToEnd() {
        return mContainer.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private int getKeyToStart() {
        return getKeyToEnd() == KeyEvent.KEYCODE_DPAD_RIGHT ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private void addToHistory() {
        SettingsSearchHistory.instance(mContext).add(mField.getText().toString());
    }

    /**
     * Listed on the first search, then kept while the focus stays in the bar and the list (see SettingsCatalog.get)
     */
    @Nullable
    private SettingsCatalog getCatalog() {
        if (mIsStale) {
            SettingsCatalog.clearCache();
            mIsStale = false;
        }

        try {
            mCatalog = SettingsCatalog.get(mContext);
        } catch (RuntimeException e) {
            Log.e(TAG, "Can't list the settings: " + e);
            mCatalog = null;
        }

        return mCatalog;
    }

    private void open(@Nullable SettingEntry entry) {
        if (entry == null) {
            return;
        }

        mRunWithPassword.accept(() -> {
            addToHistory();

            if (!SettingsCatalog.open(mContext, entry, mOnPanel)) {
                // The settings changed since they were listed
                mIsStale = true;
                MessageHelpers.showMessage(mContext, com.liskovsoft.smartyoutubetv2.common.R.string.find_setting_gone);
                search(mField.getText().toString().trim());
            }
        });
    }

    private void onFocusChange(View oldFocus, View newFocus) {
        if (newFocus != mField && newFocus != mResults && newFocus != mHistoryButton) {
            mIsStale = true;
        }

        // Out of the history (its button and its list): the settings found are back in the list
        if (mIsShowingHistory && newFocus != mResults && newFocus != mHistoryButton) {
            showResults();
            return;
        }

        updateResultsShown();
    }

    /**
     * The settings found, or that there are none, while the bar or the list has the focus and there's text. The history, or
     * that there's none, while its button or the list has the focus.
     */
    private void updateResultsShown() {
        View focused = mRoot.findFocus();
        boolean isShown;
        int rows;

        if (mIsShowingHistory) {
            isShown = focused == mHistoryButton || focused == mResults;
            rows = mHistoryAdapter.getCount();
        } else {
            isShown = mField.length() > 0 && (focused == mField || focused == mResults);
            rows = mAdapter.getCount();
        }

        mResults.setVisibility(isShown && rows > 0 ? View.VISIBLE : View.GONE);
        mEmptyView.setVisibility(isShown && rows == 0 ? View.VISIBLE : View.GONE);
    }

    /**
     * The bar a gap under the title's text, starting where the text starts (its end in a right-to-left language): the title
     * moves and changes (see SettingsCardsLayout)
     */
    private void alignWithTitle() {
        Layout titleLayout = mTitleView.getLayout();

        if (titleLayout == null || titleLayout.getLineCount() == 0) {
            return;
        }

        float translationY = mTitleView.getBottom() - mTitleView.getPaddingBottom() + mTitleGap - mContainer.getTop();

        if (mContainer.getTranslationY() != translationY) {
            mContainer.setTranslationY(translationY);
        }

        // The list under the bar ends above the bottom of the screen, however high the title and the bar are
        int listTop = mTitleView.getBottom() - mTitleView.getPaddingBottom() + mTitleGap + ((View) mField.getParent()).getHeight()
                + ((ViewGroup.MarginLayoutParams) mResults.getLayoutParams()).topMargin;
        mResults.setRoom(mRoot.getHeight() - listTop - mBottomMargin);

        // Where the text is drawn in the title: after its padding, at the start of the line in its language
        float textLeft = Float.MAX_VALUE;
        float textRight = 0;

        for (int i = 0; i < titleLayout.getLineCount(); i++) {
            textLeft = Math.min(textLeft, titleLayout.getLineLeft(i));
            textRight = Math.max(textRight, titleLayout.getLineRight(i));
        }

        int titleLeft = mTitleView.getLeft() + mTitleView.getCompoundPaddingLeft() - mTitleView.getScrollX();
        boolean isRtl = mContainer.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        int left = isRtl ? Math.round(titleLeft + textRight) - mContainer.getWidth() : Math.round(titleLeft + textLeft);
        float translationX = left - mContainer.getLeft();

        if (mContainer.getTranslationX() != translationX) {
            mContainer.setTranslationX(translationX);
        }
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager) mContext.getSystemService(Context.INPUT_METHOD_SERVICE);

        if (manager != null) {
            manager.hideSoftInputFromWindow(mField.getWindowToken(), 0);
        }
    }

    /**
     * The texts searched before, the latest first, and the row that clears them last
     */
    private static final class HistoryAdapter extends ArrayAdapter<String> {
        private final LayoutInflater mInflater;
        private boolean mHasClearRow;

        private HistoryAdapter(Context context) {
            super(context, 0, new ArrayList<>());
            mInflater = LayoutInflater.from(context);
        }

        private void setTexts(List<String> texts) {
            setNotifyOnChange(false);
            clear();
            addAll(texts);
            mHasClearRow = !texts.isEmpty();

            if (mHasClearRow) {
                add(getContext().getString(com.liskovsoft.smartyoutubetv2.common.R.string.clear_search_history));
            }

            notifyDataSetChanged();
        }

        private boolean isClearRow(int position) {
            return mHasClearRow && position == getCount() - 1;
        }

        @NonNull
        @Override
        public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
            View view = convertView != null ? convertView : mInflater.inflate(R.layout.settings_search_row, parent, false);
            ((TextView) view.findViewById(R.id.settings_search_row_title)).setText(getItem(position));
            view.findViewById(R.id.settings_search_row_where).setVisibility(View.GONE);

            return view;
        }
    }

    /**
     * The settings found: the name, and where it is
     */
    private static final class ResultsAdapter extends ArrayAdapter<SettingEntry> {
        private final LayoutInflater mInflater;

        private ResultsAdapter(Context context) {
            super(context, 0, new ArrayList<>());
            mInflater = LayoutInflater.from(context);
        }

        private void setEntries(List<SettingEntry> entries) {
            setNotifyOnChange(false);
            clear();
            addAll(entries);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
            View view = convertView != null ? convertView : mInflater.inflate(R.layout.settings_search_row, parent, false);
            SettingEntry entry = getItem(position);

            if (entry != null) {
                ((TextView) view.findViewById(R.id.settings_search_row_title)).setText(entry.title);
                TextView where = view.findViewById(R.id.settings_search_row_where);
                where.setText(TextUtils.join(" › ", entry.path));
                where.setVisibility(entry.path.isEmpty() ? View.GONE : View.VISIBLE);
            }

            return view;
        }
    }
}
