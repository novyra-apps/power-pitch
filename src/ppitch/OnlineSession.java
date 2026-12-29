package ppitch;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * One online match, end to end: the room, the handshake, the input the guest sends, the state
 * the host sends back, the clock, the disconnect handling and the reconnect.
 *
 * Everything in here runs on the UI thread except the transport callbacks, which only drop a
 * line into a queue. That is why nothing in the game needs a lock to read the match state.
 *
 * The host owns the truth: it steps the simulation and ships a snapshot 20 times a second.
 * The guest never simulates; it sends its stick and its buttons and paints what it is told.
 */
public final class OnlineSession {

    public interface Ui {
        /** Lobby or connection state changed: redraw. */
        void onStateChanged();

        /** The match can start on this phone. sim is the host's real match, or the guest's copy. */
        void onMatchStart(Sim sim);

        /** Something happened on the pitch: a goal, a shot, a save, a whistle. */
        void onEvent(Sim.Ev e);

        /** Full time. */
        void onMatchEnd(int goals0, int goals1);

        /** The session cannot continue: show this to the player. */
        void onProblem(String text);
    }

    public static final int IDLE = 0, CONNECTING = 1, WAITING = 2, READY = 3, PLAYING = 4, OVER = 5, DEAD = 6;

    private static final int RECONNECT_TRIES = 4;
    private static final long RECONNECT_GAP_MS = 2500;
    private static final long PEER_SILENCE_MS = 5000;

    public int state = IDLE;
    public boolean host;
    public String roomCode = "";
    public String myName = "";
    public String peerName = "";
    public String problem = "";
    public boolean peerPresent;
    public boolean reconnecting;
    public int rttMs = -1;

    private NetLink link;
    private String url = "";
    private Ui ui;
    private final ConcurrentLinkedQueue<String> inbox = new ConcurrentLinkedQueue<String>();

    // host side
    private Sim sim;
    private float acc;
    private int frameNo;
    private volatile float inMx, inMy;

    // guest side
    private NetCodec.Snap snapA, snapB;
    private long snapAAt, snapBAt;
    private float inputAcc;
    private float outMx, outMy;
    private int sentAct;               // last button, repeated until the host confirms with a frame
    private long lastFrameAt;

    private long lastHeardAt;
    private int reconnectLeft;
    private long nextReconnectAt;

    public void bind(Ui u) { this.ui = u; }

    public Sim sim() { return sim; }

    public boolean isGuest() { return !host; }

    // ---------------- starting ----------------

    /** Opens a room. The code arrives on #ROOM and lands in {@link #roomCode}. */
    public void host(String serverUrl, String name) {
        reset();
        host = true;
        myName = name == null ? "المستضيف" : name;
        url = serverUrl;
        state = CONNECTING;
        link = new RelayLink(url, null, true, myName);
        openLink();
        notifyState();
    }

    /** Joins an existing room by its six-character code. */
    public void join(String serverUrl, String code, String name) {
        reset();
        host = false;
        myName = name == null ? "الضيف" : name;
        roomCode = code == null ? "" : code.trim().toUpperCase();
        url = serverUrl;
        state = CONNECTING;
        link = new RelayLink(url, roomCode, false, myName);
        openLink();
        notifyState();
    }

    private void reset() {
        state = IDLE;
        roomCode = "";
        peerName = "";
        problem = "";
        peerPresent = false;
        reconnecting = false;
        sim = null;
        snapA = snapB = null;
        acc = 0; frameNo = 0; inputAcc = 0; sentAct = 0; rttMs = -1;
        inbox.clear();
        if (link != null) { link.close(); link = null; }
    }

    public void leave() {
        if (link != null) {
            try { link.send("BYE bye"); } catch (Exception ignored) {}
            link.close();
            link = null;
        }
        state = IDLE;
        sim = null;
        notifyState();
    }

    private void openLink() {
        lastHeardAt = now();
        link.open(new NetLink.Listener() {
            public void onOpen() {
                // our own hello goes out on the wire; only the peer's hello ever reaches the inbox
                send(NetCodec.hello(host, myName));
            }

            public void onMessage(String line) {
                if (line != null) inbox.add(line);
            }

            public void onClose(String reason) {
                inbox.add("#CLOSED " + (reason == null ? "انقطع الاتصال" : reason));
            }
        });
    }

    // ---------------- host: start the match ----------------

