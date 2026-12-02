package com.example.tapgame;

public class Weapons {
    public static class W {
        public final String name;
        public final int slot;      // 0 основное, 1 пистолет
        public final int team;      // -1 любой, 0 террористы, 1 спецназ
        public final int price, dmg, mag, pellets, reward;
        public final float rate, reload;
        public final float spread;  // разброс стоя (рад)
        public final float move;    // добавка к разбросу при беге
        public final float bloom;   // добавка за каждый выстрел очереди
        public final float punch;   // подброс прицела за выстрел
        public final float head;    // множитель урона в голову
        public final float range, speed, len;
        public final boolean scope;

        W(String name, int slot, int team, int price, int dmg, int mag, int pellets, int reward,
          float rate, float reload, float spread, float move, float bloom, float punch,
          float head, float range, float speed, float len, boolean scope) {
            this.name = name; this.slot = slot; this.team = team; this.price = price;
            this.dmg = dmg; this.mag = mag; this.pellets = pellets; this.reward = reward;
            this.rate = rate; this.reload = reload; this.spread = spread; this.move = move;
            this.bloom = bloom; this.punch = punch; this.head = head; this.range = range;
            this.speed = speed; this.len = len; this.scope = scope;
        }
    }

    public static final W[] ALL = {
        //    имя          слот team цена  урон маг пел  $kill  пауза  перез  разбр   бег     очередь отдача  голова дальн скор  длина  прицел
        new W("P9",          1, -1,    0,  20, 15, 1,  300, 0.22f, 1.8f, 0.006f, 0.040f, 0.0100f, 0.012f, 3.0f,  60f, 1.00f, 0.28f, false),
        new W("Hand-50",     1, -1,  700,  55,  7, 1,  300, 0.60f, 2.2f, 0.004f, 0.060f, 0.0300f, 0.040f, 2.5f,  70f, 0.98f, 0.34f, false),
        new W("Viper SMG",   0, -1, 1200,  17, 30, 1,  600, 0.075f,2.0f, 0.010f, 0.030f, 0.0050f, 0.008f, 2.5f,  50f, 1.00f, 0.45f, false),
        new W("Pump-12",     0, -1, 1100,  12,  6, 8,  900, 0.90f, 2.4f, 0.060f, 0.020f, 0.0000f, 0.050f, 1.5f,  30f, 0.95f, 0.55f, false),
        new W("KR-47",       0,  0, 2700,  31, 30, 1,  300, 0.10f, 2.4f, 0.004f, 0.090f, 0.0030f, 0.014f, 3.5f, 100f, 0.92f, 0.60f, false),
        new W("C-4A",        0,  1, 3100,  27, 30, 1,  300, 0.09f, 2.2f, 0.003f, 0.080f, 0.0025f, 0.011f, 3.5f, 100f, 0.94f, 0.58f, false),
        new W("Longbow",     0, -1, 4750, 110,  5, 1,  100, 1.30f, 3.4f, 0.002f, 0.150f, 0.0000f, 0.060f, 1.0f, 200f, 0.80f, 0.78f, true),
    };

    public static final int ARMOR = 100, KIT = 101, ARMOR_PRICE = 650, KIT_PRICE = 400;
}
