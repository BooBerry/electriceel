package com.liskovsoft.smartyoutubetv2.tv.ui.keytester;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.liskovsoft.smartyoutubetv2.common.app.presenters.KeyTesterPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.KeyTesterView;
import com.liskovsoft.smartyoutubetv2.tv.R;

import java.util.ArrayList;
import java.util.List;

/**
 * The key tester's rows, the newest key first. Every row is laid out from the start, the same height (an unused one
 * invisible), so a row never moves as keys come.
 */
public class KeyTesterFragment extends Fragment implements KeyTesterView {
    private KeyTesterPresenter mPresenter;
    private final List<View> mRowViews = new ArrayList<>();
    private View mEmptyView;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mPresenter = KeyTesterPresenter.instance(getContext());
        mPresenter.setView(this);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.key_tester, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        ViewGroup rows = view.findViewById(R.id.key_tester_rows);
        LayoutInflater inflater = LayoutInflater.from(view.getContext());
        mRowViews.clear();

        for (int i = 0; i < KeyTesterPresenter.MAX_ROWS; i++) {
            View row = inflater.inflate(R.layout.key_tester_row, rows, false);
            rows.addView(row);
            mRowViews.add(row);
        }

        mEmptyView = view.findViewById(R.id.key_tester_empty);
    }

    @Override
    public void onActivityCreated(@Nullable Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);

        mPresenter.onViewInitialized();
    }

    @Override
    public void update(List<KeyTesterPresenter.Row> rows) {
        if (mEmptyView == null) {
            return;
        }

        for (int i = 0; i < mRowViews.size(); i++) {
            View rowView = mRowViews.get(i);
            KeyTesterPresenter.Row row = i < rows.size() ? rows.get(i) : null;

            if (row != null) {
                setText(rowView, R.id.key_tester_row_key, row.key);
                setText(rowView, R.id.key_tester_row_origin, row.origin);
                setText(rowView, R.id.key_tester_row_in_player, row.inPlayer);
                setText(rowView, R.id.key_tester_row_elsewhere, row.elsewhere);
            }

            rowView.setVisibility(row != null ? View.VISIBLE : View.INVISIBLE);
        }

        mEmptyView.setVisibility(rows.isEmpty() ? View.VISIBLE : View.INVISIBLE);
    }

    /**
     * @return the screen closes (see KeyTesterPresenter#onKey)
     */
    public boolean onKey(KeyEvent event) {
        return mPresenter != null && mPresenter.onKey(event);
    }

    private static void setText(View rowView, int viewId, String text) {
        TextView textView = rowView.findViewById(viewId);

        if (textView != null) {
            textView.setText(text);
        }
    }
}