    /** Host only. Hands the session the match it will simulate and tells the guest to get ready. */
    public void hostStart(Sim s, long seed) {
        if (!host) return;
        sim = s;
        sim.netCtrl = true;
        sim.netMoveX = sim.netMoveY = 0;
        acc = 0;
        frameNo = 0;
        state = PLAYING;
        lastHeardAt = now();
        send(NetCodec.start(sim, seed));
        send(NetCodec.frame(sim));
        notifyState();
        if (ui != null) ui.onMatchStart(sim);
    }

    // ---------------- guest: input ----------------

    /** The guest's stick, -1..1 each. Sent 30 times a second while a match is running. */
    public void setStick(float mx, float my) { outMx = mx; outMy = my; }

    /** The guest presses a button. */
    public void act(int code, int arg) {
        if (host || state != PLAYING || link == null) return;
        send("ACT " + code + " " + arg);
    }

    // ---------------- per-frame work ----------------

    /** Call once per frame from the game's update. dt in seconds. */
    public void tick(float dt) {
        drain();
        long now = now();

        if (state == PLAYING && !reconnecting) {
            if (now - lastHeardAt > PEER_SILENCE_MS) {
                problem = "انقطع الاتصال بالخصم";
                notifyProblem(problem);
                state = DEAD;
                notifyState();
                return;
            }
        }

        if (state == PLAYING) {
            if (host) hostTick(dt);
            else guestTick(dt);
        } else if (reconnecting && now >= nextReconnectAt && reconnectLeft > 0) {
            reconnectLeft--;
            nextReconnectAt = now + RECONNECT_GAP_MS;
            if (link != null) link.reconnect();
        }
    }

    private void hostTick(float dt) {
        if (sim == null) return;
        sim.netMoveX = inMx;
        sim.netMoveY = inMy;
        acc += dt;
        int guard = 0;
        while (acc >= NetCodec.TICK && guard++ < 6) {
            acc -= NetCodec.TICK;
            // a button the host pressed since the last frame queued its event here, and step()
            // clears the list on entry: forward those before stepping or the guest never hears them
            forwardEvents();
            sim.step(NetCodec.TICK);
            frameNo++;
            forwardEvents();
            if (frameNo % 3 == 0) send(NetCodec.frame(sim)); // 20 Hz
            if (sim.over) {
                send("END " + sim.t[0].goals + " " + sim.t[1].goals);
                state = OVER;
                notifyState();
                if (ui != null) ui.onMatchEnd(sim.t[0].goals, sim.t[1].goals);
                return;
            }
        }
    }

    /** Sends whatever the simulation has queued, and empties the queue so nothing goes twice. */
    private void forwardEvents() {
        if (sim == null || sim.events.isEmpty()) return;
        for (Sim.Ev e : new ArrayList<Sim.Ev>(sim.events)) {
            send("EV " + e.type + " " + e.team + " " + e.arg);
            if (ui != null) ui.onEvent(e);
        }
        sim.events.clear();
    }

    private void guestTick(float dt) {
        if (sim == null) return;
        inputAcc += dt;
        if (inputAcc >= 1f / NetCodec.INPUT_HZ) {
            inputAcc = 0;
            send("IN " + round2(outMx) + " " + round2(outMy));
        }
        if (snapA != null && snapB != null) {
            long span = Math.max(1, snapBAt - snapAAt);
            float k = (now() - snapAAt) / (float) span;
            NetCodec.paint(sim, snapA, snapB, k);
        } else if (snapB != null) {
            NetCodec.paint(sim, snapB, snapB, 1f);
        }
    }

    // ---------------- inbox ----------------

    private void drain() {
        String line;
        int guard = 0;
        while ((line = inbox.poll()) != null && guard++ < 400) {
            try {
                handle(line);
            } catch (Exception ignored) {
                // a malformed line from the other side must never take the game down
            }
        }
    }

