package com.example.tapgame;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** 3D-рендер на OpenGL ES 2.0: всё из одного куба с разными размерами и цветами. */
public class Renderer implements GLSurfaceView.Renderer {
    static final String VS =
        "uniform mat4 uVP; uniform mat4 uModel; uniform vec3 uSize;" +
        "attribute vec3 aPos; attribute vec3 aNorm;" +
        "varying vec3 vN; varying vec3 vW;" +
        "void main(){ vec4 w = uModel * vec4(aPos * uSize, 1.0);" +
        " vW = w.xyz; vN = (uModel * vec4(aNorm, 0.0)).xyz; gl_Position = uVP * w; }";
    static final String FS =
        "precision mediump float; uniform vec4 uColor; varying vec3 vN; varying vec3 vW;" +
        "void main(){ vec3 c = uColor.rgb;" +
        " if (vN.y > 0.9 && abs(vW.y) < 0.01) c *= 0.85 + 0.15 * mod(floor(vW.x) + floor(vW.z), 2.0);" +
        " float d = max(dot(normalize(vN), normalize(vec3(0.4, 1.0, 0.3))), 0.0);" +
        " gl_FragColor = vec4(c * (0.45 + 0.55 * d), 1.0); }";

    static final float[][] WALLPAL = {{0.42f, 0.43f, 0.47f}, {0.58f, 0.58f, 0.60f}, {0.66f, 0.22f, 0.16f},
        {0.20f, 0.36f, 0.62f}, {0.26f, 0.50f, 0.32f}, {0.72f, 0.52f, 0.26f}};
    static final float[] PLATFORM = {0.66f, 0.66f, 0.70f}, RAMP = {0.74f, 0.72f, 0.66f}, FLOOR_IN = {0.62f, 0.60f, 0.55f};
    static final float[] FLOOR = {0.76f, 0.68f, 0.50f}, FLOOR_DM = {0.30f, 0.50f, 0.30f},
        WALL = {0.62f, 0.55f, 0.45f}, WALL_DM = {0.55f, 0.57f, 0.62f}, CRATE = {0.72f, 0.52f, 0.26f},
        DARK = {0.15f, 0.15f, 0.18f}, SKINTONE = {0.9f, 0.72f, 0.58f},
        TCOL = {0.85f, 0.60f, 0.25f}, CTCOL = {0.25f, 0.45f, 0.85f}, ALLY = {0.25f, 0.45f, 0.85f},
        BOT = {0.80f, 0.25f, 0.25f}, YELLOW = {1f, 0.9f, 0.3f}, RED = {0.9f, 0.1f, 0.1f},
        SITE_A = {1.0f, 0.55f, 0.15f}, SITE_B = {0.25f, 0.75f, 0.95f};

    final Game game;
    final Game.Input in;
    int prog, aPos, aNorm, uVP, uModel, uSize, uColor;
    FloatBuffer cube, cyl, wedge, lineBuf;
    int cylCount, curShape = -1, curCount = 36;
    final float[] gbase = new float[16];
    final java.util.HashMap<Integer, float[]> anim = new java.util.HashMap<>();
    final float[] lineData = new float[12];
    final float[] proj = new float[16], view = new float[16], vp = new float[16];
    final float[] m = new float[16], base = new float[16];
    final List<float[]> walls = new ArrayList<>(), decals = new ArrayList<>(), platforms = new ArrayList<>(), ramps = new ArrayList<>();
    float aspect = 1.7f;
    long last;

