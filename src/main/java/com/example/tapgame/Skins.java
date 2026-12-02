package com.example.tapgame;

import android.content.Context;
import android.content.SharedPreferences;

/** Скины оружия: фиксированная цена, монеты зарабатываются убийствами. Никакой рулетки. */
public class Skins {
    public static class S {
        public final String name;
        public final int price;
        public final float[] color;
        S(String name, int price, float r, float g, float b) {
            this.name = name; this.price = price; this.color = new float[]{r, g, b};
        }
    }

    public static final S[] ALL = {
        new S("Стандарт", 0,   0.35f, 0.35f, 0.38f),
        new S("Оранжевый", 100, 1.00f, 0.55f, 0.10f),
        new S("Неон",      200, 0.10f, 1.00f, 0.60f),
        new S("Кровавый",  300, 0.80f, 0.05f, 0.10f),
        new S("Золото",    500, 1.00f, 0.82f, 0.20f),
        new S("Космос",    800, 0.40f, 0.20f, 1.00f),
    };

    static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("tapgame", Context.MODE_PRIVATE);
    }

    public static float[] color(int i) {
        return ALL[Math.max(0, Math.min(i, ALL.length - 1))].color;
    }

    public static int coins(Context c) { return sp(c).getInt("coins", 0); }

    public static void addCoins(Context c, int n) {
        sp(c).edit().putInt("coins", coins(c) + n).apply();
    }

    public static boolean owned(Context c, int i) {
        return i == 0 || (sp(c).getInt("owned", 1) & (1 << i)) != 0;
    }

    public static boolean buy(Context c, int i) {
        if (owned(c, i) || coins(c) < ALL[i].price) return false;
        sp(c).edit()
            .putInt("coins", coins(c) - ALL[i].price)
            .putInt("owned", sp(c).getInt("owned", 1) | (1 << i))
            .apply();
        return true;
    }

    public static int selected(Context c) { return sp(c).getInt("skin", 0); }

    public static void select(Context c, int i) { sp(c).edit().putInt("skin", i).apply(); }
}