    private void handle(String line) {
        if (line.startsWith("#ROOM ")) {
            roomCode = line.substring(6).trim();
            if (state == CONNECTING) { state = WAITING; }
            reconnecting = false;
            notifyState();
            return;
        }
        if (line.startsWith("#PEER ")) {
            String what = line.substring(6).trim();
            lastHeardAt = now();
            if ("left".equals(what)) {
                peerPresent = false;
                if (state == PLAYING) {
                    problem = "الخصم خرج من المباراة";
                    notifyProblem(problem);
                    state = DEAD;
                } else if (state == READY || state == WAITING) {
                    state = WAITING;
                }
                notifyState();
            } else {
                peerPresent = true;
                // someone just walked in (or came back): say hello again so both sides know
                // each other's name even when the first hello went out before they arrived
                send(NetCodec.hello(host, myName));
                if (state == WAITING) state = READY;
                notifyState();
            }
            return;
        }
        if (line.startsWith("#ERR ")) {
            String m = line.substring(5).trim();
            problem = translate(m);
            notifyProblem(problem);
            if (state == CONNECTING || state == WAITING) { state = DEAD; notifyState(); }
            return;
        }
        if (line.startsWith("#CLOSED")) {
            String reason = line.length() > 7 ? line.substring(8).trim() : "انقطع الاتصال";
            if ((state == PLAYING || state == READY || state == WAITING) && link != null && link.canResume()) {
                reconnecting = true;
                reconnectLeft = RECONNECT_TRIES;
                nextReconnectAt = now() + RECONNECT_GAP_MS;
                problem = "انقطع الاتصال، جارٍ إعادة المحاولة...";
                notifyProblem(problem);
                notifyState();
                return;
            }
            problem = reason;
            state = DEAD;
            notifyProblem(problem);
            notifyState();
            return;
        }
        lastHeardAt = now();

        if (line.startsWith("HELLO ")) {
            String[] f = line.split(" ");
            if (f.length >= 4) {
                if (!NetCodec.VERSION.equals(f[1])) {
                    problem = "نسخة اللعبة عند الخصم مختلفة";
                    notifyProblem(problem);
                    state = DEAD;
                    notifyState();
                    return;
                }
                peerName = NetCodec.dirty(f[3]);
                peerPresent = true;
                if (state == WAITING) state = READY;
                notifyState();
            }
            return;
        }

        if (line.startsWith("START ")) {
            if (host) return;
            startGuestMatch(line);
            return;
        }

        if (line.startsWith("IN ")) {
            if (!host) return;
            String[] f = line.split(" ");
            if (f.length >= 3) {
                inMx = clampStick(parseF(f[1]));
                inMy = clampStick(parseF(f[2]));
            }
            return;
        }

        if (line.startsWith("ACT ")) {
            if (!host || sim == null) return;
            String[] f = line.split(" ");
            if (f.length < 3) return;
            int code = parseInt(f[1]);
            int arg = parseInt(f[2]);
            applyGuestAction(code, arg);
            return;
        }

        if (line.startsWith("FR ")) {
            if (host) return;
            NetCodec.Snap k = NetCodec.parseFrame(line);
            if (k == null) return;
            snapA = snapB;
            snapAAt = snapBAt;
            snapB = k;
            snapBAt = now();
            lastFrameAt = snapBAt;
            return;
        }

        if (line.startsWith("EV ")) {
            String[] f = line.split(" ");
            if (f.length < 4) return;
            Sim.Ev e = new Sim.Ev(parseInt(f[1]), parseInt(f[2]));
            e.arg = parseInt(f[3]);
            if (ui != null) ui.onEvent(e);
            return;
        }

        if (line.startsWith("END ")) {
            if (host) return;
            String[] f = line.split(" ");
            int g0 = f.length > 2 ? parseInt(f[1]) : 0;
            int g1 = f.length > 2 ? parseInt(f[2]) : 0;
            if (sim != null) { sim.t[0].goals = g0; sim.t[1].goals = g1; sim.over = true; }
            state = OVER;
            notifyState();
            if (ui != null) ui.onMatchEnd(g0, g1);
            return;
        }

        if (line.startsWith("BYE")) {
            peerPresent = false;
            if (state == PLAYING) {
                problem = "الخصم أنهى المباراة";
                notifyProblem(problem);
                state = DEAD;
                notifyState();
            }
            return;
        }
    }

