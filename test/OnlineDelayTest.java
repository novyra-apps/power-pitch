package ppitch;

/**
 * The guest's input delay is measured, not guessed: it follows the round trip, and a match played
 * while it changes still agrees on both phones. A fixed delay made the guest feel late on a slow
 * link and needlessly slow on a fast one.
 */
public class OnlineDelayTest {

    static final String URL = System.getProperty("relay", "ws://127.0.0.1:8080/ws");
    static int pass = 0, fail = 0;
    static void check(boolean ok, String what) {
        if (ok) { pass++; System.out.println("ok   " + what); }
        else { fail++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) throws Exception {
        Meta hm = new Meta(new Meta.MemKV()), gm = new Meta(new Meta.MemKV());
        OnlineSession host = new OnlineSession(), guest = new OnlineSession();
        host.bind(new OnlineTest.Rec(), hm);
        host.host(URL, "وكيل أ");
        long t0 = System.currentTimeMillis();
        while (host.roomCode.isEmpty() && System.currentTimeMillis() - t0 < 20000) { host.tick(1f / 60f); Thread.sleep(20); }
        check(!host.roomCode.isEmpty(), "the room is open (" + host.roomCode + ")");
        guest.bind(new OnlineTest.Rec(), gm);
        guest.join(URL, host.roomCode, "وكيل ب");
        OnlineTest.pump(host, guest, 400, 10);
        host.hostStart();
        OnlineTest.pump(host, guest, 120, 5);
        Sim s = host.sim();
        check(s != null && host.state == OnlineSession.PLAYING, "the match is running");

        s.matchLen = 10f;
        if (guest.shadow() != null) guest.shadow().matchLen = 10f;
        if (guest.sim() != null) guest.sim().matchLen = 10f;

        int frames = 0, seen = 0;
        while (frames++ < 3000 && host.state == OnlineSession.PLAYING) {
            OnlineMatchTest.hostPlay(host, s);
            guest.setStick(0.6f, 0.1f);
            OnlineTest.pump(host, guest, 1, 16);
            if (frames == 600) {
                seen = guest.inputDelay();
                System.out.println("     after ten seconds: delay " + seen + " ticks, round trip " + guest.roundTripMs() + " ms");
                check(seen >= OnlineSession.INPUT_DELAY_MIN && seen <= OnlineSession.INPUT_DELAY_MAX,
                        "the delay is inside the allowed range (" + seen + ")");
            }
        }
        OnlineTest.pump(host, guest, 300, 10);
        check(seen > 0, "the guest measured its own delay");
        // the point is the agreement, not the final whistle: a match played while the delay moves
        // must still leave both phones holding the same match
        check(guest.state != OnlineSession.VOID, "the match was never voided while the delay changed (" + guest.problem + ")");
        check(guest.verified() && host.verified(), "both phones still agree on the match (host " + host.problem + " · guest " + guest.problem + ")");
        check(Math.abs(guest.shadow().time - s.time) < 2f, "the referee is still with the host (" + guest.shadow().time + " vs " + s.time + ")");

        host.leave(); guest.leave();
        System.out.println("OnlineDelayTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
