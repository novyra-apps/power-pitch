package ppitch;

import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * One online match, end to end.
 *
 * The important rule here is that neither phone decides the match on its own:
 *
 *  - the relay picks the seed, the length and the pitch, and both phones get the same numbers;
 *  - each phone brings its own squad, so there is no "difficulty" anyone can dial down;
 *  - both phones run the same simulation from the same seed and the same inputs, stepping the
 *    same tick with the same values, and they compare a fingerprint of the state every two
 *    seconds. If the two fingerprints ever disagree twice in a row, the match is void and it
 *    cannot produce a result.
 *
 * The host still draws the pitch for the guest (it sends a snapshot 20 times a second, which is
 * what keeps the guest's picture smooth). The guest's own simulation runs silently beside it as
 * the referee.
 */
public final class OnlineSession {

    public interface Ui {
        void onStateChanged();
        void onMatchStart(Sim sim);
        void onEvent(Sim.Ev e);
        void onMatchEnd(int goals0, int goals1);
        void onProblem(String text);
    }

    public static final int IDLE = 0, CONNECTING = 1, WAITING = 2, READY = 3, PLAYING = 4, OVER = 5, DEAD = 6, VOID = 7;

    /** How long a host waits for the guest's team before the screen says what is missing. */
    static final long PEER_SETUP_WAIT_MS = 15000;

    /** How long a guest waits for a host that dropped: the relay keeps the seat for 90 s. */
    static final long HOST_WAIT_MS = 95000;

    /** How far ahead of the host's tick the guest's input is aimed. 8 ticks = 133 ms. */
    static final int INPUT_DELAY = 8;          // until the link has been measured
    static final int INPUT_DELAY_MIN = 4, INPUT_DELAY_MAX = 24;
    /** Fingerprints are compared this often, in ticks (60 ticks = one second). */
    static final int HASH_EVERY = 120;
    // The relay keeps a dropped seat for 90 s. Retrying for about two minutes covers that whole
    // window, so a host that loses its socket comes back to the same room and the same code
    // instead of quietly opening a new one.
    private static final int RECONNECT_TRIES = 24;
    private static final long RECONNECT_GAP_MS = 5000;
    private static final long RECONNECT_WINDOW_MS = 95000;
    private static final long PEER_SILENCE_MS = 90000;   // a phone on a train gets ninety seconds
    private static final long PEER_RECONNECT_WAIT_MS = 90000;
    private static final long FIRST_INPUT_MS = 15000;
    private static final int MAX_SHADOW_LAG = 360;

    public int state = IDLE;
    public boolean host;
    public String roomCode = "";
    public String myName = "";
    public String peerName = "";
    public String problem = "";
    public boolean peerPresent;
    public boolean reconnecting;
    public int tick;                 // host: ticks simulated. guest: ticks replayed by the referee
    public int peerTick;             // guest: the last tick the host reported

    private NetLink link;
    private String url = "";
    private Ui ui;
    private Meta meta;
    /** When this session first reached READY, 0 while it has not. */
    private long readyAt;
    /** The room a guest asked to join, kept so a different code from the relay is refused. */
    private String askedCode = "";
    /** When the relay put this phone in a room, 0 before that. */
    private long joinedAt;
    private final ConcurrentLinkedQueue<String> inbox = new ConcurrentLinkedQueue<String>();

    // the settings the relay handed out
    private boolean haveCfg;
    private long cfgSeed;
    private int cfgLen = 120, cfgArena;

    private Sim sim;                 // host: the match. guest: the picture, painted from snapshots
    private Sim shadow;              // guest only: the referee
    private NetCodec.TeamSetup myTeam, peerTeam;
    public boolean peerReady;
    private int matchSeed;
    private int matchLen, matchArena;

    private static final class Ack {
        final float hx, hy, gx, gy;
        final int ha, ma;
        Ack(float hx, float hy, float gx, float gy, int ha, int ma) {
            this.hx = hx; this.hy = hy; this.gx = gx; this.gy = gy; this.ha = ha; this.ma = ma;
        }
    }

    private final TreeMap<Integer, float[]> peerIn = new TreeMap<Integer, float[]>();  // host: guest stick
    private final TreeMap<Integer, ArrayList<int[]>> peerAct = new TreeMap<Integer, ArrayList<int[]>>(); // host: guest buttons
    // guest: the numbers the host says it actually stepped, so the referee replays the real match
    private final TreeMap<Integer, Ack> applied = new TreeMap<Integer, Ack>();
    private final TreeMap<Integer, Long> myHash = new TreeMap<Integer, Long>();
    private final TreeMap<Integer, Long> peerHash = new TreeMap<Integer, Long>();

    private final StringBuilder ackBuf = new StringBuilder();
    /** The host's last few hundred steps, so a guest that lost its socket can catch up instead of voiding. */
    private final java.util.ArrayDeque<String> ackLog = new java.util.ArrayDeque<String>();
    private static final int ACK_LOG_MAX = 900;
    private int ackN;
    private int mismatchRun;
    private float acc;
    private int frameNo;
    private float inputAcc;
    private float outMx, outMy;
    private int lastSentTarget = -1;
    private int sinceSend;
    private float lastHiX, lastHiY;
    private long lastFrameAt;
    private long lastHeardAt;
    private long peerMissingAt;
    /** While a guest is catching up after a reconnect, a lag is expected and is not a failed match. */
    private long resyncUntil;
    /** Ticks the guest aims ahead of the host: measured from the round trip, never guessed. */
    private int inputDelay = INPUT_DELAY;
    private long rttAvg;
    private final TreeMap<Integer, Long> sentAt = new TreeMap<Integer, Long>();

    /** How far ahead of the host this phone is aiming, in ticks: what the screen can show. */
    public int inputDelay() { return inputDelay; }

    /** How many times a first connection has been retried: what the test watches. */
    public int connectTries() { return autoTries; }
    public long roundTripMs() { return rttAvg; }
    private long playStartedAt;
    private NetCodec.Snap snapA, snapB;
    private long snapAAt, snapBAt;

    private long reconnectLeft;
    private long nextReconnectAt;
    private long connectAt;
    /** How many times a first connection was retried before the screen admits the relay is down. */
    private int autoTries;
    private static final int AUTO_TRIES = 3;

    public void bind(Ui u, Meta m) { this.ui = u; this.meta = m; }
    public void bind(Ui u) { this.ui = u; }

    public int peerInCount() { return peerIn.size(); }
    public Sim sim() { return sim; }
    public Sim shadow() { return shadow; }
    public boolean isGuest() { return !host; }

    /**
     * True when the host has been waiting on the guest's team for longer than any healthy
     * handshake takes. The screen says so instead of leaving a start button that never appears.
     */
    /**
     * True when a guest is in a room the host never showed up for, usually because the free
     * relay slept and the room outlived its host. The screen says so instead of waiting.
     */
    public boolean hostMissing() {
        return !host && state == WAITING && !peerPresent && joinedAt > 0 && now() - joinedAt > HOST_WAIT_MS;
    }

    /** The relay says this room is not there any more: only then is a new code the answer. */
    public boolean roomGone() {
        return !host && (state == DEAD || problem.contains("ما في غرفة"));
    }

    public boolean peerSetupStalled() {
        return host && state == READY && !peerReady && readyAt > 0 && now() - readyAt > PEER_SETUP_WAIT_MS;
    }
    public boolean verified() { return mismatchRun == 0 && state != VOID; }

    /** A rematch in the same room: each side asks, and the host opens the new match when both have. */
    public boolean rematchMine, rematchPeer;

    public void askRematch() {
        if (state != OVER) return;
        rematchMine = true;
        send("REMATCH");
        notifyState();
        if (host && rematchPeer) requestNewMatch();
    }

    /** The relay hands out the new settings, so neither phone chooses the next match either. */
    private void requestNewMatch() {
        if (!(link instanceof RelayLink)) return;
        try { ((RelayLink) link).control("{\"t\":\"newmatch\"}"); } catch (Exception ignored) { }
    }

    /** What the relay paid for the match: the delta and the new total, once both phones agreed. */
    public boolean pointsKnown;
    public int pointsDelta, pointsTotal = -1;
    public String pointsNote = "";

    public String pointsText() {
        if (!pointsKnown) return pointsNote;
        return (pointsDelta >= 0 ? "+" + pointsDelta : String.valueOf(pointsDelta)) + " · المجموع " + pointsTotal;
    }

    /** Both phones tell the relay the same score; the relay pays only when the two agree. */
    private void sendResult(int g0, int g1) {
        if (!(link instanceof RelayLink)) return;
        try { ((RelayLink) link).control("{\"t\":\"result\",\"g0\":" + g0 + ",\"g1\":" + g1 + "}"); } catch (Exception ignored) { }
    }

    // ---------------- starting ----------------

    public void host(String serverUrl, String name) {
        reset();
        host = true;
        myName = name == null ? "المستضيف" : name;
        url = serverUrl;
        state = CONNECTING;
        connectAt = now();
        autoTries = 0;
        link = new RelayLink(url, null, true, myName);
        if (meta != null) ((RelayLink) link).setDevice(meta.deviceId());
        openLink();
        notifyState();
    }

    public void join(String serverUrl, String code, String name) {
        reset();
        host = false;
        myName = name == null ? "الضيف" : name;
        roomCode = code == null ? "" : code.trim().toUpperCase();
        askedCode = roomCode;
        url = serverUrl;
        state = CONNECTING;
        connectAt = now();
        autoTries = 0;
        link = new RelayLink(url, roomCode, false, myName);
        if (meta != null) ((RelayLink) link).setDevice(meta.deviceId());
        openLink();
        notifyState();
    }

    private void reset() {
        state = IDLE;
        roomCode = "";
        askedCode = "";
        joinedAt = 0;
        readyAt = 0;
        peerName = "";
        problem = "";
        peerPresent = false;
        peerMissingAt = 0;
        reconnecting = false;
        resyncUntil = 0;
        reconnectLeft = 0;
        nextReconnectAt = 0;
        haveCfg = false;
        peerReady = false;
        myTeam = peerTeam = null;
        sim = null;
        shadow = null;
        tick = 0; peerTick = -1;
        peerIn.clear(); peerAct.clear(); applied.clear(); hostPending.clear();
        myHash.clear(); peerHash.clear();
        mismatchRun = 0;
        acc = 0; frameNo = 0; inputAcc = 0; lastSentTarget = -1; sinceSend = 0;
        ackBuf.setLength(0); ackN = 0;
        lastFrameAt = 0; lastHeardAt = 0; playStartedAt = 0;
        snapA = snapB = null; snapAAt = 0; snapBAt = 0;
        pointsKnown = false; pointsDelta = 0; pointsTotal = -1; pointsNote = "";
        inbox.clear();
        if (link != null) { link.close(); link = null; }
    }

    public void leave() {
        if (link != null) {
            try { link.send("BYE bye"); } catch (Exception ignored) {}
            link.close();
            link = null;
        }
        reset();
        notifyState();
    }

    private void openLink() {
        lastHeardAt = now();
        link.open(new NetLink.Listener() {
            public void onOpen() { send(NetCodec.hello(host, myName)); }
            public void onMessage(String line) { if (line != null) inbox.add(line); }
            public void onClose(String reason) { inbox.add("#CLOSED " + (reason == null ? "انقطع الاتصال" : reason)); }
        });
    }

    // ---------------- the match ----------------

    /** Host only: build the match from the relay's settings plus the guest's squad. */
    public void hostStart() {
        if (!host || meta == null) return;
        if (!haveCfg) { problem = "لم تصل إعدادات المباراة من الخادم"; notifyProblem(problem); return; }
        if (peerTeam == null || !peerReady) { problem = "الخصم لسا ما جهّز فريقه"; notifyProblem(problem); return; }

        rematchMine = false; rematchPeer = false;
        matchSeed = (int) (cfgSeed & 0x7FFFFFFFL);
        matchLen = cfgLen;
        matchArena = cfgArena;

        Sim s = new Sim(matchSeed, Sim.Arena.of(matchArena));
        meta.buildMyTeam(s, 0);
        NetCodec.applyTeam(s, 1, peerTeam);
        s.matchLen = matchLen;
        s.extraLen = matchLen >= 150 ? 45f : 30f;
        s.userTarget = 0; s.mods = 0;
        s.keeperCtl = meta.keeperCtl(); s.keeperMode = meta.keeperMode();
        s.netCtrl = true;
        s.kickoff(0);

        sim = s;
        myTeam = NetCodec.fromSim(s, 0);
        tick = 0;
        acc = 0; frameNo = 0;
        state = PLAYING;
        playStartedAt = now();
        // the wait in the lobby is not a silence between players: the clock starts now, or the
        // first tick would already read the lobby's quiet as a dropped opponent and void the match
        lastHeardAt = now();
        send("START " + matchSeed + " " + matchLen + " " + matchArena + " " + (s.keeperCtl ? 1 : 0) + " " + s.keeperMode + " " + NetCodec.encodeTeam(myTeam));
        notifyState();
        if (ui != null) ui.onMatchStart(sim);
    }

    /** Guest: the stick, -1..1 each. */
    public void setStick(float mx, float my) { outMx = mx; outMy = my; }

    /** The guest's button. Stamped for the tick the host will apply it on. */
    public void act(int code, int arg) {
        if (host || state != PLAYING || link == null) return;
        int target = Math.max(tick, peerTick + INPUT_DELAY);
        send("ACT " + target + " " + code + " " + arg);
    }

    /** The host's own button: queued for the next tick, and replayed by the guest's referee. */
    public void hostAct(int code, int arg) {
        if (!host || state != PLAYING) return;
        hostPending.add(new int[]{code, arg});
    }

    private final ArrayList<int[]> hostPending = new ArrayList<int[]>();

    // ---------------- per-frame ----------------

    public void tick(float dt) {
        drain();
        long now = now();

        if (state == READY) {
            if (!host) ensureTeamSent();
            if (readyAt == 0) readyAt = now;
        } else {
            readyAt = 0;
        }

        if (state == PLAYING) {
            if (!reconnecting) {
                if (now - lastHeardAt > PEER_SILENCE_MS) { voidMatch("انقطع الاتصال بالخصم"); return; }
                if (tick == 0 && playStartedAt > 0 && now - playStartedAt > FIRST_INPUT_MS && peerIn.isEmpty()) {
                    voidMatch("لم يصل إدخال الخصم"); return;
                }
                if (peerMissingAt > 0 && now - peerMissingAt > PEER_RECONNECT_WAIT_MS) {
                    voidMatch("انقطع الاتصال بالخصم"); return;
                }
                if (host) hostTick(dt);
                else guestTick(dt);
            } else if (now - lastHeardAt > RECONNECT_WINDOW_MS) {
                reconnecting = false;
                voidMatch("انتهت مهلة إعادة الاتصال بالخصم");
                return;
            }
        }
        if (reconnecting && now >= nextReconnectAt) {
            if (reconnectLeft > 0) {
                reconnectLeft--;
                nextReconnectAt = now + RECONNECT_GAP_MS;
                if (link != null) link.reconnect();
            } else {
                reconnecting = false;
                if (state == PLAYING) voidMatch("انقطع الاتصال بالخادم");
                else { state = DEAD; problem = "تعذر إعادة الاتصال بالخادم"; notifyProblem(problem); notifyState(); }
            }
        }
    }

    private int[] takeGuestAct(int t) {
        while (!peerAct.isEmpty() && peerAct.firstKey() <= t) {
            Integer k = peerAct.firstKey();
            ArrayList<int[]> q = peerAct.get(k);
            if (q == null || q.isEmpty()) { peerAct.remove(k); continue; }
            int[] a = q.remove(0);
            if (q.isEmpty()) peerAct.remove(k);
            return a;
        }
        return null;
    }

    private static int packAct(int code, int arg) {
        return ((code & 0xFF) << 20) | (arg & 0xFFFFF);
    }

    private static int unpackCode(int packed) { return (packed >>> 20) & 0xFF; }
    private static int unpackArg(int packed) { return (packed << 12) >> 12; }

    private void hostTick(float dt) {
        if (sim == null) return;
        acc += dt;
        int guard = 0;
        while (acc >= NetCodec.TICK && guard++ < 6) {
            float[] in = inputAt(peerIn, tick);
            if (in == null) return;                 // no guest input yet: wait, do not guess

            acc -= NetCodec.TICK;

            // one button per team per tick, packed cleanly across all action arg ranges
            int ha = -1, ma = -1;
            if (!hostPending.isEmpty()) {
                int[] a = hostPending.remove(0);
                applyAction(0, a[0], a[1]);
                ha = packAct(a[0], a[1]);
            }
            int[] ga = takeGuestAct(tick);
            if (ga != null) { applyAction(1, ga[0], ga[1]); ma = packAct(ga[0], ga[1]); }

            // step what the guest will receive, never a more precise number, or the two copies drift apart
            sim.moveX = round2f(sim.moveX);
            sim.moveY = round2f(sim.moveY);
            float hx = sim.moveX, hy = sim.moveY;

            sim.netMoveX = in[0];
            sim.netMoveY = in[1];
            // the referee replays this exact tick: these are the numbers that were stepped, not newer ones.
            // they are collected and sent once per frame, so a match never floods the link
            String entry = tick + " " + round2(hx) + " " + round2(hy) + " " + round2(in[0]) + " " + round2(in[1])
                    + " " + ha + " " + ma;
            ackBuf.append(' ').append(entry);
            ackLog.addLast(entry);
            while (ackLog.size() > ACK_LOG_MAX) ackLog.removeFirst();
            ackN++;
            forwardEvents();
            sim.step(NetCodec.TICK);
            tick++;
            frameNo++;
            forwardEvents();

            if (tick % HASH_EVERY == 0) recordHash(tick, sim.hash());
            if (frameNo % 3 == 0) { flushAck(); send(NetCodec.frame(sim, tick)); }
            else if (ackN >= 6) flushAck();      // a slow frame must not starve the referee

            if (sim.over) {
                flushAck();
                sendResult(sim.t[0].goals, sim.t[1].goals);
                send("END " + sim.t[0].goals + " " + sim.t[1].goals + " " + sim.hash());
                state = OVER;
                notifyState();
                if (ui != null) ui.onMatchEnd(sim.t[0].goals, sim.t[1].goals);
                return;
            }
        }
    }

    private void flushAck() {
        if (ackN <= 0) return;
        send("A " + ackN + ackBuf);
        ackBuf.setLength(0);
        ackN = 0;
    }

    private void guestTick(float dt) {
        if (sim == null || shadow == null) return;

        // 1. the picture keeps moving smoothly between snapshots
        if (snapA != null && snapB != null) {
            long span = Math.max(30, Math.min(180, snapBAt - snapAAt));
            float k = (now() - snapBAt) / (float) span;
            NetCodec.paint(sim, snapA, snapB, k);
        } else if (snapB != null) {
            NetCodec.paint(sim, snapB, snapB, 1f);
        }

        // 2. tell the host where our stick will be, a little ahead of its clock
        inputAcc += dt;
        int target = peerTick < 0 ? 0 : peerTick + inputDelay;
        if (inputAcc >= 1f / NetCodec.INPUT_HZ || target != lastSentTarget) {
            if (target != lastSentTarget || sinceSend >= 6) {
                inputAcc = 0;
                sinceSend = 0;
                float rx = round2f(outMx), ry = round2f(outMy);
                send("IN " + target + " " + round2(rx) + " " + round2(ry));
                sentAt.put(target, now());
                while (sentAt.size() > 240) sentAt.remove(sentAt.firstKey());
                lastSentTarget = target;
            }
        }
        sinceSend++;

        // 3. the referee: replay the same ticks with the same inputs
        replayShadow(12);

        if (!reconnecting && now() > resyncUntil && peerTick - tick > MAX_SHADOW_LAG) voidMatch("تعذّر التحقق من المباراة");
    }

    private void replayShadow(int maxSteps) {
        if (shadow == null) return;
        int steps = 0;
        while (steps++ < maxSteps && !shadow.over) {
            Ack ap = applied.remove(tick);
            if (ap == null) break;
            if (ap.ha >= 0) applyActionTo(shadow, 0, unpackCode(ap.ha), unpackArg(ap.ha));
            if (ap.ma >= 0) applyActionTo(shadow, 1, unpackCode(ap.ma), unpackArg(ap.ma));
            shadow.moveX = ap.hx;       // the host's own team
            shadow.moveY = ap.hy;
            shadow.netMoveX = ap.gx;    // our team
            shadow.netMoveY = ap.gy;
            shadow.step(NetCodec.TICK);
            tick++;
            if (tick % HASH_EVERY == 0) recordHash(tick, shadow.hash());
        }
        if (shadow.over && state == PLAYING) {
            state = OVER;
            notifyState();
            if (ui != null) ui.onMatchEnd(shadow.t[0].goals, shadow.t[1].goals);
        }
    }

    // ---------------- referee ----------------

    /** Both phones keep the last few fingerprints, compare the same tick, and agree or not. */
    private void recordHash(int t, long h) {
        myHash.put(t, h);
        if (myHash.size() > 40) myHash.remove(myHash.firstKey());
        send("H " + t + " " + h);
        Long theirs = peerHash.get(t);
        if (theirs != null) compareAt(t, h, theirs.longValue());
    }

    private void onPeerHash(int t, long h) {
        peerHash.put(t, h);
        if (peerHash.size() > 40) peerHash.remove(peerHash.firstKey());
        Long mine = myHash.get(t);
        if (mine != null) compareAt(t, mine.longValue(), h);
    }

    private void compareAt(int t, long mine, long theirs) {
        if (mine != theirs) {
            mismatchRun++;
            if (mismatchRun >= 2) voidMatch("اختلفت نتيجة الجهازين — المباراة لاغية");
        } else {
            mismatchRun = 0;
        }
    }

    private void voidMatch(String why) {
        if (state == VOID) return;
        problem = why;
        state = VOID;
        send("VOID " + NetCodec.clean(why));
        notifyProblem(why);
        notifyState();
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

    // ---------------- buttons ----------------

    private void applyAction(int team, int code, int arg) { applyActionTo(sim, team, code, arg); }

    private void applyActionTo(Sim s, int team, int code, int arg) {
        if (s == null) return;
        float charge = (arg & 0xFF) / 100f;
        float aim = (((arg >> 8) & 0xFF) / 100f) - 1f;
        switch (code) {
            case NetCodec.ACT_SHOOT: if (team == 0) s.userShoot(charge, aim); else s.netShoot(charge, aim); break;
            case NetCodec.ACT_LOB: if (team == 0) s.userLob(charge, aim); else s.netLob(charge, aim); break;
            case NetCodec.ACT_PASS: {
                float jx = (arg & 0xFF) / 100f - 1f, jy = ((arg >> 8) & 0xFF) / 100f - 1f;
                if (team == 0) s.userPass(jx, jy); else s.netPass(jx, jy);
                break;
            }
            case NetCodec.ACT_TACKLE: if (team == 0) s.userTackle(); else s.netTackle(); break;
            case NetCodec.ACT_SWITCH: if (team == 0) s.userSwitch(); else s.netSwitch(); break;
            case NetCodec.ACT_DRIBBLE: if (team == 0) s.userDribble(); else s.netDribble(); break;
            case NetCodec.ACT_POWER: if (team == 0) s.usePower(0, arg); else s.netPower(arg); break;
            case NetCodec.ACT_DIVE: if (team == 0) s.keeperDive(arg); else s.netDive(arg); break;
            default: break;
        }
    }

    // ---------------- inbox ----------------

    private void drain() {
        String line;
        int guard = 0;
        while ((line = inbox.poll()) != null && guard++ < 400) {
            try { handle(line); } catch (Exception ignored) { }
        }
    }

    /** The last thing the relay said, in a few words: what the online screen shows under the card. */
    public String lastServerLine = "";

    /** True while the socket to the relay is open, so the screen can say connected or not. */
    public boolean socketOpen() { return link instanceof RelayLink && ((RelayLink) link).isOpen(); }

    private static boolean noise(String line) {
        return line.startsWith("FR ") || line.startsWith("A ") || line.startsWith("IN ")
                || line.startsWith("ACT ") || line.startsWith("H ") || line.startsWith("EV ");
    }

    private void handle(String line) {
        if (!noise(line)) lastServerLine = line.length() > 42 ? line.substring(0, 42) + "…" : line;
        if (line.startsWith("#ROOM ")) {
            String code = line.substring(6).trim();
            // A host that comes back to a different room must be told: the code on the screen
            // is the one the friend is typing.
            if (host && !roomCode.isEmpty() && !roomCode.equalsIgnoreCase(code)) {
                notifyProblem("انتهت الغرفة القديمة، وصار عندك كود جديد: " + code + ". أعطِه لصاحبك من جديد.");
            }
            // A guest asked for one room. If the relay answers with a different code it did not
            // put this phone in that room, and pretending otherwise hides a join that failed.
            if (!host && !askedCode.isEmpty() && !askedCode.equalsIgnoreCase(code)) {
                problem = "الغرفة " + askedCode + " مش موجودة أو انتهت. تأكد من الكود عند صاحبك.";
                state = DEAD;
                notifyProblem(problem);
                notifyState();
                return;
            }
            roomCode = code;
            joinedAt = now();
            lastHeardAt = now();
            autoTries = 0;
            if (problem.contains("الخادم ما رد") || problem.contains("انقطع الاتصال")) { problem = ""; notifyProblem(""); }
            if (!host && state == PLAYING) { resyncUntil = now() + 15000; send("RESYNC " + tick); }
            if (state == CONNECTING) state = WAITING;
            if (reconnecting) {
                reconnecting = false;
                if (problem.startsWith("انقطع الاتصال")) problem = "";
                notifyProblem("");
            }
            notifyState();
            return;
        }
        if (line.startsWith("#CFG ")) {
            String[] f = line.substring(5).trim().split(" ");
            if (f.length >= 3) {
                cfgSeed = parseLong(f[0]);
                cfgLen = parseInt(f[1]);
                cfgArena = parseInt(f[2]);
                haveCfg = true;
            }
            // both players asked for another match and the relay answered: open it
            if (host && rematchMine && rematchPeer) { rematchMine = false; rematchPeer = false; hostStart(); }
            notifyState();
            return;
        }
        if (line.startsWith("#PEER ")) {
            String what = line.substring(6).trim();
            lastHeardAt = now();
            if ("left".equals(what)) {
                peerPresent = false;
                if (state == PLAYING) {
                    if (peerMissingAt == 0) {
                        peerMissingAt = now();
                        problem = "انقطع اتصال الخصم، بانتظار عودته...";
                        notifyProblem(problem);
                    }
                } else if (state == READY || state == WAITING) {
                    state = WAITING;
                    peerReady = false;
                }
                notifyState();
            } else {
                peerPresent = true;
                peerMissingAt = 0;
                if (problem.startsWith("انقطع اتصال الخصم")) { problem = ""; notifyProblem(""); }
                send(NetCodec.hello(host, myName));
                if (state == WAITING) { state = READY; readyAt = now(); }
                if (!host && (state == WAITING || state == READY)) sendTeamNow();
                notifyState();
            }
            return;
        }
        if (line.startsWith("#ERR ")) {
            String m = line.substring(5).trim();
            // the relay lost our seat (a socket it did not see die): take it back instead of
            // leaving the screen on an error while the other phone waits for a ready that never comes
            if (m.contains("join first") && link != null && link.canResume() && state != IDLE && state != DEAD) {
                reconnecting = true;
                reconnectLeft = RECONNECT_TRIES;
                nextReconnectAt = now();
                problem = "انقطع الاتصال، جارٍ إعادة المحاولة...";
                notifyProblem(problem);
                notifyState();
                return;
            }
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
            // The relay may only be asleep: try again a couple of times before saying it is down.
            if ((state == CONNECTING || state == WAITING) && link != null && autoTries < AUTO_TRIES) {
                autoTries++;
                reconnecting = true;
                reconnectLeft = 1;
                nextReconnectAt = now() + 3000;
                problem = "الخادم ما رد بعد — عم نجرّب مرة تانية… (" + autoTries + "/" + AUTO_TRIES + ")";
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
        if (peerMissingAt > 0 && !line.startsWith("#PTS ")) {
            peerMissingAt = 0;
            if (problem.startsWith("انقطع اتصال الخصم")) { problem = ""; notifyProblem(""); }
        }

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
                if (state == WAITING) { state = READY; readyAt = now(); }
                // every hello is answered with the squad: after a reconnect the host has thrown
                // the old one away, and a guest that sends it once would leave it waiting forever
                if (!host) sendTeamNow();
                notifyState();
            }
            return;
        }

        if (line.startsWith("TEAM ")) {
            if (!host) return;
            peerTeam = NetCodec.decodeTeam(line.substring(5).trim());
            notifyState();
            return;
        }
        if (line.equals("RDY")) {
            if (!host) return;
            peerReady = true;
            notifyState();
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
            if (f.length >= 4) peerIn.put(parseInt(f[1]), new float[]{clampStick(parseF(f[2])), clampStick(parseF(f[3]))});
            return;
        }
        if (line.startsWith("RESYNC ")) {
            if (!host) return;
            int from = parseInt(line.substring(7).trim());
            ArrayList<String> out = new ArrayList<String>();
            for (String e : ackLog) {
                int t = parseInt(e.substring(0, Math.max(0, e.indexOf(' '))));
                if (t >= from) out.add(e);
            }
            for (int i = 0; i < out.size(); i += 100) {
                int n = Math.min(100, out.size() - i);
                StringBuilder sb = new StringBuilder("RA ").append(n);
                for (int j = 0; j < n; j++) sb.append(' ').append(out.get(i + j));
                send(sb.toString());
            }
            return;
        }

        if (line.startsWith("RA ")) {
            if (host) return;
            String[] f = line.split(" ");
            if (f.length < 3) return;
            int n = parseInt(f[1]);
            int idx = 2;
            for (int i = 0; i < n && idx + 6 < f.length; i++, idx += 7) {
                int t = parseInt(f[idx]);
                applied.put(t, new Ack(parseF(f[idx + 1]), parseF(f[idx + 2]), parseF(f[idx + 3]),
                                       parseF(f[idx + 4]), parseInt(f[idx + 5]), parseInt(f[idx + 6])));
                if (t > peerTick) peerTick = t;
            }
            replayShadow(20000);
            resyncUntil = 0;
            return;
        }

        if (line.startsWith("REMATCH")) {
            if (state != OVER) return;
            rematchPeer = true;
            notifyState();
            if (host && rematchMine) requestNewMatch();
            return;
        }

        if (line.startsWith("ACT ")) {
            if (!host) return;
            String[] f = line.split(" ");
            if (f.length >= 4) {
                int tgt = parseInt(f[1]);
                ArrayList<int[]> q = peerAct.get(tgt);
                if (q == null) { q = new ArrayList<int[]>(); peerAct.put(tgt, q); }
                q.add(new int[]{parseInt(f[2]), parseInt(f[3])});
            }
            return;
        }
        if (line.startsWith("#PTS ")) {
            String[] f = line.split(" ");
            if (f.length >= 2 && "1".equals(f[1])) {
                pointsKnown = true;
                pointsDelta = f.length > 2 ? parseInt(f[2]) : 0;
                pointsTotal = f.length > 3 ? parseInt(f[3]) : -1;
            } else {
                pointsKnown = false;
                pointsNote = "ما انحسبت النقاط";
            }
            notifyState();
            return;
        }

        if (line.startsWith("A ")) {
            if (host) return;
            String[] f = line.split(" ");
            if (f.length < 2) return;
            int n = parseInt(f[1]);
            for (int i = 0; i < n; i++) {
                int b = 2 + i * 7;
                if (b + 6 >= f.length) break;
                int t = parseInt(f[b]);
                applied.put(t, new Ack(parseF(f[b + 1]), parseF(f[b + 2]), parseF(f[b + 3]),
                                       parseF(f[b + 4]), parseInt(f[b + 5]), parseInt(f[b + 6])));
                if (t > peerTick) peerTick = t;
                Long sent = sentAt.remove(t);
                if (sent != null) {
                    long rtt = now() - sent.longValue();
                    if (rtt >= 0 && rtt < 4000) {
                        rttAvg = rttAvg == 0 ? rtt : (rttAvg * 3 + rtt) / 4;
                        // half the round trip is how late our input lands, plus two ticks of room
                        int want = (int) Math.round(rttAvg / 2.0 / (NetCodec.TICK * 1000.0)) + 2;
                        inputDelay = Math.max(INPUT_DELAY_MIN, Math.min(INPUT_DELAY_MAX, want));
                    }
                }
            }
            while (applied.size() > 600) applied.remove(applied.firstKey());
            return;
        }
        if (line.startsWith("H ")) {
            String[] f = line.split(" ");
            if (f.length >= 3) onPeerHash(parseInt(f[1]), parseLong(f[2]));
            return;
        }

        if (line.startsWith("FR ")) {
            if (host) return;
            NetCodec.Snap k = NetCodec.parseFrame(line);
            if (k == null) return;
            peerTick = k.tick;
            snapA = snapB; snapAAt = snapBAt;
            snapB = k; snapBAt = now();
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
            // The referee judges only a match it has finished itself. A phone that is still a
            // few acknowledgements behind when the whistle reaches it has not disagreed with
            // anybody, and voiding it would throw away a match both players just played out.
            replayShadow(20000);
            if (shadow != null && shadow.over) {
                boolean scoreOk = shadow.t[0].goals == g0 && shadow.t[1].goals == g1;
                boolean hashOk = f.length < 4 || shadow.hash() == parseLong(f[3]);
                if (!scoreOk || !hashOk) {
                    voidMatch("اختلفت نتيجة الجهازين — المباراة لاغية");
                    return;
                }
            }
            if (sim != null) { sim.t[0].goals = g0; sim.t[1].goals = g1; sim.over = true; }
            sendResult(g0, g1);
            state = OVER;
            notifyState();
            if (ui != null) ui.onMatchEnd(g0, g1);
            return;
        }

        if (line.startsWith("VOID")) {
            String why = line.length() > 5 ? NetCodec.dirty(line.substring(5).trim()) : "المباراة أُلغيت";
            if (state != VOID) { state = VOID; problem = why; notifyProblem(why); notifyState(); }
            return;
        }

        if (line.startsWith("BYE")) {
            peerPresent = false;
            if (state == PLAYING) voidMatch("الخصم أنهى المباراة");
            return;
        }
    }

    /** The guest hands the host its squad once, as soon as there is somebody to send it to. */
    /** Hands the host this phone's squad, every time a fresh seat asks for it. */
    private void sendTeamNow() {
        if (host || meta == null) return;
        if (myTeam == null) {
            Sim tmp = new Sim(1L, Sim.Arena.of(0));
            meta.buildMyTeam(tmp, 1);
            myTeam = NetCodec.fromSim(tmp, 1);
        }
        send("TEAM " + NetCodec.encodeTeam(myTeam));
        send("RDY");
    }

    private void ensureTeamSent() {
        // Sent once, and retried on every tick while it has not gone out: a guest that reaches
        // READY before its profile is ready must not leave the host waiting forever.
        if (host || myTeam != null || meta == null) return;
        Sim tmp = new Sim(1L, Sim.Arena.of(0));
        meta.buildMyTeam(tmp, 1);
        myTeam = NetCodec.fromSim(tmp, 1);
        send("TEAM " + NetCodec.encodeTeam(myTeam));
        send("RDY");
    }

    private void startGuestMatch(String line) {
        String[] f = line.split(" ");
        if (f.length < 7) return;
        try {
            int seed = parseInt(f[1]);
            int len = parseInt(f[2]);
            int arena = parseInt(f[3]);
            int kctl = parseInt(f[4]);
            int kmode = parseInt(f[5]);
            NetCodec.TeamSetup hostTeam = NetCodec.decodeTeam(f[6]);
            if (hostTeam == null) { voidMatch("بيانات المباراة غير مفهومة"); return; }
            if (haveCfg && (seed != (int) (cfgSeed & 0x7FFFFFFFL) || len != cfgLen || arena != cfgArena)) {
                voidMatch("إعدادات المباراة لا تطابق ما أرسله الخادم");
                return;
            }
            if (myTeam == null && meta != null) {
                Sim tmp = new Sim(seed, Sim.Arena.of(arena));
                meta.buildMyTeam(tmp, 1);
                myTeam = NetCodec.fromSim(tmp, 1);
            }
            matchSeed = seed; matchLen = len; matchArena = arena;

            // the referee: the same match, built the same way, never shown
            Sim sh = new Sim(seed, Sim.Arena.of(arena));
            NetCodec.applyTeam(sh, 0, hostTeam);
            NetCodec.applyTeam(sh, 1, myTeam);
            sh.matchLen = len;
            sh.extraLen = len >= 150 ? 45f : 30f;
            sh.userTarget = 0; sh.mods = 0;
            sh.keeperCtl = kctl == 1; sh.keeperMode = kmode;
            sh.netCtrl = true;
            sh.kickoff(0);
            shadow = sh;

            // the picture: the same squads, but moved only by the host's snapshots
            Sim pic = new Sim(seed, Sim.Arena.of(arena));
            NetCodec.applyTeam(pic, 0, hostTeam);
            NetCodec.applyTeam(pic, 1, myTeam);
            pic.matchLen = len;
            pic.extraLen = len >= 150 ? 45f : 30f;
            pic.keeperCtl = kctl == 1; pic.keeperMode = kmode;
            pic.kickoff(0);
            sim = pic;

            rematchMine = false; rematchPeer = false;
            tick = 0;
            peerTick = -1;
            state = PLAYING;
            playStartedAt = now();
            lastHeardAt = now();
            send("IN 0 0.00 0.00");
            notifyState();
            if (ui != null) ui.onMatchStart(sim);
        } catch (Exception e) {
            voidMatch("بيانات المباراة غير مفهومة");
        }
    }

    // ---------------- helpers ----------------

    private static float[] inputAt(TreeMap<Integer, float[]> m, int t) {
        Map.Entry<Integer, float[]> e = m.floorEntry(t);
        return e == null ? null : e.getValue();
    }

    private void send(String line) { NetLink l = link; if (l != null) l.send(line); }
    private void notifyState() { if (ui != null) ui.onStateChanged(); }
    private void notifyProblem(String t) { if (ui != null) ui.onProblem(t); }

    public String statusText() {
        if (state == VOID) return problem.isEmpty() ? "المباراة أُلغيت" : problem;
        if (!problem.isEmpty() && (state == DEAD || reconnecting)) return problem;
        switch (state) {
            case CONNECTING: {
                long s = connectAt == 0 ? 0 : (now() - connectAt) / 1000;
                if (s >= 3) return "الخادم عم يصحى من النوم… " + s + " ثانية";
                return "جارٍ الاتصال بالخادم...";
            }
            case WAITING: return host ? "غرفتك جاهزة، بانتظار صديقك يدخل بالكود" : "بانتظار بدء المباراة من المستضيف...";
            case READY: return host
                    ? (peerReady ? "الخصم معك، اضغط بدء المباراة" : "الخصم معك، بانتظار تجهيز فريقه...")
                    : "متصل، بانتظار بدء المباراة...";
            case PLAYING: return "مباراة جارية · النتيجة موثّقة";
            case OVER: return "انتهت المباراة";
            case DEAD: return problem.isEmpty() ? "انتهى الاتصال" : problem;
            default: return "اختر إنشاء غرفة أو الانضمام بكود";
        }
    }

    private static long now() { return System.currentTimeMillis(); }

    private static float parseF(String s) { try { return Float.parseFloat(s); } catch (Exception e) { return 0f; } }
    private static int parseInt(String s) { try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; } }
    private static long parseLong(String s) { try { return Long.parseLong(s.trim()); } catch (Exception e) { return 0L; } }
    private static float clampStick(float v) { return v < -1.5f ? -1.5f : v > 1.5f ? 1.5f : v; }

    static String round2(float v) {
        int i = Math.round(v * 100f);
        int a = Math.abs(i);
        return (i < 0 ? "-" : "") + (a / 100) + "." + (a % 100 < 10 ? "0" : "") + (a % 100);
    }

    /** The number the wire will carry, so both phones step the exact same value. */
    static float round2f(float v) { return Math.round(v * 100f) / 100f; }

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

    public static int codeLength() { return 6; }
}
