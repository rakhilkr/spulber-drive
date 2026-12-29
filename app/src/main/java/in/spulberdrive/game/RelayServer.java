package in.spulberdrive.game;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

/**
 * A small WebSocket relay so phones on one Wi-Fi or hotspot can race without internet.
 * It keeps each rider's latest state per room and passes it to the others. Same messages as server/main.py.
 */
public class RelayServer extends Thread {
    static final int MAX_ROOM = 8, MAX_MSG = 4096, MAX_CLIENTS = 32;
    private final ServerSocket server;
    private final Map<String, Map<String, Client>> rooms = new HashMap<>();
    private final Set<Client> all = ConcurrentHashMap.newKeySet();

    public RelayServer(int port) throws IOException {
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(port));
        setDaemon(true);
    }

    @Override public void run() {
        while (!server.isClosed()) {
            try {
                Socket s = server.accept();
                if (all.size() >= MAX_CLIENTS) { s.close(); continue; }
                Client c = new Client(s);
                all.add(c);
                c.start();
            } catch (IOException e) { if (server.isClosed()) return; }
        }
    }

    public void close() {
        try { server.close(); } catch (IOException ignored) { }
        for (Client c : all) c.shut();
    }

    public static String localAddress() throws SocketException {
        String best = "";
        for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!n.isUp() || n.isLoopback()) continue;
            for (InetAddress a : Collections.list(n.getInetAddresses()))
                if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                    String name = n.getName();
                    if (name.contains("wlan") || name.startsWith("ap") || name.startsWith("swlan")) return a.getHostAddress();
                    if (!name.startsWith("rmnet") && !name.startsWith("ccmni") && !name.startsWith("tun")) best = a.getHostAddress();
                }
        }
        return best;
    }

    private class Client extends Thread {
        final Socket s;
        final String id = Long.toString(new SecureRandom().nextLong() & Long.MAX_VALUE, 36);
        final LinkedBlockingDeque<byte[]> out = new LinkedBlockingDeque<>(128);
        String room; volatile String last;

        Client(Socket s) { this.s = s; setDaemon(true); }
        void shut() { try { s.close(); } catch (IOException ignored) { } }
        void send(String m) { push(1, m.getBytes(StandardCharsets.UTF_8)); }

        void push(int op, byte[] b) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(b.length + 4);
            o.write(0x80 | op);
            if (b.length < 126) o.write(b.length); else { o.write(126); o.write(b.length >> 8); o.write(b.length & 255); }
            o.write(b, 0, b.length);
            while (!out.offer(o.toByteArray())) out.poll(); // slow phone: drop the oldest update
        }

        @Override public void run() {
            Thread w = null;
            try {
                s.setTcpNoDelay(true);
                s.setSoTimeout(15000);
                DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
                OutputStream os = s.getOutputStream();
                if (!handshake(in, os)) return;
                w = new Thread(() -> { try { while (true) { os.write(out.take()); os.flush(); } } catch (Exception e) { shut(); } });
                w.setDaemon(true);
                w.start();
                if (!enter()) { send("{\"full\":true}"); Thread.sleep(300); return; }
                s.setSoTimeout(0);
                read(in);
            } catch (Exception ignored) {
            } finally { leave(); all.remove(this); shut(); if (w != null) w.interrupt(); }
        }

        boolean handshake(DataInputStream in, OutputStream os) throws Exception {
            StringBuilder h = new StringBuilder();
            while (h.indexOf("\r\n\r\n") < 0) { int b = in.read(); if (b < 0 || h.length() > 8192) return false; h.append((char) b); }
            String[] lines = h.toString().split("\r\n");
            String[] req = lines[0].split(" ");
            String key = null;
            for (String l : lines) if (l.toLowerCase(Locale.ROOT).startsWith("sec-websocket-key:")) key = l.substring(18).trim();
            if (key == null || req.length < 2 || !req[1].matches("/ws/[A-Za-z0-9]{1,16}")) {
                os.write("HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                return false;
            }
            room = req[1].substring(4).toUpperCase(Locale.ROOT);
            byte[] d = MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII));
            os.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "
                    + Base64.getEncoder().encodeToString(d) + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            os.flush();
            return true;
        }

        boolean enter() {
            synchronized (rooms) {
                Map<String, Client> r = rooms.computeIfAbsent(room, k -> new LinkedHashMap<>());
                if (r.size() >= MAX_ROOM) return false;
                send("{\"you\":\"" + id + "\"}");
                for (Client c : r.values()) if (c.last != null) send(wrap(c));
                r.put(id, this);
                return true;
            }
        }

        String wrap(Client c) { return "{\"from\":\"" + c.id + "\",\"d\":" + c.last + "}"; }
        void others(String m) { synchronized (rooms) { Map<String, Client> r = rooms.get(room); if (r != null) for (Client c : r.values()) if (c != this) c.send(m); } }

        void leave() {
            if (room == null) return;
            synchronized (rooms) {
                Map<String, Client> r = rooms.get(room);
                if (r == null || r.remove(id) == null) return;
                if (r.isEmpty()) rooms.remove(room);
            }
            others("{\"left\":\"" + id + "\"}");
        }

        void read(DataInputStream in) throws IOException {
            while (true) {
                int a = in.readUnsignedByte(), b = in.readUnsignedByte(), op = a & 15, n = b & 127;
                if ((a & 0x80) == 0 || (b & 0x80) == 0) return; // no fragments, and clients must mask
                if (n == 126) n = in.readUnsignedShort(); else if (n == 127) return;
                if (n > MAX_MSG) return;
                byte[] mask = new byte[4], p = new byte[n];
                in.readFully(mask); in.readFully(p);
                for (int i = 0; i < n; i++) p[i] ^= mask[i & 3];
                if (op == 8) return;
                if (op == 9) { push(10, p); continue; }
                if (op != 1) continue;
                String m = new String(p, StandardCharsets.UTF_8);
                if (!m.startsWith("{") || !m.endsWith("}")) return;
                last = m;
                others(wrap(this));
            }
        }
    }
}