    public Renderer(Game game, Game.Input in) {
        this.game = game;
        this.in = in;
        // соседние клетки одной высоты склеиваем в один длинный блок: меньше вызовов отрисовки
        for (int j = 0; j < game.rows; j++) {
            int i = 0;
            while (i < game.cols) {
                float h = game.hgt[i][j];
                if (h > 0) {
                    int k = i;
                    while (k + 1 < game.cols && game.hgt[k + 1][j] == h) k++;
                    int col = h > 4f ? 0 : h > 2.7f ? 1 : h > 2f ? 2 + ((i / 3 + j) % 3) : 5;   // стена, перегородка, контейнер, ящик
                    walls.add(new float[]{i * Game.CELL, j * Game.CELL, (k - i + 1) * Game.CELL, h, col});
                    i = k + 1;
                } else if (game.ramp[i][j] > 0) {
                    ramps.add(new float[]{i, j, game.ramp[i][j], game.floor[i][j]});
                    i++;
                } else if (game.floor[i][j] > 0) {
                    float fh = game.floor[i][j];
                    int k = i;
                    while (k + 1 < game.cols && game.ramp[k + 1][j] == 0 && game.hgt[k + 1][j] == 0 && game.floor[k + 1][j] == fh) k++;
                    platforms.add(new float[]{i * Game.CELL, j * Game.CELL, (k - i + 1) * Game.CELL, fh});
                    i = k + 1;
                } else {
                    int zn = game.zone[i][j];
                    if (zn > 0) {
                        int k = i;
                        while (k + 1 < game.cols && game.zone[k + 1][j] == zn && game.hgt[k + 1][j] == 0) k++;
                        decals.add(new float[]{i * Game.CELL, j * Game.CELL, (k - i + 1) * Game.CELL, zn});
                        i = k + 1;
                    } else i++;
                }
            }
        }
    }

