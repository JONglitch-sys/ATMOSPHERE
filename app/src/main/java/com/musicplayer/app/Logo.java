package com.musicplayer.app;

import android.graphics.*;
import android.graphics.drawable.Drawable;

// белая надпись ATMOS на пустой обложке
public class Logo extends Drawable {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public Logo(int alpha) {
        p.setColor(Color.WHITE);
        p.setAlpha(alpha);
        p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        p.setTextAlign(Paint.Align.CENTER);
        p.setLetterSpacing(0.22f);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        p.setTextSize(100);
        p.setTextSize(100 * b.width() * 0.78f / p.measureText("ATMOS"));
        c.drawText("ATMOS", b.exactCenterX(), b.exactCenterY() - (p.ascent() + p.descent()) / 2, p);
    }

    @Override public void setAlpha(int a) { p.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