    private void startGuestMatch(String line) {
        String[] f = line.split(" ");
        if (f.length < 12) return;
        try {
            long seed = Long.parseLong(f[1]);
            int arena = parseInt(f[2]);
            float len = parseInt(f[3]);
            int n = parseInt(f[4]);
            int kit0 = parseInt(f[5]);
            int kit1 = parseInt(f[6]);
            int boss0 = parseInt(f[7]);
            int boss1 = parseInt(f[8]);
            String[] pw = f[9].split(",");
            int[] powers = new int[]{-1, -1, -1, -1};
            for (int i = 0; i < 4 && i < pw.length; i++) powers[i] = parseInt(pw[i]);
            String[] names0 = f.length > 10 ? f[10].split(",") : new String[0];
            String[] names1 = f.length > 11 ? f[11].split(",") : new String[0];
            String[] n0 = new String[names0.length];
            String[] n1 = new String[names1.length];
            for (int i = 0; i < names0.length; i++) n0[i] = NetCodec.dirty(names0[i]);
            for (int i = 0; i < names1.length; i++) n1[i] = NetCodec.dirty(names1[i]);
            sim = Sim.buildGhost(seed, arena, n, kit0, kit1, boss0, boss1, powers, n0, n1, len);
            sim.netCtrl = true;
            state = PLAYING;
            lastFrameAt = now();
            lastHeardAt = now();
            notifyState();
            if (ui != null) ui.onMatchStart(sim);
        } catch (Exception e) {
            problem = "بيانات بداية المباراة غير مفهومة";
            notifyProblem(problem);
            state = DEAD;
            notifyState();
        }
    }

    private void applyGuestAction(int code, int arg) {
        switch (code) {
            case NetCodec.ACT_SHOOT: sim.netShoot((arg & 0xFF) / 100f, (((arg >> 8) & 0xFF) / 100f) - 1f); break;
            case NetCodec.ACT_LOB: sim.netLob((arg & 0xFF) / 100f, (((arg >> 8) & 0xFF) / 100f) - 1f); break;
            case NetCodec.ACT_PASS: sim.netPass((arg & 0xFF) / 100f - 1f, ((arg >> 8) & 0xFF) / 100f - 1f); break;
            case NetCodec.ACT_TACKLE: sim.netTackle(); break;
            case NetCodec.ACT_SWITCH: sim.netSwitch(); break;
            case NetCodec.ACT_DRIBBLE: sim.netDribble(); break;
            case NetCodec.ACT_POWER: sim.netPower(arg); break;
            case NetCodec.ACT_DIVE: sim.netDive(arg); break;
            default: break;
        }
    }

    // ---------------- helpers ----------------

    private void send(String line) {
        NetLink l = link;
        if (l == null) return;
        l.send(line);
    }

    private void notifyState() { if (ui != null) ui.onStateChanged(); }
    private void notifyProblem(String t) { if (ui != null) ui.onProblem(t); }

    /** What the lobby should say right now. */
    public String statusText() {
        if (!problem.isEmpty() && (state == DEAD || reconnecting)) return problem;
        switch (state) {
            case CONNECTING: return "جارٍ الاتصال بالخادم...";
            case WAITING:
                return host ? "غرفتك جاهزة، بانتظار صديقك يدخل بالكود" : "بانتظار بدء المباراة من المستضيف...";
            case READY:
                return host ? "الخصم معك، اضغط بدء المباراة" : "متصل، بانتظار بدء المباراة...";
            case PLAYING: return "مباراة جارية";
            case OVER: return "انتهت المباراة";
            case DEAD: return problem.isEmpty() ? "انتهى الاتصال" : problem;
            default: return "اختر إنشاء غرفة أو الانضمام بكود";
        }
    }

    private static long now() { return System.currentTimeMillis(); }

    private static float parseF(String s) {
        try { return Float.parseFloat(s); } catch (Exception e) { return 0f; }
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    private static float clampStick(float v) { return v < -1.5f ? -1.5f : v > 1.5f ? 1.5f : v; }

    private static String round2(float v) {
        int i = Math.round(v * 100f);
        return (i / 100) + "." + (Math.abs(i % 100) < 10 ? "0" : "") + Math.abs(i % 100);
    }

    private static String translate(String m) {
        if (m == null) return "خطأ في الاتصال";
        if (m.contains("room not found")) return "ما في غرفة بهذا الكود";
        if (m.contains("room full")) return "الغرفة مليانة (لاعبين اثنين)";
        if (m.contains("bad role")) return "خطأ في الدور";
        if (m.contains("too fast")) return "أرسلت أسرع من المسموح";
        if (m.contains("bad payload")) return "رسالة غير صالحة";
        if (m.contains("join first")) return "لازم تنضم لغرفة أولاً";
        return m;
    }

    /** For the lobby: what the guest should type, and how long the code is. */
    public static int codeLength() { return 6; }

    public List<String> debugLines() { return new ArrayList<String>(); }
}
