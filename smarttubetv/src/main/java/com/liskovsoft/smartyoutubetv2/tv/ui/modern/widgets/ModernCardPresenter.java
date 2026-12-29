package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.Transformation;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.resource.bitmap.CenterCrop;
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.utils.ClickbaitRemover;
import com.liskovsoft.smartyoutubetv2.common.utils.ImageRefresh;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernTheme;
import com.liskovsoft.smartyoutubetv2.tv.presenter.CardHold;
import com.liskovsoft.smartyoutubetv2.tv.presenter.VideoCardPresenter;
import com.liskovsoft.smartyoutubetv2.tv.presenter.base.LongClickPresenter;
import com.liskovsoft.smartyoutubetv2.tv.util.ViewUtil;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Binds {@link Video} items to {@link ModernVideoCard}.<br/>
 * Clicks are handled by the host, long press by {@link LongClickPresenter}.
 */
public class ModernCardPresenter extends LongClickPresenter {
    private final int mWidthResId;
    private final int mThumbHeightResId;
    private int mThumbQuality = -1;
    private int mPreviewType;
    private boolean mMultilineTitle;
    private float mTitleScrollSpeed;
    private boolean mTitleAutoScroll;
    private boolean mRoundedCorners;
    private CardHold mHold;
    @Nullable
    private ModernCardStock mStock;
    // The image of each bound card, but one that failed for good
    private final Map<View, CardImage> mImages = new WeakHashMap<>();

    /**
     * For a host that sizes each card it binds (see {@link ModernVideoCard#setThumbSize}): the image is loaded then, not before
     */
    public ModernCardPresenter() {
        this(0, 0);
    }

    /**
     * Fixed tile size, for hosts that don't size the cards themselves.
     */
    public ModernCardPresenter(int widthResId, int thumbHeightResId) {
        mWidthResId = widthResId;
        mThumbHeightResId = thumbHeightResId;
    }

    /**
     * As the classic cards (see VideoCardPresenter): a new card shows when its image is in, together with the others bound with it
     */
    public void enableImageHold(CardHold hold) {
        mHold = hold;
    }

    /**
     * Cards made before are used first (see ModernCardStock)
     */
    public void enableStock(ModernCardStock stock) {
        mStock = stock;
    }

    @Override
    public ViewHolder onCreateViewHolder(ViewGroup parent) {
        Context context = parent.getContext();

        if (mThumbQuality == -1) {
            mThumbQuality = MainUIData.instance(context).getThumbQuality();
            mPreviewType = MainUIData.instance(context).getCardPreviewType();
            mMultilineTitle = MainUIData.instance(context).isCardMultilineTitleEnabled();
            mTitleAutoScroll = MainUIData.instance(context).isCardTextAutoScrollEnabled();
            mTitleScrollSpeed = MainUIData.instance(context).getCardTextScrollSpeed();
            mRoundedCorners = MainUIData.instance(context).isUiTweakEnabled(MainUIData.UI_TWEAK_ROUNDED_CORNERS);
        }

        ModernVideoCard stocked = mStock != null ? mStock.take(context) : null;
        ModernVideoCard card = stocked != null ? stocked : ModernCardStock.inflate(parent);

        if (mWidthResId != 0) {
            card.setThumbSize(context.getResources().getDimensionPixelSize(mWidthResId),
                    context.getResources().getDimensionPixelSize(mThumbHeightResId));
        }

        card.setOnThumbSized(() -> onThumbSized(card));

        return new ViewHolder(card);
    }

    @Override
    public void onBindViewHolder(ViewHolder viewHolder, Object item) {
        super.onBindViewHolder(viewHolder, item);

        ModernVideoCard card = (ModernVideoCard) viewHolder.view;
        Video video = (Video) item;
        Context context = card.getContext();

        card.setPreviewType(mPreviewType);
        card.setTitleOptions(mMultilineTitle, mTitleAutoScroll, mTitleScrollSpeed);
        card.setBadgesShown(MainUIData.instance(context).isCardBadgesEnabled());
        card.setHdrBadgeShown(MainUIData.instance(context).isCardHdrBadgeEnabled());
        card.setRoundedCorners(mRoundedCorners);
        card.bind(video);

        // A tab of a channel's page has its icon, no image (none comes with it): it shows at once, even bound again in place of a held card
        if (card.getKind() == ModernVideoCard.KIND_TAB) {
            if (mHold != null) {
                mHold.drop(card);
            }

            mImages.remove(card);
            Glide.with(context.getApplicationContext()).clear(card.getThumbView());
            return;
        }

        String imageUrl = ClickbaitRemover.updateThumbnail(video, mThumbQuality);

        // Bound again in place (e.g. synced, DeArrow): the image it shows stays, rather than blinking while it's loaded again
        if (isImageShown(card, imageUrl)) {
            mImages.get(card).video = video;
        } else {
            mImages.put(card, new CardImage(video, imageUrl));
        }

        // Its size is fixed. Else its host sizes it next: a recycled card still has the size of the shelf it comes from.
        if (mWidthResId != 0) {
            onThumbSized(card);
        }
    }

