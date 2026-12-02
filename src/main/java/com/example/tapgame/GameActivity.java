package com.example.tapgame;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

public class GameActivity extends Activity {
    Game game;
    Net net;
    final Game.Input in = new Game.Input();
    GLSurfaceView gl;
    RadarView radar;
    TextView top, info, msg;
    Button weaponBtn, useBtn, buyBtn, scopeBtn;
    final Handler h = new Handler(Looper.getMainLooper());
    int movePtr = -1, lookPtr = -1, banked;
    float mx0, my0, lx, ly, fx, fy;
    String hostIp = "", notice = "";
    long noticeUntil;
    boolean joining;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        String mode = getIntent().getStringExtra("mode");
        int map = getIntent().getIntExtra("map", 0);
        int myTeam = getIntent().getIntExtra("team", Game.CT);
        int skin = Skins.selected(this);

        game = new Game(Maps.DATA[map]);
        joining = "join".equals(mode);
        game.local = game.addPlayer(false, false, skin, game.defuse && !joining ? myTeam : -1);
        game.local.local = true;
        if (joining) {
            game.client = true;
            net = Net.join(game, getIntent().getStringExtra("ip"), skin);
        } else {
            boolean host = "host".equals(mode);
            if (game.defuse) {
                for (int i = 0; i < 4; i++) game.addPlayer(true, false, (i + 1) % Skins.ALL.length, myTeam);
                for (int i = 0; i < 5; i++) game.addPlayer(true, false, (i + 2) % Skins.ALL.length, 1 - myTeam);
                game.startMatch();
            } else {
                game.setWeapon(game.local, 4);
                int[] pick = {0, 2, 4, 5};
                for (int i = 0; i < (host ? 1 : 3); i++) {
                    Game.Player bt = game.addPlayer(true, false, i + 1);
                    game.setWeapon(bt, pick[i % pick.length]);
                }
            }
            if (host) {
                net = Net.host(game);
                hostIp = Net.localIp() + ":" + Net.PORT;
            }
        }

        FrameLayout root = new FrameLayout(this);
        gl = new GLSurfaceView(this);
        gl.setEGLContextClientVersion(2);
        gl.setRenderer(new Renderer(game, in));
        root.addView(gl);

        View touch = new View(this);
        touch.setOnTouchListener(this::onStick);
        root.addView(touch, new FrameLayout.LayoutParams(-1, -1));

