package ppitch;

/**
 * The scenario a player actually hits: the guest joins, the host sits on the lobby screen for a
 * minute without touching anything, and only then presses start. The match has to begin.
 *
 *   java -cp out/eng:out/test -Drelay=wss://... ppitch.OnlineIdleTest
 */
public class OnlineIdleTest {

    static int pass = 0, fail = 0;

    static void check(boolean ok, String what) {
        if (ok) { pass++; System.out.println("ok   " + what); }
        else { fail++; System.out.println("FAIL " + what); }
    }

    static String URL = System.getProperty("relay", "ws://127.0.0.1:8080/ws");
    static final long IDLE_MS = Long.getLong("idleMs", 60000L);

    static class Rec implements OnlineSession.Ui {
        public void onStateChanged() {}
        public void onMatchStart(Sim sim) {}
        public void onEvent(Sim.Ev e) {}
        public void onMatchEnd(int g0, int g1) {}
        public void onProblem(String text) { System.out.println("     problem: " + text); }
    }

    static void pump(OnlineSession a, OnlineSession b, int rounds, int ms) throws Exception {
        for (int i = 0; i < rounds; i++) {
            a.tick(1f / 60f);
            if (b != null) b.tick(1f / 60f);
            Thread.sleep(ms);
        }
    }

    public static void main(String[] a) throws Exception {
        Meta meta = new Meta(new Meta.MemKV());
        OnlineSession host = new OnlineSession(), guest = new OnlineSession();
        host.bind(new Rec(), meta);
        guest.bind(new Rec(), meta);

        host.host(URL, "المستضيف");
        long t0 = System.currentTimeMillis();
        while (host.roomCode.isEmpty() && System.currentTimeMillis() - t0 < 20000) { host.tick(1f / 60f); Thread.sleep(20); }
        check(!host.roomCode.isEmpty(), "the room opened with a code (" + host.roomCode + ")");
        String code = host.roomCode;
        if (code.isEmpty()) { System.out.println("OnlineIdleTest: " + pass + " passed, " + (fail + 1) + " failed"); System.exit(1); }

        guest.join(URL, code, "الضيف");
        pump(host, guest, 300, 10);
        check(host.state == OnlineSession.READY, "host sees the guest arrive");
        check(host.peerReady, "host has the guest's squad");
        check(code.equals(host.roomCode), "the code on the host's screen did not change");

        System.out.println("     sitting still for " + (IDLE_MS / 1000) + " s, nobody sends anything...");
        long idleStart = System.currentTimeMillis();
        while (System.currentTimeMillis() - idleStart < IDLE_MS) {
            host.tick(1f / 60f);
            guest.tick(1f / 60f);
            Thread.sleep(100);
        }
        check(code.equals(host.roomCode), "after " + (IDLE_MS / 1000) + " s the code is still " + code);
        check(host.state == OnlineSession.READY, "the host is still ready to start (state " + host.state + ")");
        check(guest.state == OnlineSession.READY, "the guest is still in the room (state " + guest.state + ")");

        host.hostStart();
        pump(host, guest, 300, 10);
        check(host.state == OnlineSession.PLAYING, "the host's match started (state " + host.state + ")");
        check(guest.state == OnlineSession.PLAYING, "the guest's match started (state " + guest.state + ")");
        check(host.sim() != null && guest.sim() != null, "both phones have a pitch");

        pump(host, guest, 120, 10);
        check(host.sim() != null && host.sim().t[0] != null, "the ball is in play after the start");

        host.leave();
        guest.leave();
        System.out.println("OnlineIdleTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
