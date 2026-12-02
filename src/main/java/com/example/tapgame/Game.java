package com.example.tapgame;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/** Вся игровая логика без Android: карта, игроки, боты, стрельба. Её же использует сеть. */
public class Game {
    public static final float CELL = 2f, EYE = 1.6f, RADIUS = 0.35f, SPEED = 5f;

    public static class Player {
        public int id;
        public boolean bot, local, remote;
        public float x, z, yaw, pitch;               // yaw=0 смотрит на -Z, плюс = вправо
        public int hp = 100, weapon = 1, ammo = 30, skin, kills, deaths;
        public float cooldown, reloadT, respawnT, kick;
        public float mx, mz;                         // ввод: вправо, вперёд (-1..1)
        public boolean fire, reload;
        float stuckT, wanderT, wanderYaw, lastX, lastZ;
        public boolean alive() { return hp > 0; }
    }

    /** Ввод с экрана (пишет UI-поток, читает поток рендера). */
    public static class Input {
        public volatile float mx, mz;
        public volatile boolean fire, reload;
        public volatile int weapon = -1;
        private float dyaw, dpitch;
        public synchronized void look(float dy, float dp) { dyaw += dy; dpitch += dp; }
        public synchronized float[] takeLook() {
            float[] r = {dyaw, dpitch}; dyaw = 0; dpitch = 0; return r;
        }
    }

    public final int cols, rows;
    public final float[][] hgt;                       // высота блока в клетке [x][z]
    public final List<float[]> spawns = new ArrayList<>();
    public final List<Player> players = new CopyOnWriteArrayList<>();
    public final List<float[]> tracers = new CopyOnWriteArrayList<>(); // x1,y1,z1,x2,y2,z2,life
    public boolean client;                            // true = только показываем снимки с хоста
    public Player local;
    public int coinsEarned;
    int nextId = 1;
    float time;
    final Random rnd = new Random();

    public Game(String[] map) {
        rows = map.length;
        cols = map[0].length();
        hgt = new float[cols][rows];
        for (int j = 0; j < rows; j++)
            for (int i = 0; i < cols; i++) {
                char ch = map[j].charAt(i);
                if (ch == '#') hgt[i][j] = 3f;
                else if (ch == '=') hgt[i][j] = 1f;
                else if (ch == 'S') spawns.add(new float[]{(i + 0.5f) * CELL, (j + 0.5f) * CELL});
            }
    }

    public Player addPlayer(boolean bot, boolean remote, int skin) {
        Player p = new Player();
        p.id = nextId++;
        p.bot = bot; p.remote = remote; p.skin = skin;
        spawn(p);
        players.add(p);
        return p;
    }

    public Player byId(int id) {
        for (Player p : players) if (p.id == id) return p;
        return null;
    }

    public void setWeapon(Player p, int w) {
        p.weapon = Math.max(0, Math.min(w, Weapons.ALL.length - 1));
        p.ammo = Weapons.ALL[p.weapon].mag;
        p.reloadT = 0;
        p.cooldown = 0.25f;
    }

    public void spawn(Player p) {
        float[] best = spawns.get(0);
        float bd = -1;
        for (float[] s : spawns) {
            float d = 1e9f;
            for (Player q : players) if (q != p && q.alive()) d = Math.min(d, d2(s[0], s[1], q.x, q.z));
            d += rnd.nextFloat() * 6f;
            if (d > bd) { bd = d; best = s; }
        }
        p.x = best[0]; p.z = best[1];
        p.lastX = p.x; p.lastZ = p.z;
        p.hp = 100;
        p.ammo = Weapons.ALL[p.weapon].mag;
        p.reloadT = 0; p.cooldown = 0.5f;
        p.yaw = (float) Math.atan2(cols * CELL / 2f - p.x, -(rows * CELL / 2f - p.z));
        p.pitch = 0;
    }

    public float heightAt(float x, float z) {
        int i = (int) Math.floor(x / CELL), j = (int) Math.floor(z / CELL);
        if (i < 0 || j < 0 || i >= cols || j >= rows) return 99f;
        return hgt[i][j];
    }

    boolean blocked(float x, float z) {
        float r = RADIUS;
        return heightAt(x - r, z - r) > 0 || heightAt(x + r, z - r) > 0
            || heightAt(x - r, z + r) > 0 || heightAt(x + r, z + r) > 0;
    }

