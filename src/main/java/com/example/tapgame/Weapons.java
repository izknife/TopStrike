package com.example.tapgame;

public class Weapons {
    public static class W {
        public final String name;
        public final int dmg, mag, pellets;
        public final float rate, reload, spread, range;

        W(String name, int dmg, int mag, int pellets, float rate, float reload, float spread, float range) {
            this.name = name; this.dmg = dmg; this.mag = mag; this.pellets = pellets;
            this.rate = rate; this.reload = reload; this.spread = spread; this.range = range;
        }
    }

    // урон, магазин, дробинок, пауза между выстрелами (с), перезарядка (с), разброс (рад), дальность
    public static final W[] ALL = {
        new W("Пистолет",   22, 12, 1, 0.28f, 1.2f, 0.012f, 60f),
        new W("Автомат",    18, 30, 1, 0.10f, 1.8f, 0.030f, 80f),
        new W("Дробовик",   11,  6, 8, 0.80f, 2.2f, 0.090f, 25f),
        new W("Снайперка",  90,  5, 1, 1.20f, 2.5f, 0.002f, 150f),
    };
}
