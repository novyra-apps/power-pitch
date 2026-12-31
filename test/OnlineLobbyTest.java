package ppitch;

/**
 * The lobby handshake, with the client's own code on both sides: one phone opens a room, the
 * other joins by its code, and the host's screen must end up with the start button on it.
 *
 *   node server/server.js &
 *   java -cp out/test -Drelay=ws://127.0.0.1:8080/ws ppitch.OnlineLobbyTest
 *
 * The button is drawn from one predicate in GameView; it is repeated here so a break in the
 * handshake fails a test instead of waiting for somebody to try two phones by hand.
 */
public class OnlineLobbyTest {

    static final String URL = System.getProperty("relay", "ws://127.0.0.1:8080/ws");
    static int pass = 0, fail = 0;
    static void check(boolean ok, String what) {
        if (ok) { pass++; System.out.println("ok   " + what); }
        else { fail++; System.out.println("FAIL " + what); }
    }

    /** drawOnlineLobby(): the start button needs a ready host and a squad from the guest. */
    static boolean startButton(OnlineSession o) { return o.state == OnlineSession.READY && o.host && o.peerReady; }

    public static void main(String[] a) throws Exception {
        OnlineTest.Rec hRec = new OnlineTest.Rec(), gRec = new OnlineTest.Rec();
        Meta hostMeta = new Meta(new Meta.MemKV());
        Meta guestMeta = new Meta(new Meta.MemKV());
        guestMeta.kv.put("sqn", 10); guestMeta.kv.put("form", 2); guestMeta.kv.put("kitSel", 3);

        OnlineSession host = new OnlineSession();
        OnlineSession guest = new OnlineSession();
        host.bind(hRec, hostMeta);
        host.host(URL, "أحمد");
        long t0 = System.currentTimeMillis();
        while (host.roomCode.isEmpty() && System.currentTimeMillis() - t0 < 15000) { host.tick(1f / 60f); Thread.sleep(20); }
        check(!host.roomCode.isEmpty(), "the relay handed out a room code (" + host.roomCode + ")");
        if (host.roomCode.isEmpty()) { System.out.println("OnlineLobbyTest: " + pass + " passed, " + fail + " failed"); System.exit(1); }
        check(!startButton(host), "no start button before anybody joins");

        guest.bind(gRec, guestMeta);
        guest.join(URL, host.roomCode, "الخصم");
        OnlineTest.pump(host, guest, 400, 10);

        check(host.state == OnlineSession.READY, "the host sees the guest arrive (state " + host.state + ", " + host.statusText() + ")");
        check(host.peerReady, "the host heard the guest is ready (" + host.statusText() + ")");
        check(startButton(host), "the host's screen has the start button");
        check(!startButton(guest), "the guest never gets a start button");
        check("الخصم".equals(host.peerName), "the host shows the guest's name (" + host.peerName + ")");

        host.leave(); guest.leave();
        System.out.println("OnlineLobbyTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