    /**
     * As the classic cards (see VideoCardPresenter): its marks alone changed, the rest of the card stays as it is
     */
    @Override
    public void onBindViewHolder(ViewHolder viewHolder, Object item, List<Object> payloads) {
        if (VideoCardPresenter.isMarksOnly(payloads)) {
            ((ModernVideoCard) viewHolder.view).bindMarks((Video) item);
        } else {
            super.onBindViewHolder(viewHolder, item, payloads);
        }
    }

    /**
     * The card has the size of its shelf or grid: its image is loaded for it. The one it shows is loaded again when it's too small for
     * the new size (its shelf took the focus) or has another shape, and stays till the new one is in.
     */
    private void onThumbSized(ModernVideoCard card) {
        CardImage image = mImages.get(card);

        // None (e.g. a tab), or it failed
        if (image == null) {
            return;
        }

        if (image.size == null) {
            loadImage(card, image, false);
        } else if (image.isShown && !image.size.covers(sizeOf(card))) {
            loadImage(card, image, true);
        }
        // Else it's good, or still loading: checked again when it's in (see ImageListener)
    }

    private static ThumbSize sizeOf(ModernVideoCard card) {
        return ThumbSize.of(card.getThumbWidth(), card.getThumbHeight());
    }

    /**
     * Its image changed at its url (see ImageRefresh): the new one, in place of the one it shows, which stays till it's in
     */
    private void refreshImage(ModernVideoCard card, String imageUrl) {
        // Not a card recycled for another video
        if (isImageShown(card, imageUrl)) {
            loadImage(card, mImages.get(card), true);
        }
    }

    /**
     * @param keepShown the image the card shows stays till the new one is in
     */
    private void loadImage(ModernVideoCard card, CardImage image, boolean keepShown) {
        Context context = card.getContext();
        Activity activity = Utils.findActivity(context);

        // Not one of a closed screen
        if (activity != null && activity.isDestroyed()) {
            return;
        }

        // The card clips the thumbnail with its outline (API 21+): no costly bitmap rounding per image
        // Electric Eel's min SDK is 24: the outline is always there
        Transformation<Bitmap> shape = new CenterCrop();
        // Never the size the view has: it isn't laid out yet
        ThumbSize size = sizeOf(card);

        image.size = size;

        // A new or recycled card has no image (see onUnbindViewHolder). One bound again in place has it, so it isn't hidden.
        boolean isHeld = mHold != null && card.getThumbView().getDrawable() == null;

        if (isHeld) {
            mHold.hold(card);
        }

        // As the classic cards: each failed url falls back to the next one (a dead one is skipped from then on), the last to none
        List<String> urls = VideoCardPresenter.getImageUrls().get(image.url, image.video.cardImageUrl, image.video.videoId);
        Drawable shownImage = keepShown && !isHeld ? ViewUtil.copyOfImage(card.getThumbView()) : null;
        // Network loads fade in, memory cache hits show at once. A held card shows complete, with the others (see CardHold): a fade
        // would still be running when they show.
        DrawableTransitionOptions transition = isHeld ? new DrawableTransitionOptions().dontTransition() :
                DrawableTransitionOptions.withCrossFade(ModernTheme.ANIM_FAST_MS);
        RequestBuilder<Drawable> request = null;

        for (int i = urls.size() - 1; i >= 0; i--) {
            String url = urls.get(i);
            // Its version: one that changed at its url is downloaded again (see ImageRefresh)
            long version = ImageRefresh.getVersion(context, url);
            RequestBuilder<Drawable> fallback = request;

            request = Glide.with(context)
                    .load(url)
                    .placeholder(shownImage)
                    .override(size.width, size.height)
                    .transform(shape)
                    .transition(transition)
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .signature(ImageRefresh.getSignature(version))
                    .listener(new ImageListener(card, version, fallback == null));

            if (card.getKind() == ModernVideoCard.KIND_PLAYLIST) {
                request = request.addListener(new StackColorListener(card));
            }

            if (fallback != null) {
                request = request.error(fallback);
            }
        }

        request.into(card.getThumbView());
    }

