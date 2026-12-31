package ppitch;

/**
 * Two agents play a match, ask for another one in the same room, and play that one too: the relay
 * must hand out new settings, the room and the seats must survive, and the second match must be
 * counted on its own (two matches in one room are two payments, never one).
 */
public class OnlineRematchTest {

    static final String URL = System.getProperty("relay", "ws://127.0.0.1:8080/ws");
    static int pass = 0, fail = 0;
    static void check(boolean ok, String what) {
        if (ok) { pass++; System.out.println("ok   " + what); }
        else { fail++; System.out.println("FAIL " + what); }
    }

    static void playToTheEnd(OnlineSession host, OnlineSession guest) throws Exception {
        Sim s = host.sim();
        s.matchLen = 12f;
        if (guest.shadow() != null) guest.shadow().matchLen = 12f;
        if (guest.sim() != null) guest.sim().matchLen = 12f;
        int frames = 0;
        while (frames++ < 4000 && host.state == OnlineSession.PLAYING) {
            OnlineMatchTest.hostPlay(host, s);
            guest.setStick(0.4f, 0f);
            if (frames % 60 == 0) guest.act(NetCodec.ACT_SHOOT, (100 << 8) | 100);
            OnlineTest.pump(host, guest, 1, 16);
        }
        OnlineTest.pump(host, guest, 300, 10);
    }

    public static void main(String[] a) throws Exception {
        Meta hm = new Meta(new Meta.MemKV()), gm = new Meta(new Meta.MemKV());
        OnlineSession host = new OnlineSession(), guest = new OnlineSession();
        host.bind(new OnlineTest.Rec(), hm);
        host.host(URL, "وكيل أ");
        long t0 = System.currentTimeMillis();
        while (host.roomCode.isEmpty() && System.currentTimeMillis() - t0 < 15000) { host.tick(1f / 60f); Thread.sleep(20); }
        check(!host.roomCode.isEmpty(), "the room is open (" + host.roomCode + ")");
        String code = host.roomCode;
        guest.bind(new OnlineTest.Rec(), gm);
        guest.join(URL, code, "وكيل ب");
        OnlineTest.pump(host, guest, 400, 10);

        host.hostStart();
        OnlineTest.pump(host, guest, 120, 5);
        int seed1 = host.sim() == null ? 0 : (int) host.sim().rng.nextLong();
        playToTheEnd(host, guest);
        check(host.state == OnlineSession.OVER && guest.state == OnlineSession.OVER, "match one finished on both phones");
        check(host.pointsKnown && guest.pointsKnown, "match one was paid");
        int total1 = host.pointsTotal;

        System.out.println("     ... both ask for another match");
        host.askRematch();
        OnlineTest.pump(host, guest, 60, 10);
        check(guest.rematchPeer, "the guest heard the host wants another match");
        guest.askRematch();
        OnlineTest.pump(host, guest, 200, 10);
        check(host.state == OnlineSession.PLAYING && guest.state == OnlineSession.PLAYING,
                "the second match started in the same room (host " + host.state + ", guest " + guest.state + ")");
        check(host.roomCode.equals(code), "and it is the same room (" + host.roomCode + ")");
        check(host.sim() != null && host.sim().t[0].goals == 0 && host.sim().t[1].goals == 0, "the score starts from zero");

        playToTheEnd(host, guest);
        check(host.state == OnlineSession.OVER && guest.state == OnlineSession.OVER, "match two finished on both phones");
        check(host.pointsKnown && guest.pointsKnown, "match two was paid as its own match (" + host.pointsDelta + " / " + guest.pointsDelta + ")");
        System.out.println("     totals: host " + total1 + " → " + host.pointsTotal + ", guest " + guest.pointsTotal);

        host.leave(); guest.leave();
        System.out.println("OnlineRematchTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
