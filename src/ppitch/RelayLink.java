package ppitch;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.security.SecureRandom;
import java.util.Locale;

import javax.net.ssl.SSLSocketFactory;

/**
 * A WebSocket client written against the JDK/Android socket API, so the game needs no
 * third-party library and no Gradle dependencies.
 *
 * It speaks only what the relay needs: one text frame per message, no extensions, no
 * compression. Fragmented frames are reassembled on receive. Control frames are handled
 * (ping answered, close obeyed).
 *
 * Control lines the session sees, in addition to the peer's own messages:
 *   #ROOM &lt;code&gt;   the relay gave this phone a room code
 *   #PEER joined|left|back
 *   #ERR &lt;text&gt;
 */
public final class RelayLink implements NetLink {

    // A free relay sleeps when nobody plays and can take the best part of a minute to wake and
    // answer the upgrade; a shorter wait turns "asleep" into "the online mode is broken".
    private static final int HANDSHAKE_TIMEOUT_MS = 90000;
    private static final int READ_TIMEOUT_MS = 0; // blocking read; the relay pings to prove liveness

    private final String url;
    private final String room;      // may be null when hosting
    private final boolean host;
    private final String name;

    private volatile boolean open;
    private volatile boolean closed;
    /** True once the relay has answered our join with a room: nothing game-shaped may go out before it. */
    private volatile boolean seated;
    private volatile int gen;          // bumps on every connect attempt, so a stale reader can't close a fresh link
    private Socket socket;
    private OutputStream out;
    private InputStream in;
    private Listener listener;
    private Thread reader;
    private final SecureRandom rnd = new SecureRandom();

    /** Called by the session on every fresh attempt; the code and token it already knows. */
    private String rejoinRoom;
    private String rejoinToken;

    private String device = "";

    public RelayLink(String url, String room, boolean host, String name) {
        this.url = url;
        this.room = room;
        this.host = host;
        this.name = name == null ? "" : name;
    }

    /** The phone's own id, sent once at the door: points are kept per phone, not per name. */
    public void setDevice(String d) { this.device = d == null ? "" : d; }

    /** A message of our own to the relay (not to the other phone): a result, a heartbeat. */
    public void control(String json) { sendJson(json); }

    /** A reconnecting link: same seat, same room, same token. */
    public void setResume(String room, String token) {
        this.rejoinRoom = room;
        this.rejoinToken = token;
    }

    public boolean isOpen() { return open && !closed; }

    @Override public void open(final Listener l) {
        this.listener = l;
        startConnect();
    }

    /** True once the relay has given this phone a room and a token, so a retry can take the same seat. */
    public boolean hasSeat() { return rejoinRoom != null && rejoinToken != null; }

    @Override public boolean canResume() { return hasSeat(); }

    @Override public void reconnect() { reopen(); }

    public String code() { return rejoinRoom; }

    /** Another attempt on the same seat, after the socket dropped. Never call from the UI thread's critical path. */
    public void reopen() {
        if (open && !closed) return;
        startConnect();
    }

    private void startConnect() {
        closed = false;
        open = false;
        final int myGen = ++gen;
        reader = new Thread(new Runnable() {
            public void run() { connect(myGen); }
        }, "pp-relay");
        reader.setDaemon(true);
        reader.start();
    }

