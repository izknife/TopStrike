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

    static final float[] FLOOR = {0.76f, 0.68f, 0.50f}, FLOOR_DM = {0.30f, 0.50f, 0.30f},
        WALL = {0.62f, 0.55f, 0.45f}, WALL_DM = {0.55f, 0.57f, 0.62f}, CRATE = {0.72f, 0.52f, 0.26f},
        DARK = {0.15f, 0.15f, 0.18f}, SKINTONE = {0.9f, 0.72f, 0.58f},
        TCOL = {0.85f, 0.60f, 0.25f}, CTCOL = {0.25f, 0.45f, 0.85f}, ALLY = {0.25f, 0.45f, 0.85f},
        BOT = {0.80f, 0.25f, 0.25f}, YELLOW = {1f, 0.9f, 0.3f}, RED = {0.9f, 0.1f, 0.1f},
        SITE_A = {1.0f, 0.55f, 0.15f}, SITE_B = {0.25f, 0.75f, 0.95f};

    final Game game;
    final Game.Input in;
    int prog, aPos, aNorm, uVP, uModel, uSize, uColor;
    FloatBuffer cube, lineBuf;
    final float[] lineData = new float[12];
    final float[] proj = new float[16], view = new float[16], vp = new float[16];
    final float[] m = new float[16], base = new float[16];
    final List<float[]> walls = new ArrayList<>(), decals = new ArrayList<>();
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
                    walls.add(new float[]{i * Game.CELL, j * Game.CELL, (k - i + 1) * Game.CELL, h});
                    i = k + 1;
                } else {
                    int zn = game.zone[i][j];
                    if (zn > 0) {
                        int k = i;
                        while (k + 1 < game.cols && game.zone[k + 1][j] == zn) k++;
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
        Matrix.setLookAtM(view, 0, cam.x, Game.EYE, cam.z, cam.x + dx, Game.EYE + dy, cam.z + dz, 0f, 1f, 0f);
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0);

        GLES20.glUseProgram(prog);
        bindCube();
        GLES20.glUniformMatrix4fv(uVP, 1, false, vp, 0);

        // пол
        float W = game.cols * Game.CELL, D = game.rows * Game.CELL;
        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, W / 2f, -0.05f, D / 2f);
        box(m, W, 0.05f, D, game.defuse ? FLOOR : FLOOR_DM);

        // зоны закладки бомбы
        for (float[] d : decals) {
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, d[0] + d[2] / 2f, 0f, d[1] + Game.CELL / 2f);
            box(m, d[2], 0.03f, Game.CELL, d[3] == 1f ? SITE_A : SITE_B);
        }

        // стены и ящики
        for (float[] b : walls) {
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, b[0] + b[2] / 2f, 0f, b[1] + Game.CELL / 2f);
            box(m, b[2], b[3], Game.CELL, b[3] > 2f ? (game.defuse ? WALL : WALL_DM) : CRATE);
        }

        // бомба на земле
        if (game.bombState == 1 || game.bombState == 2) {
            boolean blink = game.bombState == 2 && (now / 250000000L) % 2 == 0;
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, game.bombX, 0.03f, game.bombZ);
            box(m, 0.5f, 0.25f, 0.35f, blink ? YELLOW : RED);
        }

        // другие игроки и боты
        for (Game.Player p : game.players) {
            if (p == cam || !p.alive()) continue;
            Matrix.setIdentityM(base, 0);
            Matrix.translateM(base, 0, p.x, 0f, p.z);
            Matrix.rotateM(base, 0, (float) Math.toDegrees(-p.yaw), 0f, 1f, 0f);
            float[] body = p.team == Game.T ? TCOL : p.team == Game.CT ? CTCOL : (p.bot ? BOT : ALLY);
            Weapons.W pw = Weapons.ALL[Math.max(0, Math.min(p.weapon, Weapons.ALL.length - 1))];
            part(-0.13f, 0f, 0f, 0.20f, 0.80f, 0.25f, DARK);
            part(0.13f, 0f, 0f, 0.20f, 0.80f, 0.25f, DARK);
            part(0f, 0.8f, 0f, 0.60f, 0.70f, 0.30f, body);
            part(0f, 1.5f, 0f, 0.28f, 0.28f, 0.28f, SKINTONE);
            part(0.32f, 1.0f, -0.15f - pw.len / 2f, 0.10f, 0.12f, pw.len, Skins.color(p.skin));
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

        // оружие от первого лица (поверх всего)
        if (self && me.alive() && !me.scoped) {
            Weapons.W cw = Weapons.ALL[me.weapon];
            GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT);
            bindCube();
            GLES20.glUniformMatrix4fv(uVP, 1, false, proj, 0);
            float kick = me.kick * 0.08f, down = me.reloadT > 0 ? 0.15f : 0f;
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, 0.22f, -0.30f - down, -0.30f - cw.len / 2f + kick);
            box(m, 0.09f, 0.12f, cw.len, Skins.color(me.skin));
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, 0.22f, -0.27f - down, -0.30f - cw.len - 0.15f + kick);
            box(m, 0.04f, 0.04f, 0.30f, DARK);
        }
    }

    void part(float x, float y, float z, float sx, float sy, float sz, float[] c) {
        System.arraycopy(base, 0, m, 0, 16);
        Matrix.translateM(m, 0, x, y, z);
        box(m, sx, sy, sz, c);
    }

    void box(float[] model, float sx, float sy, float sz, float[] c) {
        GLES20.glUniformMatrix4fv(uModel, 1, false, model, 0);
        GLES20.glUniform3f(uSize, sx, sy, sz);
        GLES20.glUniform4f(uColor, c[0], c[1], c[2], 1f);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 36);
    }

    void bindCube() { bind(cube); }
    void bindLine() { bind(lineBuf); }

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
