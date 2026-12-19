package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import android.widget.ImageView;

import androidx.annotation.NonNull;

import com.bumptech.glide.request.target.DrawableImageViewTarget;
import com.bumptech.glide.request.target.SizeReadyCallback;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * FIX (fork): the image is decoded at the view's size as Glide measures it, once the host has sized the card (see ModernRowsView's
 * adapter listener, called after the presenter binds), rounded up to a bucket (see ModernCardPresenter#bucketSize). Not the card's
 * size at bind time: a fresh card's is the default landscape one, a recycled card's its last item's, and a Short's portrait image was
 * cropped to it.
 */
public class BucketImageViewTarget extends DrawableImageViewTarget {
    private final Map<SizeReadyCallback, SizeReadyCallback> mWrappers = new IdentityHashMap<>();

    public BucketImageViewTarget(ImageView view) {
        super(view);
    }

    @Override
    public void getSize(@NonNull SizeReadyCallback cb) {
        SizeReadyCallback wrapper = new SizeReadyCallback() {
            @Override
            public void onSizeReady(int width, int height) {
                mWrappers.remove(cb);
                int[] size = ModernCardPresenter.bucketSize(width, height);
                cb.onSizeReady(size != null ? size[0] : width, size != null ? size[1] : height);
            }
        };

        mWrappers.put(cb, wrapper);
        super.getSize(wrapper);
    }

    @Override
    public void removeCallback(@NonNull SizeReadyCallback cb) {
        SizeReadyCallback wrapper = mWrappers.remove(cb);
        super.removeCallback(wrapper != null ? wrapper : cb);
    }
}
