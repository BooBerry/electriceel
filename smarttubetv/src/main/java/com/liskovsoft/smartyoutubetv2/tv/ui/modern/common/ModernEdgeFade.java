package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * Lists that scroll under a title (side panels, comments): rows partially out of the list fade out at the top and the bottom
 * edge instead of being cut, into whatever is behind the list (a color, a scheme's gradient or picture, the scheme previewed
 * behind the color scheme tiles).<br/>
 * Drawn by the list because leanback grids don't report their scroll offset (no system fading edges): its rows go into a layer
 * of their own (see onDraw), whose edges are taken out before it's put on the screen (see onDrawOver).
 */
public class ModernEdgeFade extends RecyclerView.ItemDecoration {
    private final Paint mPaint = new Paint();
    private final int mLength;
    private int mShaderHeight = -1;
    private LinearGradient mTop;
    private LinearGradient mBottom;
    /**
     * Where its rows are cut (see findCutEdges)
     */
    private int mEdgeTop;
    private int mEdgeBottom;
    private boolean mFadesTop;
    private boolean mFadesBottom;
    /**
     * The canvas' save count under the layer of the rows, -1: no layer in this frame
     */
    private int mLayer = -1;

    public ModernEdgeFade(int length) {
        mLength = length;
        // Takes out what it's drawn over as much as it's opaque
        mPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
    }

    /**
     * Adds the fade to every list inside the view (once per list).
     */
    public static void attachAll(View view, int length) {
        if (view instanceof RecyclerView) {
            if (view.getTag(R.id.modern_edge_fade) == null) {
                view.setTag(R.id.modern_edge_fade, Boolean.TRUE);
                // In place of the system's (e.g. requiresFadingEdge in a layout): a view that has one is drawn restoring the
                // canvas before onDrawOver, which would close the layer of the rows before their edges are taken out
                view.setVerticalFadingEdgeEnabled(false);
                ((RecyclerView) view).addItemDecoration(new ModernEdgeFade(length));
            }
            return;
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                attachAll(group.getChildAt(i), length);
            }
        }
    }

    /**
     * Before the rows: a layer for them, when an edge cuts some
     */
    @Override
    public void onDraw(@NonNull Canvas canvas, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        mLayer = findCutEdges(parent) ? canvas.saveLayer(0, 0, parent.getWidth(), parent.getHeight(), null) : -1;
    }

    /**
     * Over the rows: their edges taken out of their layer, then the layer put on the screen
     */
    @Override
    public void onDrawOver(@NonNull Canvas canvas, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        int layer = mLayer;
        mLayer = -1;

        // The layer closed on the way (see attachAll): the fade would take out what's under the list, not its rows
        if (layer == -1 || canvas.getSaveCount() <= layer) {
            return;
        }

        updateShaders();

        if (mFadesTop) {
            mPaint.setShader(mTop);
            canvas.drawRect(0, mEdgeTop, parent.getWidth(), mEdgeTop + mLength, mPaint);
        }

        if (mFadesBottom) {
            mPaint.setShader(mBottom);
            canvas.drawRect(0, mEdgeBottom - mLength, parent.getWidth(), mEdgeBottom, mPaint);
        }

        canvas.restoreToCount(layer);
    }

    /**
     * @return false when no row is cut: all of them in sight, or none
     */
    private boolean findCutEdges(RecyclerView parent) {
        int count = parent.getChildCount();
        RecyclerView.Adapter<?> adapter = parent.getAdapter();

        if (count == 0 || adapter == null) {
            return false;
        }

        // Fade where the rows are actually cut: lists that don't clip to their padding draw rows into it, a fade at the
        // padding line would cross the rows below it (a dark band in the middle of the settings pages)
        boolean clipToPadding = parent.getClipToPadding();
        mEdgeTop = clipToPadding ? parent.getPaddingTop() : 0;
        mEdgeBottom = parent.getHeight() - (clipToPadding ? parent.getPaddingBottom() : 0);

        // Chat lists are laid out from the bottom (position 0 is the lowest row)
        boolean reversed = parent.getLayoutManager() instanceof LinearLayoutManager
                && ((LinearLayoutManager) parent.getLayoutManager()).getReverseLayout();
        int lastPosition = adapter.getItemCount() - 1;
        int topEnd = reversed ? lastPosition : 0;
        int bottomEnd = reversed ? 0 : lastPosition;
        int highest = Integer.MAX_VALUE;
        int lowest = Integer.MIN_VALUE;
        boolean hasTopEnd = false;
        boolean hasBottomEnd = false;

        for (int i = 0; i < count; i++) {
            View child = parent.getChildAt(i);
            highest = Math.min(highest, child.getTop());
            lowest = Math.max(lowest, child.getBottom());
            // The rows at the ends by their positions, laid out or not: anywhere in the first and the last row of a grid
            int position = parent.getChildAdapterPosition(child);
            hasTopEnd |= position == topEnd;
            hasBottomEnd |= position == bottomEnd;
        }

        // A row out by a pixel or two (alignment rounding) isn't cut: no fade over the first / last row of a short list
        int slop = mLength / 4;
        mFadesTop = highest < mEdgeTop - slop || !hasTopEnd;
        mFadesBottom = lowest > mEdgeBottom + slop || !hasBottomEnd;
        return mFadesTop || mFadesBottom;
    }

    private void updateShaders() {
        if (mShaderHeight == mEdgeBottom + mEdgeTop * 31) {
            return;
        }

        mShaderHeight = mEdgeBottom + mEdgeTop * 31;
        mTop = new LinearGradient(0, mEdgeTop, 0, mEdgeTop + mLength, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP);
        mBottom = new LinearGradient(0, mEdgeBottom - mLength, 0, mEdgeBottom, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP);
    }
}
