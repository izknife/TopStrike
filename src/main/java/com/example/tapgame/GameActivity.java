package com.example.tapgame;

import android.app.Activity;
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

public class GameActivity extends Activity {
    Game game;
    Net net;
    final Game.Input in = new Game.Input();
    GLSurfaceView gl;
    TextView hud;
    final Handler h = new Handler(Looper.getMainLooper());
    int movePtr = -1, lookPtr = -1, banked, curWeapon = 1;
    float mx0, my0, lx, ly, fx, fy;
    String hostIp = "";
    boolean joining;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        String mode = getIntent().getStringExtra("mode");
        int map = getIntent().getIntExtra("map", 0);
        int skin = Skins.selected(this);

        game = new Game(Maps.DATA[map]);
        game.local = game.addPlayer(false, false, skin);
        game.local.local = true;
        joining = "join".equals(mode);
        if (joining) {
            game.client = true;
            net = Net.join(game, getIntent().getStringExtra("ip"), skin);
        } else {
            boolean host = "host".equals(mode);
            int bots = host ? 1 : 3;
            for (int i = 0; i < bots; i++) {
                Game.Player bt = game.addPlayer(true, false, i + 1);
                game.setWeapon(bt, i % 3);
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

        hud = new TextView(this);
        hud.setTextColor(Color.WHITE);
        hud.setTextSize(14);
        hud.setShadowLayer(3f, 1f, 1f, Color.BLACK);
        hud.setPadding(dp(12), dp(8), 0, 0);
        root.addView(hud, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));

        Button fire = btn("ОГОНЬ");
        fire.setOnTouchListener(this::onFire);
        root.addView(fire, lp(110, Gravity.BOTTOM | Gravity.END, 28, 24));

        Button reload = btn("R");
        reload.setOnClickListener(v -> in.reload = true);
        root.addView(reload, lp(64, Gravity.BOTTOM | Gravity.END, 160, 30));

        final Button weapon = btn(Weapons.ALL[curWeapon].name);
        weapon.setOnClickListener(v -> {
            curWeapon = (curWeapon + 1) % Weapons.ALL.length;
            in.weapon = curWeapon;
            weapon.setText(Weapons.ALL[curWeapon].name);
        });
        root.addView(weapon, lp(80, Gravity.BOTTOM | Gravity.END, 50, 150));

        Button exit = btn("X");
        exit.setOnClickListener(v -> finish());
        root.addView(exit, lp(44, Gravity.TOP | Gravity.END, 12, 8));

        setContentView(root);
        hideBars();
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

    String hudText() {
        Game.Player p = game.local;
        Weapons.W w = Weapons.ALL[p.weapon];
        StringBuilder s = new StringBuilder();
        s.append(w.name).append("  ").append(p.reloadT > 0 ? "перезарядка" : (p.ammo + "/" + w.mag));
        s.append("\nHP ").append(p.hp).append("   Убийств ").append(p.kills).append("   Смертей ").append(p.deaths);
        s.append("\nМонеты +").append(earned());
        if (!p.alive()) s.append("\nВы убиты, возрождение...");
        if (!hostIp.isEmpty()) s.append("\nВы хост. Друзья вводят: ").append(hostIp);
        if (net != null && net.error != null) s.append("\nСеть: ").append(net.error);
        else if (joining && !net.joined) s.append("\nПодключение...");
        return s.toString();
    }

    final Runnable tick = new Runnable() {
        @Override public void run() {
            hud.setText(hudText());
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
