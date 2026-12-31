package ppitch;

/**
 * One player walks out of a started match. The relay waits a little, then counts the match with
 * the seat that stayed as the winner: leaving must never be cheaper than losing.
 */
public class OnlineAbandonTest {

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
        while (host.roomCode.isEmpty() && System.currentTimeMillis() - t0 < 15000) { host.tick(1f / 60f); Thread.sleep(20); }
        check(!host.roomCode.isEmpty(), "the room is open (" + host.roomCode + ")");
        guest.bind(new OnlineTest.Rec(), gm);
        guest.join(URL, host.roomCode, "وكيل ب");
        OnlineTest.pump(host, guest, 400, 10);
        host.hostStart();
        OnlineTest.pump(host, guest, 120, 5);
        check(host.state == OnlineSession.PLAYING, "the match started");

        System.out.println("     ... the guest walks out");
        guest.leave();                       // the socket closes, exactly like quitting the app
        OnlineTest.pump(host, null, 3200, 10);   // thirty-two seconds: the relay waits twenty-five

        check(host.pointsKnown, "the relay counted the abandoned match (" + host.pointsNote + ")");
        check(host.pointsDelta == 25, "the player who stayed is paid the win (+" + host.pointsDelta + ")");
        System.out.println("     host points: " + host.pointsDelta + " → " + host.pointsTotal);

        host.leave();
        System.out.println("OnlineAbandonTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
