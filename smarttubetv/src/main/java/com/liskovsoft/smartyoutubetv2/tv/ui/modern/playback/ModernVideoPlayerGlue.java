package com.liskovsoft.smartyoutubetv2.tv.ui.modern.playback;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.leanback.media.PlayerAdapter;
import androidx.leanback.widget.Action;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ItemAlignmentFacet;
import androidx.leanback.widget.ObjectAdapter;
import androidx.leanback.widget.PlaybackRowPresenter;

import com.liskovsoft.smartyoutubetv2.common.misc.Skins;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerButtons;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;
import com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.playerglue.tooltips.ControlButtonPresenterSelector;
import com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.playerglue.tweaks.PlaybackTransportRowPresenter;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.other.VideoPlayerGlue;

import java.util.List;

/**
 * Player glue of the modern interface: single controls row with modern layouts.<br/>
 * Only previous, play/pause and next stay in the center. Every other enabled action
 * is in the side groups so all SmartTube actions remain available, in the order of this player (see PlayerButtons).
 */
public class ModernVideoPlayerGlue extends VideoPlayerGlue {
    public ModernVideoPlayerGlue(Context context, PlayerAdapter playerAdapter, OnActionClickedListener actionListener) {
        super(context, playerAdapter, actionListener);
    }

    @Override
    protected ControlButtonPresenterSelector onCreateControlButtonPresenterSelector() {
        return new ModernControlButtonPresenterSelector(false);
    }

    @Override
    protected PlaybackRowPresenter onCreateRowPresenter() {
        PlaybackRowPresenter presenter = super.onCreateRowPresenter();

        if (presenter instanceof PlaybackTransportRowPresenter) {
            PlaybackTransportRowPresenter rowPresenter = (PlaybackTransportRowPresenter) presenter;
            rowPresenter.setLayouts(R.layout.modern_playback_transport_row, R.layout.modern_control_bar);
            // The base fragment aligns the controls row by its bottom edge. The modern overlay starts at the top:
            // the rows are aligned at the suggestions position, so this row's alignment point is that far from its top.
            ItemAlignmentFacet facet = new ItemAlignmentFacet();
            ItemAlignmentFacet.ItemAlignmentDef def = new ItemAlignmentFacet.ItemAlignmentDef();
            def.setItemAlignmentOffset(getContext().getResources().getDimensionPixelSize(R.dimen.modern_player_suggestions_top));
            def.setItemAlignmentOffsetPercent(0);
            facet.setAlignmentDefs(new ItemAlignmentFacet.ItemAlignmentDef[] {def});
            rowPresenter.setFacet(ItemAlignmentFacet.class, facet);
            // The played part in the color of the scheme (as the classic player), focused or not
            rowPresenter.setProgressColor(ModernColorScheme.accent(getContext()));
            rowPresenter.setSecondaryProgressColor(ContextCompat.getColor(getContext(), R.color.modern_white_30));
            // Every enabled player button is in the single row (the center keeps only the transport buttons)
            rowPresenter.setMaxSecondaryControls(Integer.MAX_VALUE);
            // The badges of the tracks played under the title and info: the Modern skin's, not the Hybrid one's (Show options)
            rowPresenter.setQualityBadgesShown(isQualityBadgesShown());
        }

        return presenter;
    }

    @Override
    protected boolean isQualityBadgesShown() {
        return Skins.getTraits().hasPlayerBadges()
                && PlayerTweaksData.instance(getContext()).isPlayerBadgesEnabled();
    }

    /**
     * Click an action of the controls row by id (used by the shorts panel).
     * @return false if the action isn't in the row (disabled in the player buttons settings)
     */
    public boolean performAction(int actionId) {
        Action action = findAction(actionId);

        if (action == null) {
            return false;
        }

        onActionClicked(action);
        return true;
    }

    public boolean isActionActive(int actionId) {
        Action action = findAction(actionId);
        return action != null && ModernControlButtonPresenterSelector.isActive(action);
    }

    private Action findAction(int actionId) {
        if (getControlsRow() == null) {
            return null;
        }

        for (Object adapter : new Object[] {getControlsRow().getPrimaryActionsAdapter(), getControlsRow().getSecondaryActionsAdapter()}) {
            if (adapter instanceof ArrayObjectAdapter) {
                ArrayObjectAdapter actions = (ArrayObjectAdapter) adapter;
                for (int i = 0; i < actions.size(); i++) {
                    Action action = (Action) actions.get(i);
                    if (action.getId() == actionId) {
                        return action;
                    }
                }
            }
        }

        return null;
    }

    @Override
    protected void onCreatePrimaryActions(ArrayObjectAdapter adapter) {
        super.onCreatePrimaryActions(adapter);

        // Only previous, play/pause and next: the others are in the side groups (onCreateSecondaryActions)
        for (int i = adapter.size() - 1; i >= 0; i--) {
            Action action = (Action) adapter.get(i);
            if (!ModernControlButtonPresenterSelector.isTransport(action)) {
                adapter.removeItems(i, 1);
            }
        }
    }

    /**
     * Not the bottom row of the classic player (super): every button but previous, play/pause and next, in the order of this
     * player. Each group lays its buttons out in it (see ModernControlBar).
     */
    @Override
    protected void onCreateSecondaryActions(ArrayObjectAdapter adapter) {
        adapter.addAll(adapter.size(), getShownActions(PlayerButtons.PLAYER_MODERN));
    }

    /**
     * Every button but previous, play/pause and next is in the secondary adapter (see onCreateSecondaryActions)
     */
    @Nullable
    @Override
    protected ArrayObjectAdapter getActionsAdapter(long button) {
        ObjectAdapter adapter = getControlsRow() != null ? getControlsRow().getSecondaryActionsAdapter() : null;

        return adapter instanceof ArrayObjectAdapter ? (ArrayObjectAdapter) adapter : null;
    }

    @Override
    protected List<Action> getShownActionsWith(long button) {
        return getShownActions(PlayerButtons.PLAYER_MODERN);
    }
}
