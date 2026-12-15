package io.github.customhome.launcher.home;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.ui.Backdrop;
import io.github.customhome.launcher.ui.GlassDrawable;

/**
 * Draws the tvOS style band behind the first (dock) row and adds a gap below it. Over a photo or
 * wallpaper the band is glass (GlassDrawable); on the plain background it is the dark band it always was.
 */
public class DockDecoration extends RecyclerView.ItemDecoration {

    private final int dockSize;
    private final float density;
    private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Backdrop backdrop;
    private final int[] loc = new int[2];

    /** Space (dp) between the dock tiles and the band's edge; room for the focused tile's zoom. */
    static final int PAD_DP = 20;

    DockDecoration(int dockSize, float density, Backdrop backdrop) {
        this.dockSize = dockSize;
        this.density = density;
        this.backdrop = backdrop;
        band.setColor(0xFF141416);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(density);
        edge.setColor(0x1FFFFFFF);
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent,
                               @NonNull RecyclerView.State state) {
        int pos = parent.getChildAdapterPosition(view);
        if (pos >= 0 && pos < dockSize) {
            outRect.top = (int) (6 * density);
            outRect.bottom = (int) (12 * density);
        }
    }

    @Override
    public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        boolean any = false;
        int tileWidth = 0;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int pos = parent.getChildAdapterPosition(child);
            if (pos < 0 || pos >= dockSize) continue;
            View card = child.findViewById(R.id.card);
            if (card == null) continue;
            tileWidth = card.getWidth();
            float l = child.getLeft() + card.getLeft();
            float t = child.getTop() + card.getTop() + child.getTranslationY();
            float r = l + card.getWidth();
            float b = t + card.getHeight();
            if (!any) {
                rect.set(l, t, r, b);
                any = true;
            } else {
                rect.union(l, t, r, b);
            }
        }
        if (!any) return;
        float pad = PAD_DP * density;
        rect.inset(-pad, -pad);
        // Concentric with the tiles: the band's corner is the tile's corner plus the gap around it.
        float radius = AppAdapter.cornerRadius(tileWidth, density) + pad;
        if (backdrop.bitmap() != null) {
            parent.getLocationOnScreen(loc);
            GlassDrawable.draw(c, rect, radius, backdrop, loc[0], loc[1], density, 0, GlassDrawable.DOCK_EDGE);
            return;
        }
        c.drawRoundRect(rect, radius, radius, band);
        c.drawRoundRect(rect, radius, radius, edge);
    }
}
