package com.example.tapgame;

import java.net.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Локальный мультиплеер по UDP (одна Wi-Fi сеть или точка доступа).
 * Хост считает всю игру, клиенты шлют ввод и получают снимки ~20 раз в секунду.
 */
public class Net {
    public static final int PORT = 7777;
    final Game game;
    final boolean isHost;
    final String ip;
    final int skin;
    volatile boolean running = true;
    public volatile String error;
    public volatile boolean joined;
    volatile int myId = -1;
    DatagramSocket socket;
    SocketAddress server;
    final Map<SocketAddress, Integer> clients = new ConcurrentHashMap<>();
    final Map<SocketAddress, Long> seen = new ConcurrentHashMap<>();
    final Map<SocketAddress, Integer> lastBuy = new ConcurrentHashMap<>();
    volatile int buySeq, buyItem = -1, buySend;

    Net(Game g, boolean host, String ip, int skin) {
        this.game = g; this.isHost = host; this.ip = ip; this.skin = skin;
        Thread t = new Thread(this::loop, "net");
        t.setDaemon(true);
        t.start();
    }

    public static Net host(Game g) { return new Net(g, true, null, 0); }
    public static Net join(Game g, String ip, int skin) { return new Net(g, false, ip, skin); }
    public void stop() { running = false; }

    /** Клиент просит купить предмет (повторяем пакет несколько раз, UDP может потерять). */
    public void requestBuy(int item) { buyItem = item; buySeq++; buySend = 4; }

    void loop() {
        try {
            if (isHost) socket = new DatagramSocket(PORT);
            else {
                socket = new DatagramSocket();
                server = new InetSocketAddress(InetAddress.getByName(ip), PORT);
            }
            socket.setSoTimeout(30);
            byte[] buf = new byte[8192];
            long last = 0;
            while (running) {
                long now = System.currentTimeMillis();
                if (now - last >= 50) { last = now; tick(now); }
                try {
                    DatagramPacket pk = new DatagramPacket(buf, buf.length);
                    socket.receive(pk);
                    handle(new String(pk.getData(), 0, pk.getLength(), "UTF-8"), pk.getSocketAddress());
                } catch (SocketTimeoutException ignored) {
                }
            }
        } catch (Exception e) {
            error = e.toString();
        } finally {
            if (socket != null) socket.close();
        }
    }

    void tick(long now) {
        if (isHost) {
            String snap = game.snapshot();
            for (SocketAddress a : clients.keySet()) {
                Long ls = seen.get(a);
                if (ls != null && now - ls > 6000) {          // клиент пропал
                    Game.Player p = game.byId(clients.remove(a));
                    if (p != null) game.players.remove(p);
                    seen.remove(a);
                    continue;
                }
                send(snap, a);
            }
        } else if (!joined) {
            send("HELLO," + skin, server);
        } else {
            Game.Player p = game.local;
            send("IN," + myId + "," + p.mx + "," + p.mz + "," + p.yaw + "," + p.pitch + ","
                + (p.fire ? 1 : 0) + "," + (p.reload ? 1 : 0) + "," + p.weapon + ","
                + (p.use ? 1 : 0) + "," + (p.scoped ? 1 : 0), server);
            p.reload = false;
            if (buySend > 0) { buySend--; send("BUY," + buySeq + "," + buyItem, server); }
        }
    }

    void handle(String s, SocketAddress from) {
        try {
            String[] f = s.split(",");
            if (isHost) {
                if (s.startsWith("HELLO,")) {
                    Integer id = clients.get(from);
                    if (id == null) {
                        Game.Player p = game.joinHuman(Integer.parseInt(f[1]));
                        id = p.id;
                        clients.put(from, id);
                    }
                    seen.put(from, System.currentTimeMillis());
                    send("WELCOME," + id, from);
                } else if (s.startsWith("IN,")) {
                    Integer id = clients.get(from);
                    Game.Player p = id == null ? null : game.byId(id);
                    if (p == null) return;
                    seen.put(from, System.currentTimeMillis());
                    p.mx = clamp(Float.parseFloat(f[2])); p.mz = clamp(Float.parseFloat(f[3]));
                    p.yaw = Float.parseFloat(f[4]); p.pitch = Float.parseFloat(f[5]);
                    p.fire = f[6].equals("1");
                    if (f[7].equals("1")) p.reload = true;
                    int w = Integer.parseInt(f[8]);
                    if (w != p.weapon) {
                        if (game.defuse) game.switchTo(p, w); else game.setWeapon(p, w);
                    }
                    p.use = f[9].equals("1");
                    p.scoped = f[10].equals("1") && Weapons.ALL[p.weapon].scope;
                } else if (s.startsWith("BUY,")) {
                    Integer id = clients.get(from);
                    Game.Player p = id == null ? null : game.byId(id);
                    if (p == null) return;
                    int seq = Integer.parseInt(f[1]);
                    Integer last = lastBuy.get(from);
                    if (last == null || seq > last) {
                        lastBuy.put(from, seq);
                        game.requestBuy(p, Integer.parseInt(f[2]));
                    }
                }
            } else {
                if (s.startsWith("WELCOME,")) {
                    myId = Integer.parseInt(f[1]);
                    game.local.id = myId;
                    joined = true;
                } else if (s.startsWith("S") && joined) {
                    game.applySnapshot(s, myId);
                }
            }
        } catch (Exception ignored) {
        }
    }

    void send(String s, SocketAddress to) {
        try {
            byte[] b = s.getBytes("UTF-8");
            socket.send(new DatagramPacket(b, b.length, to));
        } catch (Exception e) {
            error = e.toString();
        }
    }

    static float clamp(float v) { return Math.max(-1f, Math.min(1f, v)); }

    /** IP этого телефона в локальной сети, чтобы показать его друзьям. */
    public static String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(ni.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
        } catch (Exception ignored) {
        }
        return "?";
    }
}
