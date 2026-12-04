package com.example.tapgame;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/** Мини-карта: стены, зоны A/B, свои и замеченные враги, бомба. */
public class RadarView extends View {
    final Game game;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public RadarView(Context c, Game g) {
        super(c);
        game = g;
    }

    @Override protected void onDraw(Canvas c) {
        float W = getWidth(), H = getHeight();
        float s = Math.min(W / (game.cols * Game.CELL), H / (game.rows * Game.CELL));
        float cs = Game.CELL * s;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(150, 10, 12, 18));
        c.drawRect(0, 0, W, H, p);
        for (int j = 0; j < game.rows; j++)
            for (int i = 0; i < game.cols; i++) {
                float h = game.hgt[i][j];
                int z = game.zone[i][j];
                if (h > 2f) p.setColor(Color.argb(220, 130, 130, 140));
                else if (h > 0f) p.setColor(Color.argb(200, 150, 110, 60));
                else if (game.floor[i][j] > 0f || game.ramp[i][j] > 0) p.setColor(Color.argb(150, 95, 100, 115));
                else if (z == 1) p.setColor(Color.argb(110, 255, 140, 40));
                else if (z == 2) p.setColor(Color.argb(110, 60, 190, 240));
                else continue;
                c.drawRect(i * cs, j * cs, (i + 1) * cs, (j + 1) * cs, p);
            }
        Game.Player me = game.local;
        if (me == null) return;
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(cs * 3f);
        p.setColor(Color.WHITE);
        if (game.defuse) {
            c.drawText("A", game.siteC[1][0] * s, game.siteC[1][1] * s + cs, p);
            c.drawText("B", game.siteC[2][0] * s, game.siteC[2][1] * s + cs, p);
        }
        if (game.bombState == 1 || game.bombState == 2) {
            p.setColor(Color.RED);
            c.drawCircle(game.bombX * s, game.bombZ * s, cs * 1.3f, p);
        }
        for (Game.Player q : game.players) {
            if (!q.alive()) continue;
            boolean mate = q == me || (game.defuse && q.team == me.team);
            if (!mate) {                               // враг виден на радаре, только если его видит кто-то из своих
                if (!game.defuse) continue;
                boolean seen = false;
                for (Game.Player a : game.players)
                    if (a.alive() && a.team == me.team && game.canSee(a, q)) { seen = true; break; }
                if (!seen) continue;
            }
            p.setColor(q == me ? Color.WHITE : mate ? Color.rgb(80, 160, 255) : Color.rgb(255, 80, 80));
            float px = q.x * s, pz = q.z * s;
            c.drawCircle(px, pz, cs * 1.2f, p);
            p.setStrokeWidth(2f);
            c.drawLine(px, pz, px + (float) Math.sin(q.yaw) * cs * 3.5f, pz - (float) Math.cos(q.yaw) * cs * 3.5f, p);
        }
    }
}
