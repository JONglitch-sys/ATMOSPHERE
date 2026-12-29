package com.musicplayer.app;

import android.graphics.*;
import android.graphics.drawable.Drawable;

// значки плеера, нарисованные кодом (поле 24 на 24)
public class Icon extends Drawable {
    private final String kind;
    private final int color;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public Icon(String kind, int color) { this.kind = kind; this.color = color; }

    private void poly(Canvas c, float... v) {
        Path path = new Path();
        path.moveTo(v[0], v[1]);
        for (int i = 2; i < v.length; i += 2) path.lineTo(v[i], v[i + 1]);
        p.setStyle(Paint.Style.FILL);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height()) / 24f;
        c.save();
        c.translate(b.exactCenterX() - 12 * s, b.exactCenterY() - 12 * s);
        c.scale(s, s);
        p.setColor(color);
        p.setStrokeWidth(2);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStyle(Paint.Style.STROKE);
        switch (kind) {
            case "play": poly(c, 8, 5, 19, 12, 8, 19); break;
            case "pause": c.drawLine(9, 6, 9, 18, p); c.drawLine(15, 6, 15, 18, p); break;
            case "prev": poly(c, 18, 6, 9, 12, 18, 18); c.drawLine(6, 6, 6, 18, p); break;
            case "next": poly(c, 6, 6, 15, 12, 6, 18); c.drawLine(18, 6, 18, 18, p); break;
            case "shuffle":
                c.drawLine(4, 7, 8, 7, p); c.drawLine(8, 7, 15, 17, p); c.drawLine(15, 17, 20, 17, p);
                c.drawLine(4, 17, 8, 17, p); c.drawLine(8, 17, 15, 7, p); c.drawLine(15, 7, 20, 7, p); break;
            case "repeat": c.drawRoundRect(4, 7, 20, 17, 5, 5, p); poly(c, 13, 4, 18, 7, 13, 10); break;
            case "heart": case "heartFull":
                Path h = new Path();
                h.moveTo(12, 20);
                h.cubicTo(-3, 11, 6, -1, 12, 7);
                h.cubicTo(18, -1, 27, 11, 12, 20);
                if (kind.equals("heartFull")) p.setStyle(Paint.Style.FILL_AND_STROKE);
                c.drawPath(h, p); break;
            case "radio": c.drawRoundRect(3, 9, 21, 20, 2, 2, p); c.drawLine(6, 9, 17, 4, p); c.drawCircle(9, 14.5f, 2.5f, p); break;
            case "bars": c.drawLine(6, 20, 6, 12, p); c.drawLine(12, 20, 12, 4, p); c.drawLine(18, 20, 18, 9, p); break;
            case "list": for (int y = 6; y <= 18; y += 6) c.drawLine(4, y, y == 18 ? 13 : 20, y, p); poly(c, 16, 14, 22, 18, 16, 22); break;
            case "menu": for (int y = 7; y <= 17; y += 5) c.drawLine(5, y, 19, y, p); break;
            case "gear": c.drawCircle(12, 12, 3, p); c.drawCircle(12, 12, 7, p);
                for (int i = 0; i < 8; i++) { c.drawLine(12, 3, 12, 5, p); c.rotate(45, 12, 12); } break;
            default: for (int x = 6; x <= 18; x += 6) c.drawPoint(x, 12, p);
        }
        c.restore();
    }

    @Override public void setAlpha(int a) { p.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