    public void update(float dt) {
        if (client) return;
        time += dt;
        for (Player p : players) {
            if (!p.alive()) {
                p.respawnT -= dt;
                if (p.respawnT <= 0) spawn(p);
                continue;
            }
            if (p.bot) think(p, dt);
            move(p, dt);
            weaponTick(p, dt);
        }
        for (float[] t : tracers) {
            t[6] -= dt;
            if (t[6] <= 0) tracers.remove(t);
        }
    }

    void move(Player p, float dt) {
        float fx = (float) Math.sin(p.yaw), fz = (float) -Math.cos(p.yaw);
        float vx = fx * p.mz + (-fz) * p.mx, vz = fz * p.mz + fx * p.mx;
        float len = (float) Math.sqrt(vx * vx + vz * vz);
        if (len > 1f) { vx /= len; vz /= len; }
        float nx = p.x + vx * SPEED * dt, nz = p.z + vz * SPEED * dt;
        if (!blocked(nx, p.z)) p.x = nx;
        if (!blocked(p.x, nz)) p.z = nz;
    }

    void weaponTick(Player p, float dt) {
        Weapons.W w = Weapons.ALL[p.weapon];
        if (p.cooldown > 0) p.cooldown -= dt;
        if (p.kick > 0) p.kick = Math.max(0f, p.kick - dt * 6f);
        if (p.reloadT > 0) {
            p.reloadT -= dt;
            if (p.reloadT <= 0) p.ammo = w.mag;
            return;
        }
        if ((p.reload || p.ammo <= 0) && p.ammo < w.mag) {
            p.reload = false;
            p.reloadT = w.reload;
            return;
        }
        p.reload = false;
        if (p.fire && p.cooldown <= 0 && p.ammo > 0) shoot(p, w);
    }

    void shoot(Player p, Weapons.W w) {
        p.ammo--;
        p.cooldown = w.rate;
        p.kick = 1f;
        float ox = p.x, oy = EYE, oz = p.z;
        for (int k = 0; k < w.pellets; k++) {
            float yaw = p.yaw + (rnd.nextFloat() - 0.5f) * 2f * w.spread;
            float pit = p.pitch + (rnd.nextFloat() - 0.5f) * 2f * w.spread;
            float cp = (float) Math.cos(pit);
            float dx = (float) Math.sin(yaw) * cp, dy = (float) Math.sin(pit), dz = (float) -Math.cos(yaw) * cp;
            float best = castWall(ox, oy, oz, dx, dy, dz, w.range);
            Player hit = null;
            boolean head = false;
            for (Player q : players) {
                if (q == p || !q.alive()) continue;
                float t = sphere(ox, oy, oz, dx, dy, dz, q.x, 1.55f, q.z, 0.25f);
                if (t >= 0 && t < best) { best = t; hit = q; head = true; }
                t = sphere(ox, oy, oz, dx, dy, dz, q.x, 1.0f, q.z, 0.45f);
                if (t >= 0 && t < best) { best = t; hit = q; head = false; }
                t = sphere(ox, oy, oz, dx, dy, dz, q.x, 0.4f, q.z, 0.4f);
                if (t >= 0 && t < best) { best = t; hit = q; head = false; }
            }
            tracers.add(new float[]{ox + dx * 0.6f, oy - 0.15f, oz + dz * 0.6f,
                                    ox + dx * best, oy + dy * best, oz + dz * best, 0.06f});
            if (hit != null) {
                hit.hp -= head ? w.dmg * 2 : w.dmg;
                if (hit.hp <= 0) {
                    hit.hp = 0; hit.deaths++; hit.respawnT = 3f; hit.fire = false;
                    p.kills++;
                    if (p.local) coinsEarned += 10;
                }
            }
        }
    }

    float castWall(float ox, float oy, float oz, float dx, float dy, float dz, float range) {
        for (float t = 0.2f; t < range; t += 0.1f) {
            float y = oy + dy * t;
            if (y < 0) return t;
            if (y < heightAt(ox + dx * t, oz + dz * t)) return t;
        }
        return range;
    }

