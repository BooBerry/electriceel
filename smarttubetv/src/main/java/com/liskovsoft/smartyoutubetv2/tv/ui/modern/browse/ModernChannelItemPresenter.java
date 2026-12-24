package com.liskovsoft.smartyoutubetv2.tv.ui.modern.browse;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.widget.ImageViewCompat;
import androidx.leanback.widget.Presenter;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.prefs.AiSListFilterData;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.presenter.VideoCardPresenter;

/**
 * Row of a channels list (side list pages): round avatar and name.
 */
class ModernChannelItemPresenter extends Presenter {
    @Override
    public ViewHolder onCreateViewHolder(ViewGroup parent) {
        return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.modern_subscription_channel, parent, false));
    }

    @Override
    public void onBindViewHolder(ViewHolder viewHolder, Object item) {
        Video channel = (Video) item;
        View view = viewHolder.view;
        // As the classic channel cards: the "AI" marker before the name of a listed channel
        ((TextView) view.findViewById(R.id.modern_subs_name)).setText(channel.aiMarkList != -1 ? VideoCardPresenter.addMark(
                view.getContext(), channel.getTitle(), R.string.aislist_mark,
                AiSListFilterData.instance(view.getContext()).getMarkColor(channel.aiMarkList), false) : channel.getTitle());
        ImageView avatar = view.findViewById(R.id.modern_subs_avatar);
        ImageViewCompat.setImageTintList(avatar, null);
        Glide.with(view.getContext()).load(channel.getCardImageUrl()).transform(new CircleCrop()).into(avatar);
    }

    @Override
    public void onUnbindViewHolder(ViewHolder viewHolder) {
        Glide.with(viewHolder.view.getContext()).clear((View) viewHolder.view.findViewById(R.id.modern_subs_avatar));
    }
}
