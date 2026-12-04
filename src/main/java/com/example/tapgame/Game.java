package com.example.tapgame;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Вся игровая логика без Android.
 * Режим «закладка бомбы» (карта со спавнами T/C и зонами A/B): раунды, закупка, бомба, боты с маршрутами.
 * Режим «бой насмерть» (карта со спавнами S): как раньше.
 */
public class Game {
    public static final float CELL = 2f, EYE = 1.6f, RADIUS = 0.35f, SPEED = 5f, STEP = 0.45f;
    public static final int T = 0, CT = 1;                       // команды
    public static final int FREEZE = 0, LIVE = 1, END = 2, OVER = 3;
    public static final float FREEZE_T = 5f, ROUND_T = 100f, PLANT_T = 3.2f, BOMB_T = 40f, BUY_LIVE = 15f;
    public static final int WIN_ROUNDS = 4, MAX_MONEY = 9000, START_MONEY = 800;
    public static final String[] BANNERS = {"", "Бомба заложена", "Бомба обезврежена", "Бомба взорвалась",
        "Террористы уничтожены", "Спецназ уничтожен", "Время вышло", "Смена сторон",
        "Матч выиграл спецназ", "Матч выиграли террористы"};
    static final String[] BUY_MSG = {"Куплено", "Не хватает денег", "Сейчас нельзя купить", "Уже есть"};
    static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1}, DZ = {0, 0, 1, -1, 1, -1, 1, -1};

    public static class Player {
        public int id, team = -1;
        public boolean bot, local, remote;
        public float x, y, z, yaw, pitch;            // y = высота ног над землёй; yaw=0 смотрит на -Z, плюс = вправо
        public int hp = 100, weapon = 0, ammo = 15, skin, kills, deaths;
        public int armor, money = START_MONEY, primary = -1, secondary = 0;
        public boolean kit, scoped, use, fire, reload;
        public float cooldown, reloadT, respawnT, kick, recoil, punch, useT, hurtT;
        public float mx, mz;                         // ввод: вправо, вперёд (-1..1)
        public final int[] stash = new int[Weapons.ALL.length];
        float stuckT, wanderT, wanderYaw, lastX, lastZ, reactT, delayT;   // для ботов
        int targetId = -1, site, holdI, holdJ;
        Player() { for (int i = 0; i < stash.length; i++) stash[i] = Weapons.ALL[i].mag; }
        public boolean alive() { return hp > 0; }
    }

    /** Ввод с экрана (пишет UI-поток, читает поток рендера). */
    public static class Input {
        public volatile float mx, mz;
        public volatile boolean fire, reload, use, scope;
        public volatile int weapon = -1;
        private float dyaw, dpitch;
        public synchronized void look(float dy, float dp) { dyaw += dy; dpitch += dp; }
        public synchronized float[] takeLook() {
            float[] r = {dyaw, dpitch}; dyaw = 0; dpitch = 0; return r;
        }
    }

    public final int cols, rows;
    public final float[][] hgt;                       // высота сплошного блока (стена, ящик) в клетке [x][z]
    public final float[][] floor;                     // высота пола (площадки) или низа пандуса
    public final int[][] ramp;                        // 0 нет, 1 вверх на север (-z), 2 на восток, 3 на юг, 4 на запад
    final float[][] cfloor;                           // высота пола в центре клетки
    public final int[][] zone;                        // 0 нет, 1 = A, 2 = B
    public final List<float[]> spawns = new ArrayList<>(), spT = new ArrayList<>(), spCT = new ArrayList<>();
    public final List<List<int[]>> zoneCells = new ArrayList<>();
    public final float[][] siteC = new float[3][2];   // центры зон A и B
    final int[][] siteCell = new int[3][2];
    public final List<Player> players = new CopyOnWriteArrayList<>();
    public final List<float[]> tracers = new CopyOnWriteArrayList<>(); // x1,y1,z1,x2,y2,z2,life
    final ConcurrentLinkedQueue<int[]> buyQueue = new ConcurrentLinkedQueue<>();
    final Map<Integer, int[][]> flows = new HashMap<>();
    public final boolean defuse;
    public boolean client;                            // true = только показываем снимки с хоста
    public Player local;
    public int coinsEarned;
    public volatile String notice;

    // состояние матча
    public int state = FREEZE, round, winnerTeam = -1, banner;
    public float stateT, liveT, bannerT;
    public final int[] score = new int[2], lossStreak = new int[2];
    public int bombState, bombSite, carrierId = -1;   // 0 у игрока, 1 брошена, 2 заложена, 3 обезврежена, 4 взорвалась
    public float bombX, bombZ, bombT;
    boolean planted;
    int planSite = 1;
    final int[] alertSite = new int[2];               // где команда заметила врага
    final float[] alertT = new float[2];
    int nextId = 1;
    float time;
    final Random rnd = new Random();

    public Game(String[] map) {
        rows = map.length;
        cols = map[0].length();
        hgt = new float[cols][rows];
        floor = new float[cols][rows];
        ramp = new int[cols][rows];
        cfloor = new float[cols][rows];
        zone = new int[cols][rows];
        for (int i = 0; i < 3; i++) zoneCells.add(new ArrayList<int[]>());
        for (int j = 0; j < rows; j++)
            for (int i = 0; i < cols; i++) {
                char ch = map[j].charAt(i);
                float[] c = {(i + 0.5f) * CELL, (j + 0.5f) * CELL};
                if (ch == '#') hgt[i][j] = 3f;
                else if (ch == 'H') hgt[i][j] = 5f;
                else if (ch == 'K') hgt[i][j] = 2.4f;
                else if (ch == '=') hgt[i][j] = 1f;
                else if (ch == '1') floor[i][j] = 1f;
                else if (ch == '2') floor[i][j] = 2f;
                else if ("^>v<".indexOf(ch) >= 0) { ramp[i][j] = "^>v<".indexOf(ch) + 1; floor[i][j] = 0f; }
                else if ("nesw".indexOf(ch) >= 0) { ramp[i][j] = "nesw".indexOf(ch) + 1; floor[i][j] = 1f; }
                else if (ch == 'S') spawns.add(c);
                else if (ch == 'T') spT.add(c);
                else if (ch == 'C') spCT.add(c);
                else if (ch == 'A' || ch == 'B') {
                    int s = ch == 'A' ? 1 : 2;
                    zone[i][j] = s;
                    zoneCells.get(s).add(new int[]{i, j});
                }
            }
        for (int j = 0; j < rows; j++)
            for (int i = 0; i < cols; i++) cfloor[i][j] = floorAt((i + 0.5f) * CELL, (j + 0.5f) * CELL);
        defuse = !spT.isEmpty() && !spCT.isEmpty() && !zoneCells.get(1).isEmpty() && !zoneCells.get(2).isEmpty();
        for (int s = 1; s <= 2; s++) {
            List<int[]> zc = zoneCells.get(s);
            if (zc.isEmpty()) continue;
            float sx = 0, sz = 0;
            for (int[] c : zc) { sx += (c[0] + 0.5f) * CELL; sz += (c[1] + 0.5f) * CELL; }
            siteC[s][0] = sx / zc.size(); siteC[s][1] = sz / zc.size();
            int[] best = zc.get(0);
            float bd = 1e9f;
            for (int[] c : zc) {
                float d = d2((c[0] + 0.5f) * CELL, (c[1] + 0.5f) * CELL, siteC[s][0], siteC[s][1]);
                if (d < bd) { bd = d; best = c; }
            }
            siteCell[s][0] = best[0]; siteCell[s][1] = best[1];
        }
    }

    // ---------- игроки ----------
    public Player addPlayer(boolean bot, boolean remote, int skin) { return addPlayer(bot, remote, skin, -1); }

    public Player addPlayer(boolean bot, boolean remote, int skin, int team) {
        Player p = new Player();
        p.id = nextId++;
        p.bot = bot; p.remote = remote; p.skin = skin; p.team = team;
        if (defuse) {
            if (team >= 0) {
                List<float[]> sp = team == T ? spT : spCT;
                float[] s = sp.get(p.id % sp.size());
                p.x = s[0]; p.z = s[1]; p.y = floorAt(p.x, p.z);
            }
        } else spawn(p);
        players.add(p);
        return p;
    }

    /** Новый живой игрок по сети: попадает в команду, где меньше людей, и заменяет там бота. */
    public Player joinHuman(int skin) {
        if (!defuse) return addPlayer(false, true, skin, -1);
        int[] humans = new int[2];
        for (Player q : players) if (q.team >= 0 && !q.bot) humans[q.team]++;
        int team = humans[T] <= humans[CT] ? T : CT;
        for (Player q : players) if (q.bot && q.team == team) { players.remove(q); break; }
        Player p = addPlayer(false, true, skin, team);
        if (state != FREEZE) p.hp = 0;               // до следующего раунда наблюдает
        return p;
    }

    public Player byId(int id) {
        for (Player p : players) if (p.id == id) return p;
        return null;
    }

    /** Режим «бой насмерть»: просто выдать оружие. */
    public void setWeapon(Player p, int w) {
        p.weapon = Math.max(0, Math.min(w, Weapons.ALL.length - 1));
        p.ammo = Weapons.ALL[p.weapon].mag;
        p.stash[p.weapon] = p.ammo;
        p.reloadT = 0; p.cooldown = 0.25f; p.scoped = false;
    }

    /** Режим «закладка бомбы»: переключиться между основным и пистолетом. */
    public void switchTo(Player p, int w) {
        if (w == p.weapon || (w != p.primary && w != p.secondary)) return;
        p.stash[p.weapon] = p.ammo;
        p.weapon = w;
        p.ammo = p.stash[w];
        p.reloadT = 0; p.cooldown = 0.4f; p.scoped = false;
    }

    public void spawn(Player p) {                    // бой насмерть
        float[] best = spawns.get(0);
        float bd = -1;
        for (float[] s : spawns) {
            float d = 1e9f;
            for (Player q : players) if (q != p && q.alive()) d = Math.min(d, d2(s[0], s[1], q.x, q.z));
            d += rnd.nextFloat() * 6f;
            if (d > bd) { bd = d; best = s; }
        }
        p.x = best[0]; p.z = best[1]; p.y = floorAt(p.x, p.z);
        p.lastX = p.x; p.lastZ = p.z;
        p.hp = 100;
        p.ammo = Weapons.ALL[p.weapon].mag;
        p.reloadT = 0; p.cooldown = 0.5f;
        p.yaw = (float) Math.atan2(cols * CELL / 2f - p.x, -(rows * CELL / 2f - p.z));
        p.pitch = 0;
    }

    // ---------- карта ----------
    public float heightAt(float x, float z) {
        int i = (int) Math.floor(x / CELL), j = (int) Math.floor(z / CELL);
        if (i < 0 || j < 0 || i >= cols || j >= rows) return 99f;
        return hgt[i][j];
    }

    /** Высота пола в точке: площадки и пандусы (плавно). */
    public float floorAt(float x, float z) {
        int i = (int) Math.floor(x / CELL), j = (int) Math.floor(z / CELL);
        if (i < 0 || j < 0 || i >= cols || j >= rows) return 0f;
        float f = floor[i][j];
        int r = ramp[i][j];
        if (r > 0) {
            float fx = x / CELL - i, fz = z / CELL - j;
            f += r == 1 ? 1f - fz : r == 2 ? fx : r == 3 ? fz : 1f - fx;
        }
        return f;
    }

    /** Верх всего, что есть в точке: блок или пол (для пуль). */
    public float topAt(float x, float z) {
        float h = heightAt(x, z);
        return h > 0 ? h : floorAt(x, z);
    }

    public int siteAt(float x, float z) {
        int i = (int) Math.floor(x / CELL), j = (int) Math.floor(z / CELL);
        if (i < 0 || j < 0 || i >= cols || j >= rows) return 0;
        return zone[i][j];
    }

    boolean blocked(float x, float z, float y) {
        float r = RADIUS;
        if (heightAt(x - r, z - r) > 0 || heightAt(x + r, z - r) > 0
            || heightAt(x - r, z + r) > 0 || heightAt(x + r, z + r) > 0) return true;
        float lim = y + STEP;                           // слишком высокий уступ не пускает
        return floorAt(x - r, z - r) > lim || floorAt(x + r, z - r) > lim
            || floorAt(x - r, z + r) > lim || floorAt(x + r, z + r) > lim;
    }

    int ci(float x) { return Math.max(0, Math.min(cols - 1, (int) Math.floor(x / CELL))); }
    int cj(float z) { return Math.max(0, Math.min(rows - 1, (int) Math.floor(z / CELL))); }

    // ---------- матч и раунды ----------
    public void startMatch() {
        score[0] = score[1] = 0;
        lossStreak[0] = lossStreak[1] = 0;
        round = 0;
        for (Player p : players) { p.money = START_MONEY; p.kills = 0; p.deaths = 0; }
        startRound(true);
    }

    void startRound(boolean reset) {
        state = FREEZE; stateT = FREEZE_T; liveT = 0;
        bombState = 0; planted = false; winnerTeam = -1; banner = 0; bannerT = 0;
        planSite = 1 + rnd.nextInt(2);
        alertT[0] = alertT[1] = 0;
        int[] k = new int[2];
        List<Player> ts = new ArrayList<>();
        for (Player p : players) {
            if (p.team < 0) continue;
            if (reset || !p.alive()) { p.primary = -1; p.secondary = 0; p.armor = 0; p.kit = false; }
            p.hp = 100;
            for (int w = 0; w < p.stash.length; w++) p.stash[w] = Weapons.ALL[w].mag;
            p.weapon = p.primary >= 0 ? p.primary : p.secondary;
            p.ammo = p.stash[p.weapon];
            List<float[]> sp = p.team == T ? spT : spCT;
            float[] s = sp.get(k[p.team]++ % sp.size());
            p.x = s[0]; p.z = s[1]; p.y = floorAt(p.x, p.z); p.lastX = p.x; p.lastZ = p.z;
            p.yaw = (float) Math.atan2(cols * CELL / 2f - p.x, -(rows * CELL / 2f - p.z));
            p.pitch = 0;
            p.mx = 0; p.mz = 0; p.use = false; p.useT = 0; p.fire = false; p.reload = false;
            p.reloadT = 0; p.cooldown = 0.5f; p.recoil = 0; p.punch = 0; p.scoped = false;
            p.kick = 0; p.hurtT = 0; p.targetId = -1;
            if (p.team == T) ts.add(p);
        }
        carrierId = ts.isEmpty() ? -1 : ts.get(rnd.nextInt(ts.size())).id;
        int ctIdx = 0;
        for (Player p : players) {
            if (!p.bot || p.team < 0) continue;
            p.site = p.team == T ? planSite : 1 + (ctIdx++ % 2);
            List<int[]> zc = zoneCells.get(p.site);
            int[] c = zc.get(rnd.nextInt(zc.size()));
            p.holdI = c[0]; p.holdJ = c[1];
            p.delayT = p.team == T ? rnd.nextFloat() * 4.5f : 0f;   // террористы выходят не одновременно
            botBuy(p);
        }
    }

    void setBanner(int id, float t) { banner = id; bannerT = t; }

    void endRound(int win, int bannerId) {
        if (state != LIVE) return;
        state = END; stateT = 4f; winnerTeam = win;
        setBanner(bannerId, 4f);
        score[win]++; round++;
        int lose = 1 - win;
        lossStreak[win] = 0;
        lossStreak[lose]++;
        for (Player p : players) {
            if (p.team < 0) continue;
            int bonus = 3250;
            if (p.team != win) {
                bonus = 1400 + 500 * (Math.min(lossStreak[p.team], 5) - 1);
                if (p.team == T && planted) bonus += 800;
            }
            p.money = Math.min(MAX_MONEY, p.money + bonus);
        }
        if (local != null && local.team == win) coinsEarned += 30;
    }

    void nextRound() {
        if (score[T] >= WIN_ROUNDS || score[CT] >= WIN_ROUNDS) {
            state = OVER; stateT = 8f;
            setBanner(score[T] >= WIN_ROUNDS ? 9 : 8, 8f);
        } else if (round == 3) {
            swapSides();
            startRound(true);
            setBanner(7, 3f);
        } else startRound(false);
    }

    void swapSides() {
        for (Player p : players) if (p.team >= 0) { p.team = 1 - p.team; p.money = START_MONEY; }
        int t = score[0]; score[0] = score[1]; score[1] = t;
        lossStreak[0] = lossStreak[1] = 0;
    }

    void roundTick(float dt) {
        switch (state) {
            case FREEZE:
                stateT -= dt;
                if (stateT <= 0) { state = LIVE; stateT = ROUND_T; liveT = 0; }
                break;
            case LIVE:
                liveT += dt;
                alertT[0] -= dt; alertT[1] -= dt;
                if (bombState == 2) {
                    bombT -= dt;
                    if (bombT <= 0) { bombState = 4; endRound(T, 3); }
                } else {
                    stateT -= dt;
                    if (stateT <= 0) endRound(CT, 6);
                }
                break;
            case END:
                stateT -= dt;
                if (stateT <= 0) nextRound();
                break;
            default:
                stateT -= dt;
                if (stateT <= 0) startMatch();
        }
    }

    void checkWin() {
        int at = 0, ac = 0;
        for (Player p : players) if (p.alive()) { if (p.team == T) at++; else if (p.team == CT) ac++; }
        if (ac == 0) endRound(T, 5);
        else if (at == 0 && bombState != 2) endRound(CT, 4);
    }

    // ---------- закупка ----------
    public boolean canBuy(Player p) {
        return defuse && p.team >= 0 && p.alive()
            && (state == FREEZE || (state == LIVE && liveT < BUY_LIVE && bombState != 2));
    }

    public void requestBuy(Player p, int item) { buyQueue.add(new int[]{p.id, item}); }

    /** 0 куплено, 1 не хватает денег, 2 нельзя, 3 уже есть. */
    int buy(Player p, int id) {
        if (!canBuy(p)) return 2;
        if (id == Weapons.ARMOR) {
            if (p.armor >= 100) return 3;
            if (p.money < Weapons.ARMOR_PRICE) return 1;
            p.money -= Weapons.ARMOR_PRICE; p.armor = 100; return 0;
        }
        if (id == Weapons.KIT) {
            if (p.team != CT) return 2;
            if (p.kit) return 3;
            if (p.money < Weapons.KIT_PRICE) return 1;
            p.money -= Weapons.KIT_PRICE; p.kit = true; return 0;
        }
        if (id < 0 || id >= Weapons.ALL.length) return 2;
        Weapons.W w = Weapons.ALL[id];
        if (w.team >= 0 && w.team != p.team) return 2;
        if (p.primary == id || p.secondary == id) return 3;
        if (p.money < w.price) return 1;
        p.money -= w.price;
        p.stash[p.weapon] = p.ammo;
        if (w.slot == 0) p.primary = id; else p.secondary = id;
        p.stash[id] = w.mag;
        p.weapon = id; p.ammo = w.mag; p.reloadT = 0; p.cooldown = 0.4f; p.scoped = false;
        return 0;
    }

    void botBuy(Player b) {
        int rifle = b.team == T ? 4 : 5;
        if (b.primary < 0) {
            if (b.money >= Weapons.ALL[rifle].price) buy(b, rifle);
            else if (b.money >= 1850 && rnd.nextInt(3) > 0) buy(b, 2);
            else if (b.money >= 1500 && rnd.nextInt(4) == 0) buy(b, 3);
        }
        if (b.primary >= 0 && b.armor == 0) buy(b, Weapons.ARMOR);
        if (b.team == CT && !b.kit && b.money >= 1000) buy(b, Weapons.KIT);
        if (b.primary < 0 && b.secondary == 0 && b.money >= 1400 && rnd.nextBoolean()) buy(b, 1);
    }

    // ---------- бомба ----------
    /** Подсказка для кнопки действия или null. */
    public String useHint(Player p) {
        if (!defuse || !p.alive() || state != LIVE) return null;
        if (p.team == T && carrierId == p.id && bombState == 0 && siteAt(p.x, p.z) > 0) return "Заложить";
        if (p.team == CT && bombState == 2 && d2(p.x, p.z, bombX, bombZ) < 1.8f * 1.8f) return "Разминировать";
        return null;
    }

    void useTick(Player p, float dt) {
        boolean still = Math.abs(p.mx) < 0.1f && Math.abs(p.mz) < 0.1f;
        if (state != LIVE || !p.use || !still || useHint(p) == null) { p.useT = 0; return; }
        p.useT += dt;
        if (p.team == T) {
            if (p.useT >= PLANT_T) {
                bombState = 2; bombX = p.x; bombZ = p.z; bombT = BOMB_T;
                bombSite = siteAt(p.x, p.z); carrierId = -1; planted = true;
                p.money = Math.min(MAX_MONEY, p.money + 300);
                setBanner(1, 3f);
                p.useT = 0;
            }
        } else if (p.useT >= (p.kit ? 5f : 10f)) {
            bombState = 3;
            p.money = Math.min(MAX_MONEY, p.money + 300);
            endRound(CT, 2);
            p.useT = 0;
        }
    }

    void pickupBomb(Player p) {
        if (bombState == 1 && p.team == T && d2(p.x, p.z, bombX, bombZ) < 1.4f * 1.4f) {
            bombState = 0; carrierId = p.id;
        }
    }

    // ---------- обновление ----------
    public void update(float dt) {
        if (client) return;
        int[] q;
        while ((q = buyQueue.poll()) != null) {
            Player p = byId(q[0]);
            if (p == null) continue;
            int r = buy(p, q[1]);
            if (p.local) notice = BUY_MSG[r];
        }
        time += dt;
        if (bannerT > 0) { bannerT -= dt; if (bannerT <= 0) banner = 0; }
        if (defuse) roundTick(dt);
        for (Player p : players) {
            if (defuse && p.team < 0) continue;
            if (!p.alive()) {
                if (!defuse) {
                    p.respawnT -= dt;
                    if (p.respawnT <= 0) spawn(p);
                }
                continue;
            }
            if (p.hurtT > 0) p.hurtT -= dt;
            if (defuse && state == FREEZE) { p.mx = 0; p.mz = 0; p.fire = false; }
            if (p.bot) { if (defuse) thinkTac(p, dt); else think(p, dt); }
            move(p, dt);
            if (defuse) { useTick(p, dt); pickupBomb(p); }
            weaponTick(p, dt);
        }
        if (defuse && state == LIVE) checkWin();
        for (float[] t : tracers) {
            t[6] -= dt;
            if (t[6] <= 0) tracers.remove(t);
        }
    }

    void move(Player p, float dt) {
        float sp = SPEED * Weapons.ALL[p.weapon].speed * (p.scoped ? 0.5f : 1f);
        float fx = (float) Math.sin(p.yaw), fz = (float) -Math.cos(p.yaw);
        float vx = fx * p.mz + (-fz) * p.mx, vz = fz * p.mz + fx * p.mx;
        float len = (float) Math.sqrt(vx * vx + vz * vz);
        if (len > 1f) { vx /= len; vz /= len; }
        float nx = p.x + vx * sp * dt, nz = p.z + vz * sp * dt;
        if (!blocked(nx, p.z, p.y)) p.x = nx;
        if (!blocked(p.x, nz, p.y)) p.z = nz;
        float fy = floorAt(p.x, p.z);                   // идём вверх плавно, спрыгиваем быстро
        if (fy >= p.y) p.y = Math.min(fy, p.y + 8f * dt);
        else p.y = Math.max(fy, p.y - 14f * dt);
    }

    void weaponTick(Player p, float dt) {
        Weapons.W w = Weapons.ALL[p.weapon];
        if (p.cooldown > 0) p.cooldown -= dt;
        if (p.kick > 0) p.kick = Math.max(0f, p.kick - dt * 6f);
        p.recoil = Math.max(0f, p.recoil - dt * 4f);
        p.punch = Math.max(0f, p.punch - dt * 0.30f);
        if (p.reloadT > 0) {
            p.reloadT -= dt;
            if (p.reloadT <= 0) { p.ammo = w.mag; p.stash[p.weapon] = w.mag; }
            return;
        }
        if ((p.reload || p.ammo <= 0) && p.ammo < w.mag) {
            p.reload = false;
            p.reloadT = w.reload;
            p.scoped = false;
            return;
        }
        p.reload = false;
        if (p.fire && p.cooldown <= 0 && p.ammo > 0) shoot(p, w);
    }

    void shoot(Player p, Weapons.W w) {
        p.ammo--;
        p.cooldown = w.rate;
        p.kick = 1f;
        float sf = Math.min(1f, (float) Math.sqrt(p.mx * p.mx + p.mz * p.mz));
        float sp = w.spread + w.move * sf + w.bloom * Math.min(p.recoil, 8f);
        if (w.scope && !p.scoped) sp = 0.10f + w.move * sf;      // снайперка без прицела мажет
        if (p.bot) sp += 0.004f;
        float ox = p.x, oy = p.y + EYE, oz = p.z;
        for (int k = 0; k < w.pellets; k++) {
            float yaw = p.yaw + (rnd.nextFloat() - 0.5f) * 2f * sp;
            float pit = p.pitch + p.punch + (rnd.nextFloat() - 0.5f) * 2f * sp;
            float cp = (float) Math.cos(pit);
            float dx = (float) Math.sin(yaw) * cp, dy = (float) Math.sin(pit), dz = (float) -Math.cos(yaw) * cp;
            float best = castWall(ox, oy, oz, dx, dy, dz, w.range);
            Player hit = null;
            boolean head = false;
            for (Player q : players) {
                if (q == p || !q.alive() || (p.team >= 0 && q.team == p.team)) continue;
                float t = sphere(ox, oy, oz, dx, dy, dz, q.x, q.y + 1.55f, q.z, 0.25f);
                if (t >= 0 && t < best) { best = t; hit = q; head = true; }
                t = sphere(ox, oy, oz, dx, dy, dz, q.x, q.y + 1.0f, q.z, 0.45f);
                if (t >= 0 && t < best) { best = t; hit = q; head = false; }
                t = sphere(ox, oy, oz, dx, dy, dz, q.x, q.y + 0.4f, q.z, 0.4f);
                if (t >= 0 && t < best) { best = t; hit = q; head = false; }
            }
            tracers.add(new float[]{ox + dx * 0.6f, oy - 0.15f, oz + dz * 0.6f,
                                    ox + dx * best, oy + dy * best, oz + dz * best, 0.06f});
            if (hit != null) {
                float d = w.dmg * (head ? w.head : 1f);
                if (hit.armor > 0) { hit.armor = Math.max(0, hit.armor - Math.round(d * 0.25f)); d *= 0.5f; }
                hit.hp -= Math.max(1, Math.round(d));
                hit.hurtT = 1.5f;
                if (hit.hp <= 0) kill(hit, p, w);
            }
        }
        p.recoil = Math.min(p.recoil + 1f, 10f);
        p.punch = Math.min(p.punch + w.punch * (p.bot ? 0.5f : 1f), 0.16f);
    }

    void kill(Player v, Player k, Weapons.W w) {
        v.hp = 0; v.deaths++; v.respawnT = 3f;
        v.fire = false; v.use = false; v.useT = 0; v.scoped = false;
        k.kills++;
        if (defuse) k.money = Math.min(MAX_MONEY, k.money + w.reward);
        if (k.local) coinsEarned += 10;
        if (defuse && carrierId == v.id) { bombState = 1; bombX = v.x; bombZ = v.z; carrierId = -1; }
    }

    public float castWall(float ox, float oy, float oz, float dx, float dy, float dz, float range) {
        for (float t = 0.2f; t < range; t += 0.1f) {
            float y = oy + dy * t;
            if (y < 0) return t;
            if (y < topAt(ox + dx * t, oz + dz * t)) return t;
        }
        return range;
    }

    /** Есть ли прямая видимость от a к b (без учёта поля зрения). */
    public boolean canSee(Player a, Player b) {
        float dx = b.x - a.x, dz = b.z - a.z, dist = (float) Math.sqrt(dx * dx + dz * dz);
        if (dist < 0.05f) return true;
        float dy = (b.y + 1.15f) - (a.y + EYE), L = (float) Math.sqrt(dist * dist + dy * dy);
        return castWall(a.x, a.y + EYE, a.z, dx / L, dy / L, dz / L, L) >= L - 0.4f;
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

    // ---------- боты: бой насмерть ----------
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
        boolean los = canSee(b, t);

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
        b.pitch = (float) Math.atan2((t.y + 1.15f) - (b.y + EYE), dist);
        if (los && dist < 40f && Math.abs(wrap(aim - b.yaw)) < 0.12f) b.fire = true;
    }

    // ---------- боты: закладка бомбы ----------
    int[][] flow(int gi, int gj) {
        Integer key = gi * 1000 + gj;
        int[][] f = flows.get(key);
        if (f != null) return f;
        f = new int[cols][rows];
        for (int[] row : f) Arrays.fill(row, 9999);
        ArrayDeque<int[]> q = new ArrayDeque<>();
        f[gi][gj] = 0;
        q.add(new int[]{gi, gj});
        while (!q.isEmpty()) {
            int[] c = q.poll();
            for (int d = 0; d < 8; d++) {
                int ni = c[0] + DX[d], nj = c[1] + DZ[d];
                if (!free(ni, nj) || f[ni][nj] != 9999) continue;
                if (cfloor[c[0]][c[1]] - cfloor[ni][nj] > 0.6f) continue;      // из ni в c не подняться
                if (d >= 4 && !(free(c[0] + DX[d], c[1]) && free(c[0], c[1] + DZ[d]))) continue;
                f[ni][nj] = f[c[0]][c[1]] + 1;
                q.add(new int[]{ni, nj});
            }
        }
        flows.put(key, f);
        return f;
    }

    boolean free(int i, int j) { return i >= 0 && j >= 0 && i < cols && j < rows && hgt[i][j] <= 0; }

    int[] nextCell(int ci, int cj, int gi, int gj) {
        int[][] f = flow(gi, gj);
        int best = f[ci][cj], bi = -1, bj = -1;
        if (best == 0) return null;
        for (int d = 0; d < 8; d++) {
            int ni = ci + DX[d], nj = cj + DZ[d];
            if (!free(ni, nj)) continue;
            if (cfloor[ni][nj] - cfloor[ci][cj] > 0.6f) continue;
            if (d >= 4 && !(free(ci + DX[d], cj) && free(ci, cj + DZ[d]))) continue;
            if (f[ni][nj] < best) { best = f[ni][nj]; bi = ni; bj = nj; }
        }
        return bi < 0 ? null : new int[]{bi, bj};
    }

    /** Двигает бота к клетке по кратчайшему пути. true = пришёл. */
    boolean moveToCell(Player b, int gi, int gj, float dt) {
        int[] n = nextCell(ci(b.x), cj(b.z), gi, gj);
        float tx = ((n == null ? gi : n[0]) + 0.5f) * CELL, tz = ((n == null ? gj : n[1]) + 0.5f) * CELL;
        float dx = tx - b.x, dz = tz - b.z, L = (float) Math.sqrt(dx * dx + dz * dz);
        if (n == null && L < 0.5f) return true;
        if (L < 0.05f) return false;
        float fx = (float) Math.sin(b.yaw), fz = (float) -Math.cos(b.yaw);
        b.mz = (dx * fx + dz * fz) / L;
        b.mx = (-dx * fz + dz * fx) / L;
        float want = (float) Math.atan2(dx, -dz);
        b.yaw += Math.max(-4f * dt, Math.min(4f * dt, wrap(want - b.yaw)));
        b.pitch = 0;
        return false;
    }

    Player nearestBot(int team, float x, float z) {
        Player best = null;
        float bd = 1e9f;
        for (Player p : players) {
            if (!p.bot || p.team != team || !p.alive()) continue;
            float d = d2(p.x, p.z, x, z);
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    void thinkTac(Player b, float dt) {
        b.fire = false; b.mx = 0; b.mz = 0; b.use = false; b.scoped = false;
        if (state != LIVE) return;

        Player e = null;
        float ed = 1e9f;
        for (Player q : players) {
            if (q.team == b.team || q.team < 0 || !q.alive()) continue;
            float d = d2(b.x, b.z, q.x, q.z);
            if (d >= ed || d > 55f * 55f) continue;
            float fov = b.hurtT > 0 ? 4f : 1.25f;
            if (Math.abs(wrap((float) Math.atan2(q.x - b.x, -(q.z - b.z)) - b.yaw)) > fov) continue;
            if (!canSee(b, q)) continue;
            e = q; ed = d;
        }
        if (e != null) {                              // бой: стоим, целимся, стреляем
            float dist = (float) Math.sqrt(ed);
            float aim = (float) Math.atan2(e.x - b.x, -(e.z - b.z));
            if (b.targetId != e.id) { b.targetId = e.id; b.reactT = 0.30f + rnd.nextFloat() * 0.25f; }
            b.reactT -= dt;
            alertSite[b.team] = d2(e.x, e.z, siteC[1][0], siteC[1][1]) < d2(e.x, e.z, siteC[2][0], siteC[2][1]) ? 1 : 2;
            alertT[b.team] = 10f;
            b.yaw += Math.max(-7f * dt, Math.min(7f * dt, wrap(aim - b.yaw)));
            b.pitch = (float) Math.atan2((e.y + 1.2f) - (b.y + EYE), dist);
            b.mx = b.reactT > 0 ? (float) Math.sin(time * 3f + b.id) * 0.6f : 0f;
            if (b.reactT <= 0 && Math.abs(wrap(aim - b.yaw)) < 0.07f) b.fire = true;
            return;
        }
        b.targetId = -1;

        int gi = -1, gj = -1;
        boolean stand = false;
        if (b.team == T) {
            if (bombState == 2) { gi = b.holdI; gj = b.holdJ; }
            else if (b.id == carrierId) {
                if (siteAt(b.x, b.z) == planSite) { b.use = true; stand = true; }
                else { gi = siteCell[planSite][0]; gj = siteCell[planSite][1]; }
            } else if (bombState == 1 && nearestBot(T, bombX, bombZ) == b) { gi = ci(bombX); gj = cj(bombZ); }
            else { gi = b.holdI; gj = b.holdJ; }
        } else {
            if (bombState == 2) {
                float bd = d2(b.x, b.z, bombX, bombZ);
                if (nearestBot(CT, bombX, bombZ) == b) {
                    if (bd < 1.4f * 1.4f) { b.use = true; stand = true; }
                    else { gi = ci(bombX); gj = cj(bombZ); }
                } else if (bd > 36f) { gi = ci(bombX); gj = cj(bombZ); }
                else stand = true;
            } else {
                if (alertT[CT] > 0 && b.site != alertSite[CT]) {      // подмога туда, где заметили врага
                    b.site = alertSite[CT];
                    List<int[]> zc = zoneCells.get(b.site);
                    int[] c = zc.get(rnd.nextInt(zc.size()));
                    b.holdI = c[0]; b.holdJ = c[1];
                }
                gi = b.holdI; gj = b.holdJ;
            }
        }
        boolean moving = false;
        if (b.delayT > 0) { b.delayT -= dt; gi = -1; }
        if (!stand && gi >= 0) moving = !moveToCell(b, gi, gj, dt);
        if (!moving) {                                // стоим: смотрим в сторону врага
            List<float[]> foes = b.team == T ? spCT : spT;
            float fx = 0, fz = 0;
            for (float[] s : foes) { fx += s[0]; fz += s[1]; }
            fx /= foes.size(); fz /= foes.size();
            float want = (float) Math.atan2(fx - b.x, -(fz - b.z));
            b.yaw += Math.max(-1.5f * dt, Math.min(1.5f * dt, wrap(want - b.yaw)));
            b.pitch = 0;
        }
    }

    static float wrap(float a) {
        while (a > Math.PI) a -= 2 * Math.PI;
        while (a < -Math.PI) a += 2 * Math.PI;
        return a;
    }

    static float d2(float ax, float az, float bx, float bz) {
        return (ax - bx) * (ax - bx) + (az - bz) * (az - bz);
    }

    static float r2(float v) { return Math.round(v * 100f) / 100f; }

    // ---------- сеть: снимок состояния ----------
    public String snapshot() {
        StringBuilder sb = new StringBuilder("S");
        sb.append(";H,").append(state).append(',').append(r2(stateT)).append(',').append(score[0]).append(',')
          .append(score[1]).append(',').append(round).append(',').append(bombState).append(',')
          .append(r2(bombX)).append(',').append(r2(bombZ)).append(',').append(r2(bombT)).append(',')
          .append(bombSite).append(',').append(carrierId).append(',').append(winnerTeam).append(',')
          .append(banner).append(',').append(r2(liveT));
        for (Player p : players) {
            sb.append(';').append(p.id).append(',').append(r2(p.x)).append(',').append(r2(p.z)).append(',')
              .append(r2(p.yaw)).append(',').append(r2(p.pitch)).append(',').append(p.hp).append(',')
              .append(p.weapon).append(',').append(p.skin).append(',').append(p.kills).append(',')
              .append(p.deaths).append(',').append(p.ammo).append(',').append(p.bot ? 1 : 0).append(',')
              .append(p.team).append(',').append(p.armor).append(',').append(p.money).append(',')
              .append(p.kit ? 1 : 0).append(',').append(p.primary).append(',').append(p.secondary).append(',')
              .append(r2(p.useT));
        }
        return sb.toString();
    }

    public void applySnapshot(String s, int myId) {
        String[] parts = s.split(";");
        for (int i = 1; i < parts.length; i++) {
            String[] f = parts[i].split(",");
            if (f[0].equals("H")) {
                if (f.length < 15) continue;
                state = Integer.parseInt(f[1]); stateT = Float.parseFloat(f[2]);
                score[0] = Integer.parseInt(f[3]); score[1] = Integer.parseInt(f[4]);
                round = Integer.parseInt(f[5]); bombState = Integer.parseInt(f[6]);
                bombX = Float.parseFloat(f[7]); bombZ = Float.parseFloat(f[8]);
                bombT = Float.parseFloat(f[9]); bombSite = Integer.parseInt(f[10]);
                carrierId = Integer.parseInt(f[11]); winnerTeam = Integer.parseInt(f[12]);
                banner = Integer.parseInt(f[13]); liveT = Float.parseFloat(f[14]);
                continue;
            }
            if (f.length < 19) continue;
            int id = Integer.parseInt(f[0]);
            Player p = byId(id);
            if (p == null) { p = new Player(); p.id = id; players.add(p); }
            p.x = Float.parseFloat(f[1]); p.z = Float.parseFloat(f[2]); p.y = floorAt(p.x, p.z);
            if (id != myId) { p.yaw = Float.parseFloat(f[3]); p.pitch = Float.parseFloat(f[4]); }
            p.hp = Integer.parseInt(f[5]); p.weapon = Integer.parseInt(f[6]);
            p.skin = Integer.parseInt(f[7]); p.kills = Integer.parseInt(f[8]);
            p.deaths = Integer.parseInt(f[9]); p.ammo = Integer.parseInt(f[10]);
            p.bot = f[11].equals("1"); p.team = Integer.parseInt(f[12]);
            p.armor = Integer.parseInt(f[13]); p.money = Integer.parseInt(f[14]);
            p.kit = f[15].equals("1"); p.primary = Integer.parseInt(f[16]);
            p.secondary = Integer.parseInt(f[17]); p.useT = Float.parseFloat(f[18]);
        }
    }
}
