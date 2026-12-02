package com.example.tapgame;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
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

    static final float[] FLOOR = {0.30f, 0.50f, 0.30f}, WALL = {0.55f, 0.57f, 0.62f},
        CRATE = {0.72f, 0.52f, 0.26f}, DARK = {0.15f, 0.15f, 0.18f}, SKINTONE = {0.9f, 0.72f, 0.58f},
        ALLY = {0.25f, 0.45f, 0.85f}, BOT = {0.80f, 0.25f, 0.25f}, YELLOW = {1f, 0.9f, 0.3f};

    final Game game;
    final Game.Input in;
    int prog, aPos, aNorm, uVP, uModel, uSize, uColor;
    FloatBuffer cube, lineBuf;
    final float[] lineData = new float[12];
    final float[] proj = new float[16], view = new float[16], vp = new float[16];
    final float[] m = new float[16], base = new float[16];
    long last;

    public Renderer(Game game, Game.Input in) {
        this.game = game;
        this.in = in;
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
        Matrix.perspectiveM(proj, 0, 70f, (float) w / Math.max(1, h), 0.05f, 120f);
    }

    @Override public void onDrawFrame(GL10 gl) {
        long now = System.nanoTime();
        float dt = last == 0 ? 0.016f : Math.min(0.05f, (now - last) / 1e9f);
        last = now;

        Game.Player me = game.local;
        float[] look = in.takeLook();
        me.yaw += look[0];
        me.pitch = Math.max(-1.4f, Math.min(1.4f, me.pitch + look[1]));
        me.mx = in.mx; me.mz = in.mz; me.fire = in.fire;
        if (in.reload) { me.reload = true; in.reload = false; }
        int w = in.weapon;
        if (w >= 0) { in.weapon = -1; game.setWeapon(me, w); }
        game.update(dt);

        GLES20.glClearColor(0.53f, 0.74f, 0.90f, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);

        float cp = (float) Math.cos(me.pitch);
        float dx = (float) Math.sin(me.yaw) * cp, dy = (float) Math.sin(me.pitch), dz = (float) -Math.cos(me.yaw) * cp;
        Matrix.setLookAtM(view, 0, me.x, Game.EYE, me.z, me.x + dx, Game.EYE + dy, me.z + dz, 0f, 1f, 0f);
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0);

        GLES20.glUseProgram(prog);
        bindCube();
        GLES20.glUniformMatrix4fv(uVP, 1, false, vp, 0);

        // пол
        float W = game.cols * Game.CELL, D = game.rows * Game.CELL;
        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, W / 2f, -0.05f, D / 2f);
        box(m, W, 0.05f, D, FLOOR);

        // стены и ящики
        for (int j = 0; j < game.rows; j++)
            for (int i = 0; i < game.cols; i++) {
                float h = game.hgt[i][j];
                if (h <= 0) continue;
                Matrix.setIdentityM(m, 0);
                Matrix.translateM(m, 0, (i + 0.5f) * Game.CELL, 0f, (j + 0.5f) * Game.CELL);
                box(m, Game.CELL, h, Game.CELL, h > 2f ? WALL : CRATE);
            }

        // другие игроки и боты
        for (Game.Player p : game.players) {
            if (p == me || !p.alive()) continue;
            Matrix.setIdentityM(base, 0);
            Matrix.translateM(base, 0, p.x, 0f, p.z);
            Matrix.rotateM(base, 0, (float) Math.toDegrees(-p.yaw), 0f, 1f, 0f);
            float[] body = p.bot ? BOT : ALLY;
            part(-0.13f, 0f, 0f, 0.20f, 0.80f, 0.25f, DARK);
            part(0.13f, 0f, 0f, 0.20f, 0.80f, 0.25f, DARK);
            part(0f, 0.8f, 0f, 0.60f, 0.70f, 0.30f, body);
            part(0f, 1.5f, 0f, 0.28f, 0.28f, 0.28f, SKINTONE);
            part(0.32f, 1.0f, -0.35f, 0.10f, 0.12f, 0.60f, Skins.color(p.skin));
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
        if (me.alive()) {
            GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT);
            bindCube();
            GLES20.glUniformMatrix4fv(uVP, 1, false, proj, 0);
            float kick = me.kick * 0.08f, down = me.reloadT > 0 ? 0.15f : 0f;
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, 0.22f, -0.30f - down, -0.55f + kick);
            box(m, 0.09f, 0.12f, 0.55f, Skins.color(me.skin));
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, 0.22f, -0.27f - down, -0.95f + kick);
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