        TextView cross = new TextView(this);
        cross.setText("+");
        cross.setTextColor(Color.WHITE);
        cross.setTextSize(30);
        root.addView(cross, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        radar = new RadarView(this, game);
        FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(dp(150), dp(112), Gravity.TOP | Gravity.START);
        rp.setMargins(dp(8), dp(8), 0, 0);
        radar.setVisibility(game.defuse ? View.VISIBLE : View.GONE);
        root.addView(radar, rp);

        top = text(18);
        root.addView(top, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        msg = text(16);
        msg.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        mp.topMargin = dp(60);
        root.addView(msg, mp);

        info = text(14);
        info.setPadding(dp(12), 0, 0, dp(8));
        root.addView(info, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START));

        Button fire = btn("ОГОНЬ");
        fire.setOnTouchListener(this::onFire);
        root.addView(fire, lp(110, Gravity.BOTTOM | Gravity.END, 28, 24));

        Button reload = btn("R");
        reload.setOnClickListener(v -> in.reload = true);
        root.addView(reload, lp(64, Gravity.BOTTOM | Gravity.END, 160, 30));

        weaponBtn = btn(Weapons.ALL[game.local.weapon].name);
        weaponBtn.setOnClickListener(v -> switchWeapon());
        root.addView(weaponBtn, lp(80, Gravity.BOTTOM | Gravity.END, 50, 150));

        useBtn = btn("E");
        useBtn.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) in.use = true;
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) in.use = false;
            return true;
        });
        useBtn.setVisibility(View.GONE);
        root.addView(useBtn, lp(84, Gravity.BOTTOM | Gravity.END, 150, 110));

        scopeBtn = btn("Прицел");
        scopeBtn.setOnClickListener(v -> in.scope = !in.scope);
        scopeBtn.setVisibility(View.GONE);
        root.addView(scopeBtn, lp(70, Gravity.BOTTOM | Gravity.END, 50, 245));

        buyBtn = btn("$");
        buyBtn.setOnClickListener(v -> showBuy());
        buyBtn.setVisibility(View.GONE);
        root.addView(buyBtn, lp(70, Gravity.TOP | Gravity.END, 12, 62));

        Button exit = btn("X");
        exit.setOnClickListener(v -> finish());
        root.addView(exit, lp(44, Gravity.TOP | Gravity.END, 12, 8));

        setContentView(root);
        hideBars();
    }

    // ----- действия -----
    void switchWeapon() {
        Game.Player p = game.local;
        int next;
        if (game.defuse) next = (p.weapon == p.secondary && p.primary >= 0) ? p.primary : p.secondary;
        else next = (p.weapon + 1) % Weapons.ALL.length;
        in.weapon = next;
    }

    void buy(int id) {
        if (game.client && net != null) net.requestBuy(id);
        else game.requestBuy(game.local, id);
    }

    void showBuy() {
        final Game.Player p = game.local;
        if (!game.canBuy(p)) return;
        final List<Integer> ids = new ArrayList<>();
        List<String> names = new ArrayList<>();
        int[] ws = {1, 2, 3, p.team == Game.T ? 4 : 5, 6};
        for (int id : ws) {
            Weapons.W w = Weapons.ALL[id];
            boolean own = p.primary == id || p.secondary == id;
            ids.add(id);
            names.add(w.name + "   $" + w.price + (own ? "   [есть]" : ""));
        }
        ids.add(Weapons.ARMOR);
        names.add("Бронежилет   $" + Weapons.ARMOR_PRICE + (p.armor >= 100 ? "   [есть]" : ""));
        if (p.team == Game.CT) {
            ids.add(Weapons.KIT);
            names.add("Набор сапёра (быстрое разминирование)   $" + Weapons.KIT_PRICE + (p.kit ? "   [есть]" : ""));
        }
        new AlertDialog.Builder(this)
            .setTitle("Закупка   $" + p.money)
            .setItems(names.toArray(new String[0]), (d, i) -> {
                buy(ids.get(i));
                h.postDelayed(this::showBuy, 200);
            })
            .setNegativeButton("Закрыть", null)
            .show();
    }

    // ----- ввод -----
    boolean onStick(View v, MotionEvent e) {
        int a = e.getActionMasked(), idx = e.getActionIndex();
        switch (a) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int id = e.getPointerId(idx);
                float x = e.getX(idx), y = e.getY(idx);
                if (x < v.getWidth() * 0.45f) {
                    if (movePtr < 0) { movePtr = id; mx0 = x; my0 = y; }
                } else if (lookPtr < 0) {
                    lookPtr = id; lx = x; ly = y;
                }
                break;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    int id = e.getPointerId(i);
                    float x = e.getX(i), y = e.getY(i);
                    if (id == movePtr) {
                        in.mx = dead((x - mx0) / 110f);
                        in.mz = dead(-(y - my0) / 110f);
                    } else if (id == lookPtr) {
                        in.look((x - lx) * 0.006f, -(y - ly) * 0.006f);
                        lx = x; ly = y;
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int id = e.getPointerId(idx);
                if (id == movePtr) { movePtr = -1; in.mx = 0; in.mz = 0; }
                if (id == lookPtr) lookPtr = -1;
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                movePtr = -1; lookPtr = -1; in.mx = 0; in.mz = 0;
                break;
        }
        return true;
    }

    /** Кнопка огня: держишь = стреляешь, ведёшь пальцем = прицеливаешься. */
    boolean onFire(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                in.fire = true; fx = e.getX(); fy = e.getY();
                break;
            case MotionEvent.ACTION_MOVE:
                in.look((e.getX() - fx) * 0.006f, -(e.getY() - fy) * 0.006f);
                fx = e.getX(); fy = e.getY();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                in.fire = false;
                break;
        }
        return true;
    }

    static float dead(float v) {
        v = Math.max(-1f, Math.min(1f, v));
        return Math.abs(v) < 0.12f ? 0f : v;
    }

    // ----- интерфейс -----
    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    FrameLayout.LayoutParams lp(int size, int gravity, int right, int bottom) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(size), dp(size), gravity);
        p.setMargins(dp(right), dp(bottom), dp(right), dp(bottom));
        return p;
    }

    TextView text(int size) {
        TextView t = new TextView(this);
        t.setTextColor(Color.WHITE);
        t.setTextSize(size);
        t.setShadowLayer(4f, 1f, 1f, Color.BLACK);
        return t;
    }

    Button btn(String text) {
        Button x = new Button(this);
        x.setText(text);
        x.setTextColor(Color.WHITE);
        x.setTextSize(11);
        x.setAllCaps(false);
        x.setMinWidth(0);
        x.setMinHeight(0);
        x.setPadding(0, 0, 0, 0);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(Color.argb(90, 255, 255, 255));
        g.setStroke(dp(2), Color.argb(170, 255, 255, 255));
        x.setBackground(g);
        return x;
    }

    void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) hideBars();
    }

    int earned() { return game.client ? game.local.kills * 10 : game.coinsEarned; }

    void bank() {
        int e = earned();
        if (e > banked) { Skins.addCoins(this, e - banked); banked = e; }
    }

    String clock() {
        if (game.state == Game.FREEZE) return "Закупка " + (int) Math.ceil(game.stateT);
        if (game.state == Game.LIVE) {
            if (game.bombState == 2) return "БОМБА " + (int) Math.ceil(game.bombT);
            int t = (int) Math.ceil(game.stateT);
            return (t / 60) + ":" + (t % 60 < 10 ? "0" : "") + (t % 60);
        }
        return game.state == Game.END ? "Конец раунда" : "Матч окончен";
    }

    void refreshHud() {
        Game.Player p = game.local;
        Weapons.W w = Weapons.ALL[p.weapon];
        weaponBtn.setText(w.name);

        if (game.defuse) {
            top.setText("СПЕЦНАЗ " + game.score[Game.CT] + "    " + clock() + "    ТЕРРОРИСТЫ " + game.score[Game.T]);
        } else {
            top.setText("Убийств " + p.kills + "    Смертей " + p.deaths);
        }

        StringBuilder s = new StringBuilder();
        s.append("HP ").append(p.hp);
        if (game.defuse) s.append("    Броня ").append(p.armor).append("    $").append(p.money);
        s.append("\n").append(w.name).append("   ").append(p.reloadT > 0 ? "перезарядка" : (p.ammo + "/" + w.mag));
        if (!game.defuse) s.append("\nМонеты +").append(earned());
        if (!hostIp.isEmpty()) s.append("\nВы хост. Друзья вводят: ").append(hostIp);
        if (net != null && net.error != null) s.append("\nСеть: ").append(net.error);
        else if (joining && !net.joined) s.append("\nПодключение...");
        info.setText(s.toString());

        StringBuilder m = new StringBuilder();
        if (game.banner > 0 && game.banner < Game.BANNERS.length) m.append(Game.BANNERS[game.banner]);
        if (game.defuse && game.state == Game.END && game.winnerTeam >= 0) {
            m.append("\nРаунд за ").append(game.winnerTeam == Game.CT ? "спецназ" : "террористов");
        }
        String n = game.notice;
        if (n != null) { notice = n; noticeUntil = System.currentTimeMillis() + 1500; game.notice = null; }
        if (System.currentTimeMillis() < noticeUntil) m.append("\n").append(notice);
        String hint = game.useHint(p);
        if (game.defuse && !p.alive()) m.append("\nВы убиты. Наблюдаете за напарником.");
        else if (hint != null) {
            m.append("\nДержи E: ").append(hint);
            if (p.useT > 0) {
                float need = p.team == Game.T ? Game.PLANT_T : (p.kit ? 5f : 10f);
                m.append(" ").append(Math.min(100, (int) (p.useT / need * 100))).append("%");
            }
        } else if (game.canBuy(p)) m.append("\nЗакупка: кнопка $");
        msg.setText(m.toString());

        useBtn.setText(hint == null ? "E" : hint);
        useBtn.setVisibility(hint != null ? View.VISIBLE : View.GONE);
        if (hint == null) in.use = false;
        buyBtn.setVisibility(game.canBuy(p) ? View.VISIBLE : View.GONE);
        scopeBtn.setVisibility(w.scope && p.alive() ? View.VISIBLE : View.GONE);
        radar.invalidate();
    }

    final Runnable tick = new Runnable() {
        @Override public void run() {
            refreshHud();
            h.postDelayed(this, 100);
        }
    };

    @Override protected void onResume() { super.onResume(); gl.onResume(); h.post(tick); }

    @Override protected void onPause() {
        super.onPause();
        gl.onPause();
        h.removeCallbacks(tick);
        bank();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (net != null) net.stop();
        bank();
    }
}
