package com.example.tapgame;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MenuActivity extends Activity {
    int map, team = 1;
    TextView coins;
    EditText ip;
    Button mapBtn, teamBtn;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(40), dp(16), dp(40), dp(16));

        TextView title = text("TAP SHOOTER", 30);
        coins = text("", 16);
        mapBtn = button("", v -> {
            map = (map + 1) % Maps.NAMES.length;
            refresh();
        });
        col.addView(title);
        col.addView(coins);
        col.addView(mapBtn, row());
        teamBtn = button("", v -> {
            team = 1 - team;
            refresh();
        });
        col.addView(teamBtn, row());
        col.addView(button("Играть с ботами", v -> start("solo")), row());
        col.addView(button("Создать игру по Wi-Fi (хост)", v -> start("host")), row());

        ip = new EditText(this);
        ip.setHint("IP хоста, например 192.168.1.5");
        ip.setHintTextColor(Color.GRAY);
        ip.setTextColor(Color.WHITE);
        ip.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        col.addView(ip, row());
        col.addView(button("Подключиться к хосту", v -> {
            if (ip.getText().toString().trim().isEmpty()) {
                Toast.makeText(this, "Введи IP хоста", Toast.LENGTH_SHORT).show();
            } else start("join");
        }), row());
        col.addView(button("Скины и магазин", v -> shop()), row());
        col.addView(text("Закладка бомбы: 5 на 5, раунды, закупка. Карта должна совпадать у всех игроков.", 12));

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.rgb(24, 28, 38));
        sv.addView(col);
        setContentView(sv);
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

    void refresh() {
        coins.setText("Монеты: " + Skins.coins(this));
        mapBtn.setText("Карта: " + Maps.NAMES[map] + " (нажми, чтобы сменить)");
        teamBtn.setText("Сторона в закладке бомбы: " + (team == 1 ? "Спецназ" : "Террористы"));
    }

    void start(String mode) {
        Intent i = new Intent(this, GameActivity.class);
        i.putExtra("mode", mode);
        i.putExtra("map", map);
        i.putExtra("team", team);
        i.putExtra("ip", ip.getText().toString().trim());
        startActivity(i);
    }

    void shop() {
        String[] items = new String[Skins.ALL.length];
        for (int i = 0; i < items.length; i++) {
            Skins.S s = Skins.ALL[i];
            String st = Skins.selected(this) == i ? "[выбран]"
                : Skins.owned(this, i) ? "[есть]" : (s.price + " монет");
            items[i] = s.name + "   " + st;
        }
        new AlertDialog.Builder(this)
            .setTitle("Скины (монеты: " + Skins.coins(this) + ")")
            .setItems(items, (d, i) -> {
                if (Skins.owned(this, i)) Skins.select(this, i);
                else if (Skins.buy(this, i)) {
                    Skins.select(this, i);
                    Toast.makeText(this, "Куплено", Toast.LENGTH_SHORT).show();
                } else Toast.makeText(this, "Не хватает монет", Toast.LENGTH_SHORT).show();
                refresh();
                shop();
            })
            .setNegativeButton("Закрыть", null)
            .show();
    }

    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(6), 0, dp(6));
        return t;
    }

    Button button(String s, View.OnClickListener l) {
        Button x = new Button(this);
        x.setText(s);
        x.setAllCaps(false);
        x.setOnClickListener(l);
        return x;
    }

    LinearLayout.LayoutParams row() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(8);
        return p;
    }
}