    private boolean isImageShown(ModernVideoCard card, String imageUrl) {
        CardImage image = mImages.get(card);

        return imageUrl != null && image != null && image.isShown && card.getThumbView().getDrawable() != null &&
                (imageUrl.equals(image.url) || imageUrl.equals(image.loadedUrl));
    }

    /**
     * The image of a bound card
     */
    private static final class CardImage {
        Video video;
        // The one asked for
        final String url;
        // The one it came from: the original, when the one asked for failed
        @Nullable
        String loadedUrl;
        // It's loaded at, or being loaded at. None: it waits for the size of the card.
        @Nullable
        ThumbSize size;
        // Also while it's loaded again (it stays till the new one is in)
        boolean isShown;

        CardImage(Video video, String url) {
            this.video = video;
            this.url = url;
        }
    }

    /**
     * Notes the image the card shows, and shows the held card when it's in. Only the failure of the last url counts. The image shown
     * is checked (see ImageRefresh).<br/>
     * By the card, not by the load it's made for: Glide goes on with a load that's the same as the new one, listeners included.
     */
    private final class ImageListener implements RequestListener<Drawable> {
        private final ModernVideoCard mCard;
        private final long mVersion;
        private final boolean mIsLast;

        ImageListener(ModernVideoCard card, long version, boolean isLast) {
            mCard = card;
            mVersion = version;
            mIsLast = isLast;
        }

        @Override
        public boolean onLoadFailed(@Nullable GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
            if (model instanceof String && VideoCardPresenter.isNotFound(e)) {
                VideoCardPresenter.getImageUrls().setMissing((String) model);
            }

            if (mIsLast) {
                mImages.remove(mCard);
                showHeldCard();
            }

            return false;
        }

        @Override
        public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
            CardImage image = mImages.get(mCard);

            if (image != null) {
                image.isShown = true;
                image.loadedUrl = model instanceof String ? (String) model : null;
                ImageRefresh.onShown(mCard.getContext(), model, mVersion, dataSource, () -> refreshImage(mCard, image.url));

                // Sized again while it loaded (e.g. its shelf took the focus). Posted: no load can start in Glide's callback.
                if (image.size != null && !image.size.covers(sizeOf(mCard))) {
                    mCard.post(() -> onThumbSized(mCard));
                }
            }

            showHeldCard();

            return false;
        }

        private void showHeldCard() {
            if (mHold != null) {
                mHold.ready(mCard);
            }
        }
    }

    /**
     * Playlist stack takes the darkened average color of the thumbnail.
     */
    private static final class StackColorListener implements RequestListener<Drawable> {
        private final ModernVideoCard mCard;

        StackColorListener(ModernVideoCard card) {
            mCard = card;
        }

        @Override
        public boolean onLoadFailed(@Nullable GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
            return false;
        }

        @Override
        public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
            if (resource instanceof BitmapDrawable) {
                Bitmap bitmap = ((BitmapDrawable) resource).getBitmap();
                if (bitmap != null && !bitmap.isRecycled()) {
                    Bitmap pixel = Bitmap.createScaledBitmap(bitmap, 1, 1, true);
                    int color = pixel.getPixel(0, 0);
                    float darken = 0.6f;
                    mCard.setStackColor(Color.rgb(Math.round(Color.red(color) * darken),
                            Math.round(Color.green(color) * darken), Math.round(Color.blue(color) * darken)));
                }
            }
            return false;
        }
    }

    @Override
    public void onUnbindViewHolder(ViewHolder viewHolder) {
        super.onUnbindViewHolder(viewHolder);

        ModernVideoCard card = (ModernVideoCard) viewHolder.view;

        if (mHold != null) {
            mHold.drop(card);
        }

        mImages.remove(card);
        Glide.with(card.getContext().getApplicationContext()).clear(card.getThumbView());
        card.getThumbView().setImageDrawable(null);
    }
}