    static float sphere(float ox, float oy, float oz, float dx, float dy, float dz,
                        float cx, float cy, float cz, float r) {
        float lx = cx - ox, ly = cy - oy, lz = cz - oz;
        float tca = lx * dx + ly * dy + lz * dz;
        if (tca < 0) return -1f;
        float d2 = lx * lx + ly * ly + lz * lz - tca * tca;
        if (d2 > r * r) return -1f;
        return tca - (float) Math.sqrt(r * r - d2);
    }

    // ---------- боты ----------
    void think(Player b, float dt) {
        Player t = null;
        float bd = 1e9f;
        for (Player q : players) {
            if (q == b || !q.alive()) continue;
            float d = d2(b.x, b.z, q.x, q.z);
            if (d < bd) { bd = d; t = q; }
        }
        b.fire = false; b.mx = 0; b.mz = 0;
        if (t == null) return;

        float moved = d2(b.x, b.z, b.lastX, b.lastZ);
        b.lastX = b.x; b.lastZ = b.z;

        float dx = t.x - b.x, dz = t.z - b.z, dist = (float) Math.sqrt(bd);
        float aim = (float) Math.atan2(dx, -dz);
        float dy = 1.15f - EYE, L = (float) Math.sqrt(dist * dist + dy * dy);
        boolean los = castWall(b.x, EYE, b.z, dx / L, dy / L, dz / L, L) >= L - 0.4f;

        b.mz = (dist > 9f || !los) ? 1f : (dist < 5f ? -0.6f : 0f);
        b.mx = (float) Math.sin(time * 1.3f + b.id * 2f) * 0.7f;

        if (b.mz != 0 && moved < (SPEED * dt * 0.3f) * (SPEED * dt * 0.3f)) b.stuckT += dt; else b.stuckT = 0;
        if (b.stuckT > 0.6f) {
            b.wanderT = 1f;
            b.wanderYaw = aim + (rnd.nextBoolean() ? 1 : -1) * (1.2f + rnd.nextFloat());
            b.stuckT = 0;
        }
        float want = aim;
        if (b.wanderT > 0) { b.wanderT -= dt; want = b.wanderYaw; b.mz = 1f; }

        float step = 3.2f * dt;
        b.yaw += Math.max(-step, Math.min(step, wrap(want - b.yaw)));
        b.pitch = (float) Math.atan2(1.15f - EYE, dist);
        if (los && dist < 40f && Math.abs(wrap(aim - b.yaw)) < 0.12f) b.fire = true;
    }

    static float wrap(float a) {
        while (a > Math.PI) a -= 2 * Math.PI;
        while (a < -Math.PI) a += 2 * Math.PI;
        return a;
    }

    static float d2(float ax, float az, float bx, float bz) {
        return (ax - bx) * (ax - bx) + (az - bz) * (az - bz);
    }

    // ---------- сеть: снимок состояния ----------
    public String snapshot() {
        StringBuilder sb = new StringBuilder("S");
        for (Player p : players) {
            sb.append(';').append(p.id).append(',').append(p.x).append(',').append(p.z).append(',')
              .append(p.yaw).append(',').append(p.pitch).append(',').append(p.hp).append(',')
              .append(p.weapon).append(',').append(p.skin).append(',').append(p.kills).append(',')
              .append(p.deaths).append(',').append(p.ammo).append(',').append(p.bot ? 1 : 0);
        }
        return sb.toString();
    }

    public void applySnapshot(String s, int myId) {
        String[] parts = s.split(";");
        for (int i = 1; i < parts.length; i++) {
            String[] f = parts[i].split(",");
            if (f.length < 12) continue;
            int id = Integer.parseInt(f[0]);
            Player p = byId(id);
            if (p == null) { p = new Player(); p.id = id; players.add(p); }
            p.x = Float.parseFloat(f[1]); p.z = Float.parseFloat(f[2]);
            if (id != myId) { p.yaw = Float.parseFloat(f[3]); p.pitch = Float.parseFloat(f[4]); }
            p.hp = Integer.parseInt(f[5]); p.weapon = Integer.parseInt(f[6]);
            p.skin = Integer.parseInt(f[7]); p.kills = Integer.parseInt(f[8]);
            p.deaths = Integer.parseInt(f[9]); p.ammo = Integer.parseInt(f[10]);
            p.bot = f[11].equals("1");
        }
    }
}