    private void connect(int myGen) {
        try {
            URI u = URI.create(url);
            boolean tls = "wss".equalsIgnoreCase(u.getScheme());
            String hostName = u.getHost();
            int port = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 80);
            String path = (u.getPath() == null || u.getPath().isEmpty()) ? "/ws" : u.getPath();
            if (u.getQuery() != null) path += "?" + u.getQuery();

            Socket s = new Socket();
            s.connect(new InetSocketAddress(hostName, port), HANDSHAKE_TIMEOUT_MS);
            s.setTcpNoDelay(true);
            if (tls) {
                javax.net.ssl.SSLSocket ssl = (javax.net.ssl.SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                        .createSocket(s, hostName, port, true);
                ssl.startHandshake();
                s = ssl;
            }
            s.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            socket = s;
            out = s.getOutputStream();
            in = s.getInputStream();

            byte[] keyBytes = new byte[16];
            rnd.nextBytes(keyBytes);
            String key = base64(keyBytes);
            String req = "GET " + path + " HTTP/1.1\r\n"
                    + "Host: " + hostName + (port == (tls ? 443 : 80) ? "" : ":" + port) + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + key + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n"
                    + "User-Agent: PowerPitch/1\r\n\r\n";
            out.write(req.getBytes("UTF-8"));
            out.flush();

            String status = readHeaderLine();
            if (status == null || !status.contains("101")) {
                fail(myGen, "الخادم رفض الاتصال (" + (status == null ? "بلا رد" : status.trim()) + ")");
                return;
            }
            while (true) {
                String h = readHeaderLine();
                if (h == null) { fail(myGen, "ردّ الخادم غير مكتمل"); return; }
                if (h.isEmpty()) break;
            }
            s.setSoTimeout(READ_TIMEOUT_MS);
            if (myGen != gen) { closeQuietly(); return; }
            open = true;
            seated = false;          // a fresh socket is not in a room until the relay says so

            startPinger(myGen);
            sendJson(joinJson());
            if (listener != null) listener.onOpen();
            readLoop(myGen);
        } catch (Exception e) {
            fail(myGen, "تعذر الوصول إلى خادم اللعب: " + shortMsg(e));
        }
    }

    private void startPinger(final int myGen) {
        Thread t = new Thread(new Runnable() {
            public void run() {
                synchronized (RelayLink.this) {
                    while (open && !closed && myGen == gen) {
                        try {
                            RelayLink.this.wait(15000);
                        } catch (Exception e) {
                            break;
                        }
                        if (open && !closed && myGen == gen) {
                            try {
                                sendJson("{\"t\":\"ping\"}");
                            } catch (Exception e) {
                                break;
                            }
                        }
                    }
                }
            }
        }, "pp-pinger");
        t.setDaemon(true);
        t.start();
    }

    private String joinJson() {
        StringBuilder sb = new StringBuilder("{\"t\":\"join\"");
        String r = rejoinRoom != null ? rejoinRoom : room;
        if (r != null && !r.isEmpty()) sb.append(",\"room\":").append(quote(r));
        sb.append(",\"role\":").append(quote(host ? "host" : "guest"));
        sb.append(",\"name\":").append(quote(name));
        if (!device.isEmpty()) sb.append(",\"device\":").append(quote(device));
        if (rejoinToken != null) sb.append(",\"token\":").append(quote(rejoinToken));
        sb.append('}');
        return sb.toString();
    }

    private void fail(int myGen, String reason) {
        if (myGen != gen) return;
        if (closed) return;
        closed = true;
        open = false;
        closeQuietly();
        if (listener != null) listener.onClose(reason);
    }

