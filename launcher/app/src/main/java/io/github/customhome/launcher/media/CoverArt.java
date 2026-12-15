package io.github.customhome.launcher.media;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.view.View;
import android.widget.ImageView;

/**
 * The album art of the song playing, on the now playing card and the clock screen. Apps like Spotify briefly send
 * their own icon instead of the cover when play or pause changes: the cover stays for the same song, and an icon
 * is only taken when there is nothing better.
 */
public final class CoverArt {
    private final ImageView view;
    private final int sizePx;
    /** The song on screen, and whether its art is the real cover. */
    private String song;
    private boolean isCover;

    public CoverArt(ImageView view, int sizePx) {
        this.view = view;
        this.sizePx = sizePx;
    }

    public void show(NowPlaying.Track t) {
        String key = t.title + '\u0000' + t.artist;
        boolean sameSong = key.equals(song);
        if (t.art != null && (!sameSong || (t.artIsCover && !isCover))) {
            view.setImageBitmap(rounded(t.art, sizePx));
            view.setVisibility(View.VISIBLE);
            song = key;
            isCover = t.artIsCover;
        } else if (t.art == null && !sameSong) {
            view.setVisibility(View.GONE);
            song = key;
            isCover = false;
        }
    }

    /** The art centre-cropped to a square with rounded corners. */
    private static Bitmap rounded(Bitmap art, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float r = size * 0.18f;
        c.drawRoundRect(0, 0, size, size, r, r, p);
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        int side = Math.min(art.getWidth(), art.getHeight());
        Rect src = new Rect((art.getWidth() - side) / 2, (art.getHeight() - side) / 2,
                (art.getWidth() + side) / 2, (art.getHeight() + side) / 2);
        c.drawBitmap(art, src, new Rect(0, 0, size, size), p);
        return out;
    }
}