    @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        int vs = shader(GLES20.GL_VERTEX_SHADER, VS), fs = shader(GLES20.GL_FRAGMENT_SHADER, FS);
        prog = GLES20.glCreateProgram();
        GLES20.glAttachShader(prog, vs);
        GLES20.glAttachShader(prog, fs);
        GLES20.glLinkProgram(prog);
        aPos = GLES20.glGetAttribLocation(prog, "aPos");
        aNorm = GLES20.glGetAttribLocation(prog, "aNorm");
        uVP = GLES20.glGetUniformLocation(prog, "uVP");
        uModel = GLES20.glGetUniformLocation(prog, "uModel");
        uSize = GLES20.glGetUniformLocation(prog, "uSize");
        uColor = GLES20.glGetUniformLocation(prog, "uColor");
        cube = buf(cubeData());
        float[] cd = cylData(12);
        cylCount = cd.length / 6;
        cyl = buf(cd);
        wedge = buf(wedgeData());
        lineBuf = buf(lineData);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
    }

    @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
        GLES20.glViewport(0, 0, w, h);
        aspect = (float) w / Math.max(1, h);
    }

    @Override public void onDrawFrame(GL10 gl) {
        long now = System.nanoTime();
        float dt = last == 0 ? 0.016f : Math.min(0.05f, (now - last) / 1e9f);
        last = now;

        // --- ввод ---
        Game.Player me = game.local;
        float[] look = in.takeLook();
        float sens = me.scoped ? 0.35f : 1f;
        me.yaw += look[0] * sens;
        me.pitch = Math.max(-1.4f, Math.min(1.4f, me.pitch + look[1] * sens));
        me.mx = in.mx; me.mz = in.mz; me.fire = in.fire; me.use = in.use;
        boolean canScope = Weapons.ALL[me.weapon].scope;
        if (!canScope) in.scope = false;
        me.scoped = in.scope && canScope && me.alive();
        if (in.reload) { me.reload = true; in.reload = false; }
        int w = in.weapon;
        if (w >= 0) {
            in.weapon = -1;
            if (game.defuse) game.switchTo(me, w); else game.setWeapon(me, w);
        }
        game.update(dt);

        // --- камера (если убит, смотрим глазами живого напарника) ---
        Game.Player cam = me;
        if (!me.alive() && game.defuse) {
            Game.Player any = null;
            cam = null;
            for (Game.Player p : game.players) {
                if (!p.alive()) continue;
                if (p.team == me.team) { cam = p; break; }
                if (any == null) any = p;
            }
            if (cam == null) cam = any;
            if (cam == null) cam = me;
        }
        boolean self = cam == me;
        float fov = self && me.scoped ? 20f : 70f;
        Matrix.perspectiveM(proj, 0, fov, aspect, 0.05f, 150f);

        GLES20.glClearColor(0.53f, 0.74f, 0.90f, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);

        float pit = cam.pitch + (self ? cam.punch : 0f);
        float cp = (float) Math.cos(pit);
        float dx = (float) Math.sin(cam.yaw) * cp, dy = (float) Math.sin(pit), dz = (float) -Math.cos(cam.yaw) * cp;
        float ey = cam.y + Game.EYE;
        Matrix.setLookAtM(view, 0, cam.x, ey, cam.z, cam.x + dx, ey + dy, cam.z + dz, 0f, 1f, 0f);
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0);

        GLES20.glUseProgram(prog);
        curShape = -1;
        useShape(0);
        GLES20.glUniformMatrix4fv(uVP, 1, false, vp, 0);

        // пол
        float W = game.cols * Game.CELL, D = game.rows * Game.CELL;
        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, W / 2f, -0.05f, D / 2f);
        box(m, W, 0.05f, D, game.defuse ? FLOOR_IN : FLOOR_DM);

        // зоны закладки бомбы
        for (float[] d : decals) {
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, d[0] + d[2] / 2f, 0f, d[1] + Game.CELL / 2f);
            box(m, d[2], 0.03f, Game.CELL, d[3] == 1f ? SITE_A : SITE_B);
        }

        // стены, контейнеры, ящики
        for (float[] b : walls) {
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, b[0] + b[2] / 2f, 0f, b[1] + Game.CELL / 2f);
            float[] wc = game.defuse ? WALLPAL[(int) b[4]] : (b[3] > 2f ? WALL_DM : CRATE);
            box(m, b[2], b[3], Game.CELL, wc);
        }

        // площадки (второй этаж)
        for (float[] pl : platforms) {
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, pl[0] + pl[2] / 2f, 0f, pl[1] + Game.CELL / 2f);
            box(m, pl[2], pl[3], Game.CELL, PLATFORM);
        }

        // пандусы
        useShape(2);
        for (float[] r : ramps) {
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, (r[0] + 0.5f) * Game.CELL, r[3], (r[1] + 0.5f) * Game.CELL);
            Matrix.rotateM(m, 0, -90f * (r[2] - 1f), 0f, 1f, 0f);
            box(m, Game.CELL, 1f, Game.CELL, RAMP);
        }
        useShape(0);

        // бомба на земле
        if (game.bombState == 1 || game.bombState == 2) {
            boolean blink = game.bombState == 2 && (now / 250000000L) % 2 == 0;
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, game.bombX, game.floorAt(game.bombX, game.bombZ) + 0.03f, game.bombZ);
            box(m, 0.5f, 0.25f, 0.35f, blink ? YELLOW : RED);
        }

        // другие игроки и боты
        for (Game.Player p : game.players) {
            if (p == cam || !p.alive()) continue;
            float[] an = anim.get(p.id);
            if (an == null) { an = new float[]{p.x, p.z, 0f, 0f}; anim.put(p.id, an); }
            float moved = (float) Math.hypot(p.x - an[0], p.z - an[1]);
            an[0] = p.x; an[1] = p.z;
            float speed = Math.min(1f, moved / Math.max(dt, 0.001f) / 5f);
            an[3] += (speed - an[3]) * Math.min(1f, dt * 8f);
            an[2] += Math.min(moved, 0.5f) * 4.2f;
            float sw = (float) Math.sin(an[2]) * 35f * an[3];

            int pal = p.team >= 0 ? p.team : (p.bot ? 0 : 1);
            Matrix.setIdentityM(base, 0);
            Matrix.translateM(base, 0, p.x, p.y, p.z);
            Matrix.rotateM(base, 0, (float) Math.toDegrees(-p.yaw), 0f, 1f, 0f);
            boolean near = (p.x - cam.x) * (p.x - cam.x) + (p.z - cam.z) * (p.z - cam.z) < 100f;
            drawParts(Models.CHAR, base, pal, null, sw, -sw, true);
            System.arraycopy(base, 0, gbase, 0, 16);
            Matrix.translateM(gbase, 0, Models.GUN_IN_HAND[0], Models.GUN_IN_HAND[1], Models.GUN_IN_HAND[2]);
            int gw = Math.max(0, Math.min(p.weapon, Models.GUNS.length - 1));
            drawParts(Models.GUNS[gw], gbase, pal, Skins.color(p.skin), 0f, 0f, near);
        }

        // трассеры выстрелов
        bindLine();
        GLES20.glLineWidth(3f);
        Matrix.setIdentityM(m, 0);
        GLES20.glUniformMatrix4fv(uModel, 1, false, m, 0);
        GLES20.glUniform3f(uSize, 1f, 1f, 1f);
        GLES20.glUniform4f(uColor, YELLOW[0], YELLOW[1], YELLOW[2], 1f);
        for (float[] t : game.tracers) {
            lineData[0] = t[0]; lineData[1] = t[1]; lineData[2] = t[2]; lineData[4] = 1f;
            lineData[6] = t[3]; lineData[7] = t[4]; lineData[8] = t[5]; lineData[10] = 1f;
            lineBuf.position(0);
            lineBuf.put(lineData);
            lineBuf.position(0);
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2);
        }

        curShape = -1;
        useShape(0);
        GLES20.glUniformMatrix4fv(uVP, 1, false, vp, 0);

        // оружие и руки от первого лица (поверх всего)
        if (self && me.alive() && !me.scoped) {
            int gw = Math.max(0, Math.min(me.weapon, Models.GUNS.length - 1));
            int pal = me.team >= 0 ? me.team : 1;
            float t = now / 1e9f, amp = Math.min(1f, (float) Math.hypot(me.mx, me.mz));
            float down = me.reloadT > 0 ? 0.18f : 0f;
            GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT);
            curShape = -1;
            useShape(0);
            GLES20.glUniformMatrix4fv(uVP, 1, false, proj, 0);
            Matrix.setIdentityM(gbase, 0);
            Matrix.translateM(gbase, 0, 0.20f + (float) Math.sin(t * 8f) * 0.006f * amp,
                -0.20f - down + (float) Math.abs(Math.sin(t * 8f)) * 0.008f * amp, -0.32f + me.kick * 0.07f);
            Matrix.rotateM(gbase, 0, me.kick * 3f - (me.reloadT > 0 ? 25f : 0f), 1f, 0f, 0f);
            drawParts(Models.GUNS[gw], gbase, pal, Skins.color(me.skin), 0f, 0f, true);
            float[] sleeve = Models.TEAM_PAL[pal][0], skinTone = Models.TEAM_PAL[pal][2];
            float lz = Models.MUZZLE[gw] * 0.55f;
            hand(0.0f, -0.045f, 0.01f, skinTone, sleeve);
            hand(-0.03f, -0.05f, gw <= 1 ? 0.0f : lz, skinTone, sleeve);
            if (me.kick > 0.55f) {
                System.arraycopy(gbase, 0, m, 0, 16);
                Matrix.translateM(m, 0, 0f, 0.03f, Models.MUZZLE[gw] - 0.04f);
                Matrix.rotateM(m, 0, (now / 3000000L) % 90, 0f, 0f, 1f);
                Matrix.translateM(m, 0, 0f, -0.035f, 0f);
                useShape(0);
                box(m, 0.07f, 0.07f, 0.05f, YELLOW);
            }
        }
    }

    /** Рука от первого лица: кисть и рукав, уходящий вниз к камере (координаты оружия в gbase). */
    void hand(float x, float y, float z, float[] skinTone, float[] sleeve) {
        System.arraycopy(gbase, 0, base, 0, 16);
        System.arraycopy(base, 0, m, 0, 16);
        Matrix.translateM(m, 0, x, y - 0.035f, z);
        box(m, 0.07f, 0.07f, 0.08f, skinTone);
        System.arraycopy(base, 0, m, 0, 16);
        Matrix.translateM(m, 0, x + 0.01f, y - 0.07f, z + 0.20f);
        Matrix.rotateM(m, 0, 22f, 1f, 0f, 0f);
        Matrix.translateM(m, 0, 0f, -0.035f, 0f);
        box(m, 0.075f, 0.075f, 0.34f, sleeve);
    }

    /** Рисует список деталей модели (см. Models). */
    void drawParts(float[][] parts, float[] baseM, int team, float[] skin, float swL, float swR, boolean near) {
        for (float[] p : parts) {
            if (p[12] == 1f && !near) continue;                // мелкие детали только вблизи
            int pt = (int) p[11];
            if (pt != -1 && pt != team) continue;
            System.arraycopy(baseM, 0, m, 0, 16);
            int g = (int) p[10];
            if (g == 1 || g == 2) {
                float[] pv = Models.PIVOT[g];
                Matrix.translateM(m, 0, pv[0], pv[1], pv[2]);
                Matrix.rotateM(m, 0, g == 1 ? swL : swR, 1f, 0f, 0f);
                Matrix.translateM(m, 0, -pv[0], -pv[1], -pv[2]);
            }
            Matrix.translateM(m, 0, p[1], p[2], p[3]);
            Matrix.rotateM(m, 0, p[8], 0f, 0f, 1f);
            int ci = (int) p[9];
            float[] col = ci == 0 ? skin : ci >= 10 ? Models.TEAM_PAL[team][ci - 10] : Models.GUN_PAL[ci];
            if (col == null) col = Models.GUN_PAL[1];
            if (p[0] == 0f) {
                Matrix.rotateM(m, 0, p[7], 1f, 0f, 0f);
                Matrix.translateM(m, 0, 0f, -p[5] / 2f, 0f);
                useShape(0);
                box(m, p[4], p[5], p[6], col);
            } else {
                Matrix.rotateM(m, 0, p[7] - 90f, 1f, 0f, 0f);
                Matrix.translateM(m, 0, 0f, -p[6] / 2f, 0f);
                useShape(1);
                box(m, p[4], p[6], p[4], col);
            }
        }
    }

    void useShape(int s) {
        if (s == curShape) return;
        curShape = s;
        bind(s == 0 ? cube : s == 1 ? cyl : wedge);
        curCount = s == 0 ? 36 : s == 1 ? cylCount : 18;
    }

    void box(float[] model, float sx, float sy, float sz, float[] c) {
        GLES20.glUniformMatrix4fv(uModel, 1, false, model, 0);
        GLES20.glUniform3f(uSize, sx, sy, sz);
        GLES20.glUniform4f(uColor, c[0], c[1], c[2], 1f);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, curCount);
    }

    void bindLine() { bind(lineBuf); curShape = -1; }

    void bind(FloatBuffer b) {
        b.position(0);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 24, b);
        GLES20.glEnableVertexAttribArray(aPos);
        b.position(3);
        GLES20.glVertexAttribPointer(aNorm, 3, GLES20.GL_FLOAT, false, 24, b);
        GLES20.glEnableVertexAttribArray(aNorm);
        b.position(0);
    }

    static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("shader: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    static FloatBuffer buf(float[] d) {
        FloatBuffer fb = ByteBuffer.allocateDirect(d.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(d);
        fb.position(0);
        return fb;
    }

    /** Клин для пандуса: x,z от -0.5 до 0.5, высота растёт от 0 до 1 к северу (-z). */
    static float[] wedgeData() {
        float s = 0.894f, c = 0.447f;
        return new float[]{
            -.5f, 0, .5f, 0, s, c,   .5f, 0, .5f, 0, s, c,   .5f, 1, -.5f, 0, s, c,
            -.5f, 0, .5f, 0, s, c,   .5f, 1, -.5f, 0, s, c,  -.5f, 1, -.5f, 0, s, c,
            .5f, 0, -.5f, 0, 0, -1,  -.5f, 0, -.5f, 0, 0, -1, -.5f, 1, -.5f, 0, 0, -1,
            .5f, 0, -.5f, 0, 0, -1,  -.5f, 1, -.5f, 0, 0, -1,  .5f, 1, -.5f, 0, 0, -1,
            -.5f, 0, .5f, -1, 0, 0,  -.5f, 0, -.5f, -1, 0, 0, -.5f, 1, -.5f, -1, 0, 0,
            .5f, 0, .5f, 1, 0, 0,    .5f, 1, -.5f, 1, 0, 0,   .5f, 0, -.5f, 1, 0, 0};
    }

    /** Цилиндр вдоль Y (y от 0 до 1, радиус 0.5): гладкие бока и две крышки. */
    static float[] cylData(int n) {
        float[] out = new float[n * 12 * 6];
        int k = 0;
        for (int i = 0; i < n; i++) {
            double a0 = 2 * Math.PI * i / n, a1 = 2 * Math.PI * (i + 1) / n;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0), c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float[][] side = {
                {0.5f * c0, 0f, 0.5f * s0, c0, 0f, s0}, {0.5f * c1, 0f, 0.5f * s1, c1, 0f, s1},
                {0.5f * c1, 1f, 0.5f * s1, c1, 0f, s1}, {0.5f * c0, 0f, 0.5f * s0, c0, 0f, s0},
                {0.5f * c1, 1f, 0.5f * s1, c1, 0f, s1}, {0.5f * c0, 1f, 0.5f * s0, c0, 0f, s0}};
            float[][] top = {{0f, 1f, 0f, 0f, 1f, 0f}, {0.5f * c0, 1f, 0.5f * s0, 0f, 1f, 0f}, {0.5f * c1, 1f, 0.5f * s1, 0f, 1f, 0f}};
            float[][] bot = {{0f, 0f, 0f, 0f, -1f, 0f}, {0.5f * c1, 0f, 0.5f * s1, 0f, -1f, 0f}, {0.5f * c0, 0f, 0.5f * s0, 0f, -1f, 0f}};
            for (float[][] part : new float[][][]{side, top, bot})
                for (float[] v : part) for (float x : v) out[k++] = x;
        }
        return out;
    }

    /** Куб: x,z от -0.5 до 0.5, y от 0 до 1. Вершина = позиция + нормаль. */
    static float[] cubeData() {
        float[][] n = {{0, 0, 1}, {0, 0, -1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
        float[][][] f = {
            {{-.5f, 0, .5f}, {.5f, 0, .5f}, {.5f, 1, .5f}, {-.5f, 1, .5f}},
            {{.5f, 0, -.5f}, {-.5f, 0, -.5f}, {-.5f, 1, -.5f}, {.5f, 1, -.5f}},
            {{.5f, 0, .5f}, {.5f, 0, -.5f}, {.5f, 1, -.5f}, {.5f, 1, .5f}},
            {{-.5f, 0, -.5f}, {-.5f, 0, .5f}, {-.5f, 1, .5f}, {-.5f, 1, -.5f}},
            {{-.5f, 1, .5f}, {.5f, 1, .5f}, {.5f, 1, -.5f}, {-.5f, 1, -.5f}},
            {{-.5f, 0, -.5f}, {.5f, 0, -.5f}, {.5f, 0, .5f}, {-.5f, 0, .5f}},
        };
        int[] idx = {0, 1, 2, 0, 2, 3};
        float[] out = new float[36 * 6];
        int k = 0;
        for (int i = 0; i < 6; i++)
            for (int j : idx) {
                float[] c = f[i][j];
                out[k++] = c[0]; out[k++] = c[1]; out[k++] = c[2];
                out[k++] = n[i][0]; out[k++] = n[i][1]; out[k++] = n[i][2];
            }
        return out;
    }
}
