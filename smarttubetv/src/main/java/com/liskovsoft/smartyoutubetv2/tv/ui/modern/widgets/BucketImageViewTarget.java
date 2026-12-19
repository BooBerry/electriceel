package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;

import com.bumptech.glide.request.target.DrawableImageViewTarget;
import com.bumptech.glide.request.target.SizeReadyCallback;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * FIX (fork): the image is decoded at the size the host gives the card, rounded up to a bucket (see ModernCardPresenter#bucketSize).
 * The load starts while the presenter binds, before the host's adapter listener sizes the card (see ModernRowsView), and a recycled
 * card's image view still has its last size then, which Glide would take at once: a Short's portrait image was cropped to a video's
 * landscape card, or the reverse. So the size is read after the bind, from the frame the host sizes. A frame the host doesn't size:
 * Glide's measure of the view.
 */
public class BucketImageViewTarget extends DrawableImageViewTarget {
    private static final Handler sHandler = new Handler(Looper.getMainLooper());
    private final View mSizedFrame;
    private final Map<SizeReadyCallback, SizeReadyCallback> mWrappers = new IdentityHashMap<>();

    /**
     * @param sizedFrame the view whose layout size the host sets (the card's thumbnail frame)
     */
    public BucketImageViewTarget(ImageView view, View sizedFrame) {
        super(view);
        mSizedFrame = sizedFrame;
    }

    @Override
    public void getSize(@NonNull SizeReadyCallback cb) {
        SizeReadyCallback wrapper = (width, height) -> {
            mWrappers.remove(cb);
            int[] size = ModernCardPresenter.bucketSize(width, height);
            cb.onSizeReady(size != null ? size[0] : width, size != null ? size[1] : height);
        };

        mWrappers.put(cb, wrapper);

        // After the bind: the host's listener has sized the frame
        sHandler.post(() -> {
            if (mWrappers.get(cb) != wrapper) {
                return; // cleared meanwhile
            }

            ViewGroup.LayoutParams params = mSizedFrame.getLayoutParams();

            if (params != null && params.width > 0 && params.height > 0) {
                wrapper.onSizeReady(params.width, params.height);
            } else {
                super.getSize(wrapper);
            }
        });
    }

    @Override
    public void removeCallback(@NonNull SizeReadyCallback cb) {
        SizeReadyCallback wrapper = mWrappers.remove(cb);
        super.removeCallback(wrapper != null ? wrapper : cb);
    }
}
