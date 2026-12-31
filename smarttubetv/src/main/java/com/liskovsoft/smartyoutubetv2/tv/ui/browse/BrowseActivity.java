package com.liskovsoft.smartyoutubetv2.tv.ui.browse;

import android.os.Bundle;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.common.LeanbackActivity;

public class BrowseActivity extends LeanbackActivity {
    private static final String TAG = BrowseActivity.class.getSimpleName();

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initContent();
    }

    private void initContent() {
        try {
            setContentView(R.layout.fragment_main);
        } catch (NoClassDefFoundError e) {
            // Failed resolution of: Landroidx/lifecycle/ViewTreeLifecycleOwner;
            MessageHelpers.showMessage(this, e.getMessage());
        }
    }

    @Override
    protected void initTheme() {
        int browseThemeResId = MainUIData.instance(this).getColorScheme().browseThemeResId;
        if (browseThemeResId > 0) {
            setTheme(browseThemeResId);
        }
    }

    @Override
    protected boolean recreateContent() {
        FragmentManager fragmentManager = getSupportFragmentManager();
        Fragment fragment = fragmentManager.findFragmentById(R.id.main_frame);

        if (fragment == null || fragmentManager.isStateSaved()) {
            return false;
        }

        // The layout would take it again, with its old views. The new one opens the same section (see BrowsePresenter).
        fragmentManager.beginTransaction().remove(fragment).commitNow();
        // Its entry for the closed sidebar: a Back press would do nothing but close it
        fragmentManager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        getBackgroundManager().onThemeChanged();
        initContent();

        return true;
    }

    @Override
    public void onBackPressed() {
        // The results of a search of History or Subscriptions close first, wherever the focus is (see BrowsePresenter.onBack)
        if (BrowsePresenter.instance(this).onBack()) {
            return;
        }

        super.onBackPressed();
    }
}
