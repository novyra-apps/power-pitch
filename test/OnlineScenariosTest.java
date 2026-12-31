package ppitch;

import java.lang.reflect.Field;
import java.net.Socket;

/**
 * The situations two real phones get into, played out with the client's own code against a real
 * relay: the plain handshake, the host dropping, the host dropping before the guest arrives, a
 * second guest on the same code, two rooms from one phone, and the guest dropping after it joined.
 *
 *   java -cp out/test -Drelay=wss://power-pitch-relay.onrender.com/ws ppitch.OnlineScenariosTest
 */
public class OnlineScenariosTest {

    static final String URL = System.getProperty("relay", "ws://127.0.0.1:8080/ws");
    static int pass = 0, fail = 0;
    static void check(boolean ok, String what) {
        if (ok) { pass++; System.out.println("ok   " + what); }
        else { fail++; System.out.println("FAIL " + what); }
    }
    static boolean startButton(OnlineSession o) { return o.state == OnlineSession.READY && o.host && o.peerReady; }

    static void cut(OnlineSession s) throws Exception {
        Field lf = OnlineSession.class.getDeclaredField("link");
        lf.setAccessible(true);
        Object link = lf.get(s);
        Field sf = link.getClass().getDeclaredField("socket");
        sf.setAccessible(true);
        Socket sock = (Socket) sf.get(link);
        if (sock != null) sock.close();
    }

    static class Pair {
        Meta hm = new Meta(new Meta.MemKV()), gm = new Meta(new Meta.MemKV());
        OnlineTest.Rec hr = new OnlineTest.Rec(), gr = new OnlineTest.Rec();
        OnlineSession h = new OnlineSession(), g = new OnlineSession();
        String code = "";
    }

    /** A host with a room open, exactly as the lobby does it. */
    static Pair openHost() throws Exception {
        Pair p = new Pair();
        p.h.bind(p.hr, p.hm);
        p.h.host(URL, "المضيف");
        long t0 = System.currentTimeMillis();
        while (p.h.roomCode.isEmpty() && System.currentTimeMillis() - t0 < 15000) { p.h.tick(1f / 60f); Thread.sleep(20); }
        p.code = p.h.roomCode;
        return p;
    }

    static void join(Pair p, OnlineSession guest, OnlineTest.Rec rec, Meta m, String name) {
        guest.bind(rec, m);
        guest.join(URL, p.code, name);
    }

    public static void main(String[] a) throws Exception {
        System.out.println("relay: " + URL);

        // ---- 1. the plain handshake
        System.out.println("\n== 1. host opens a room, guest joins by its code");
        Pair p = openHost();
        check(!p.code.isEmpty(), "1. the host has a room code (" + p.code + ")");
        join(p, p.g, p.gr, p.gm, "الضيف");
        OnlineTest.pump(p.h, p.g, 400, 10);
        check(startButton(p.h), "1. the host's start button appears (" + p.h.statusText() + ")");
        check(p.g.state == OnlineSession.READY, "1. the guest is ready too (" + p.g.statusText() + ")");

        // ---- 2. the host drops after the guest joined
        System.out.println("\n== 2. the host's socket dies after the guest joined");
        cut(p.h);
        OnlineTest.pump(p.h, p.g, 200, 10);
        check(!p.g.roomGone(), "2. the guest did not give the room up (" + p.g.statusText() + ")");
        check(p.g.state == OnlineSession.WAITING || p.g.state == OnlineSession.READY, "2. the guest is waiting for the host (state " + p.g.state + ")");
        OnlineTest.pump(p.h, p.g, 1000, 10);
        check(p.h.socketOpen(), "2. the host is connected again");
        check(p.h.roomCode.equals(p.code), "2. the host has the same room back (" + p.h.roomCode + ")");
        check(startButton(p.h), "2. the host has the start button again (" + p.h.statusText() + ")");
        check(p.g.state != OnlineSession.DEAD, "2. the guest survived the host's drop (" + p.g.statusText() + ")");

        // ---- 3. the host is away before the guest arrives (phone in the background)
        System.out.println("\n== 3. the host is away for 30 s while the guest joins");
        Pair q = openHost();
        check(!q.code.isEmpty(), "3. the host opened a room first (" + q.code + ")");
        cut(q.h);
        join(q, q.g, q.gr, q.gm, "الضيف");
        for (int i = 0; i < 300; i++) { q.g.tick(1f / 60f); Thread.sleep(10); }   // 30 s, host not ticking
        check(q.g.state != OnlineSession.DEAD && !q.g.roomGone(), "3. the guest is still in the room after 30 s (" + q.g.statusText() + ")");
        OnlineTest.pump(q.h, q.g, 1000, 10);
        check(q.h.socketOpen() && q.h.roomCode.equals(q.code), "3. the host came back to its own room (" + q.h.roomCode + ")");
        check(startButton(q.h), "3. and the start button is there (" + q.h.statusText() + ")");
        check(q.g.state == OnlineSession.READY, "3. the guest is ready (" + q.g.statusText() + ")");

        // ---- 4. a second guest on the same code
        System.out.println("\n== 4. a second guest tries the same code");
        Meta m3 = new Meta(new Meta.MemKV());
        OnlineTest.Rec r3 = new OnlineTest.Rec();
        OnlineSession g2 = new OnlineSession();
        g2.bind(r3, m3);
        g2.join(URL, q.code, "ضيف تاني");
        OnlineTest.pump(q.h, g2, 200, 10);
        check(g2.state == OnlineSession.DEAD || !g2.problem.isEmpty(), "4. the second guest is refused (" + g2.problem + ")");
        check(startButton(q.h), "4. the first guest is untouched (" + q.h.statusText() + ")");
        g2.leave();

        // ---- 5. two rooms at the same time from one phone
        System.out.println("\n== 5. the same phone opens two rooms");
        Pair r = openHost();
        check(!r.code.isEmpty() && !r.code.equals(q.code), "5. a second, different code (" + r.code + ")");
        join(r, r.g, r.gr, r.gm, "ضيف الغرفة التانية");
        OnlineTest.pump(r.h, r.g, 400, 10);
        check(startButton(r.h), "5. the second room works on its own (" + r.h.statusText() + ")");
        check(startButton(q.h), "5. and the first room is still fine (" + q.h.statusText() + ")");

        // ---- 6. the guest drops after joining, before the start
        System.out.println("\n== 6. the guest's socket dies before the start");
        cut(r.g);
        OnlineTest.pump(r.h, r.g, 200, 10);
        check(r.h.state == OnlineSession.WAITING || r.h.state == OnlineSession.READY, "6. the host keeps the room (state " + r.h.state + ")");
        OnlineTest.pump(r.h, r.g, 1000, 10);
        check(r.g.socketOpen(), "6. the guest is back");
        check(startButton(r.h), "6. the host has the button again (" + r.h.statusText() + ")");

        for (Pair x : new Pair[]{p, q, r}) { x.h.leave(); x.g.leave(); }
        System.out.println("\nOnlineScenariosTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