    private void readLoop(int myGen) {
        ByteArrayOutputStream frag = null;
        try {
            while (!closed && myGen == gen) {
                int b0 = in.read();
                if (b0 < 0) break;
                int b1 = in.read();
                if (b1 < 0) break;
                boolean fin = (b0 & 0x80) != 0;
                int opcode = b0 & 0x0F;
                boolean masked = (b1 & 0x80) != 0;
                long len = b1 & 0x7F;
                if (len == 126) {
                    len = ((long) readByte() << 8) | readByte();
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) len = (len << 8) | readByte();
                }
                if (len < 0 || len > 262144) { fail(myGen, "رسالة أكبر من المسموح"); return; }
                byte[] mask = null;
                if (masked) { mask = new byte[4]; readFully(mask); }
                byte[] payload = new byte[(int) len];
                readFully(payload);
                if (mask != null) for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];

                if (opcode == 0x8) { // close
                    try { writeFrame(0x8, new byte[0]); } catch (Exception ignored) {}
                    break;
                } else if (opcode == 0x9) { // ping
                    writeFrame(0xA, payload);
                    continue;
                } else if (opcode == 0xA) { // pong
                    continue;
                } else if (opcode == 0x1 || opcode == 0x0) { // text / continuation
                    if (opcode == 0x1) frag = new ByteArrayOutputStream();
                    if (frag == null) frag = new ByteArrayOutputStream();
                    frag.write(payload);
                    if (!fin) continue;
                    String text = new String(frag.toByteArray(), "UTF-8");
                    frag = null;
                    deliver(text);
                }
                // binary frames are not part of this protocol and are ignored
            }
        } catch (Exception ignored) {
            // falls through to the close below
        }
        if (!closed) fail(myGen, "انقطع الاتصال بالخادم");
    }

    private void deliver(String json) {
        String t = field(json, "t");
        if ("msg".equals(t)) {
            String d = field(json, "d");
            if (d != null && listener != null) listener.onMessage(d);
        } else if ("room".equals(t)) {
            String code = field(json, "code");
            String tok = field(json, "token");
            String role = field(json, "role");
            if (code != null) {
                boolean was = seated;
                seated = true;
                if (!was) flushPending();
                rejoinRoom = code;
                if (tok != null) rejoinToken = tok;
                if (role != null) { /* the relay confirms our own seat */ }
                if (listener != null) listener.onMessage("#ROOM " + code);
            }
        } else if ("config".equals(t)) {
            // the relay decides the seed, the length and the pitch: neither phone picks them
            String seed = field(json, "seed");
            String len = field(json, "len");
            String arena = field(json, "arena");
            if (listener != null && seed != null) listener.onMessage("#CFG " + seed + " " + len + " " + arena);
        } else if ("points".equals(t)) {
            // the relay counted the match: this is what the phone earned, and its new total
            String ok = field(json, "ok");
            String delta = field(json, "delta");
            String total = field(json, "total");
            if (listener != null) listener.onMessage("#PTS " + ("true".equals(ok) ? "1" : "0") + " " + delta + " " + total);
        } else if ("peer".equals(t)) {
            String st = field(json, "state");
            if (listener != null) listener.onMessage("#PEER " + (st == null ? "left" : st));
        } else if ("err".equals(t)) {
            String m = field(json, "m");
            if (m != null && m.contains("join first")) seated = false;
            if (listener != null) listener.onMessage("#ERR " + (m == null ? "unknown" : m));
        }
    }

    private int readByte() throws IOException {
        int b = in.read();
        if (b < 0) throw new IOException("eof");
        return b;
    }

    private void readFully(byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) throw new IOException("eof");
            off += n;
        }
    }

    private String readHeaderLine() throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int c;
        int last = -1;
        while ((c = in.read()) >= 0) {
            if (c == '\n' && last == '\r') {
                byte[] arr = bos.toByteArray();
                return new String(arr, 0, Math.max(0, arr.length - 1), "ISO-8859-1");
            }
            bos.write(c);
            last = c;
            if (bos.size() > 8192) throw new IOException("header too long");
        }
        return null;
    }

    /** Messages written before the relay has seated us, sent the moment it does. */
    private final java.util.ArrayDeque<String> pendingOut = new java.util.ArrayDeque<String>();

    @Override public void send(String line) {
        if (line == null) return;
        // A message that leaves before the join is answered "join first" and lost, so it waits
        // for the seat instead. Nothing the game sends is worth dropping.
        if (!seated) {
            synchronized (pendingOut) { if (pendingOut.size() < 64) pendingOut.add(line); }
            return;
        }
        sendJson("{\"t\":\"msg\",\"d\":" + quote(line) + "}");
    }

    private void flushPending() {
        String line;
        while (true) {
            synchronized (pendingOut) { line = pendingOut.poll(); }
            if (line == null) return;
            sendJson("{\"t\":\"msg\",\"d\":" + quote(line) + "}");
        }
    }

    private void sendJson(String json) {
        if (!open || closed) return;
        try {
            writeFrame(0x1, json.getBytes("UTF-8"));
        } catch (Exception e) {
            fail(gen, "انقطع الإرسال");
        }
    }

    private synchronized void writeFrame(int opcode, byte[] payload) throws IOException {
        if (out == null) throw new IOException("closed");
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        f.write(0x80 | opcode);
        int len = payload.length;
        if (len < 126) {
            f.write(0x80 | len);
        } else if (len < 65536) {
            f.write(0x80 | 126);
            f.write((len >> 8) & 0xFF);
            f.write(len & 0xFF);
        } else {
            f.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) f.write((int) (((long) len >> (8 * i)) & 0xFF));
        }
        byte[] mask = new byte[4];
        rnd.nextBytes(mask);
        f.write(mask);
        for (int i = 0; i < payload.length; i++) f.write(payload[i] ^ mask[i & 3]);
        out.write(f.toByteArray());
        out.flush();
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        open = false;
        try { writeFrame(0x8, new byte[0]); } catch (Exception ignored) {}
        closeQuietly();
    }

    private void closeQuietly() {
        try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        socket = null;
        out = null;
        in = null;
    }

    // ---- tiny JSON helpers: the relay's messages are flat objects of strings ----

    static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else if (c < 0x20) sb.append(' ');
            else sb.append(c);
        }
        return sb.append('"').toString();
    }

    /** Reads a string field from a flat JSON object, or null. */
    static String field(String json, String key) {
        if (json == null) return null;
        String needle = "\"" + key + "\"";
        int i = json.indexOf(needle);
        if (i < 0) return null;
        i = json.indexOf(':', i + needle.length());
        if (i < 0) return null;
        i++;
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
        if (i >= json.length()) return null;
        char q = json.charAt(i);
        if (q != '"') { // number or literal
            int j = i;
            while (j < json.length() && ",}\r\n ".indexOf(json.charAt(j)) < 0) j++;
            return json.substring(i, j);
        }
        i++;
        StringBuilder sb = new StringBuilder();
        while (i < json.length()) {
            char c = json.charAt(i++);
            if (c == '\\' && i < json.length()) {
                char e = json.charAt(i++);
                if (e == 'n') sb.append('\n');
                else if (e == 'r') sb.append('\r');
                else if (e == 't') sb.append('\t');
                else if (e == 'u' && i + 4 <= json.length()) {
                    try {
                        sb.append((char) Integer.parseInt(json.substring(i, i + 4), 16));
                    } catch (Exception ignored) {}
                    i += 4;
                } else sb.append(e);
            } else if (c == '"') break;
            else sb.append(c);
        }
        return sb.toString();
    }

    static String base64(byte[] b) {
        final String a = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i + 2 < b.length) {
            int n = ((b[i] & 0xFF) << 16) | ((b[i + 1] & 0xFF) << 8) | (b[i + 2] & 0xFF);
            sb.append(a.charAt((n >> 18) & 63)).append(a.charAt((n >> 12) & 63))
              .append(a.charAt((n >> 6) & 63)).append(a.charAt(n & 63));
            i += 3;
        }
        int rem = b.length - i;
        if (rem == 1) {
            int n = (b[i] & 0xFF) << 16;
            sb.append(a.charAt((n >> 18) & 63)).append(a.charAt((n >> 12) & 63)).append("==");
        } else if (rem == 2) {
            int n = ((b[i] & 0xFF) << 16) | ((b[i + 1] & 0xFF) << 8);
            sb.append(a.charAt((n >> 18) & 63)).append(a.charAt((n >> 12) & 63))
              .append(a.charAt((n >> 6) & 63)).append('=');
        }
        return sb.toString();
    }

    static String shortMsg(Exception e) {
        String m = e.getMessage();
        if (m == null) return e.getClass().getSimpleName();
        return m.length() > 60 ? m.substring(0, 60) : m;
    }

    static String fmt(float v) { return String.format(Locale.US, "%.2f", v); }
}
