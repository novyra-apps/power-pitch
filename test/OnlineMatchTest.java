package ppitch;

import java.lang.reflect.Field;
import java.net.Socket;

/**
 * Two agents play a whole online match against a real relay: room, join, start, both halves,
 * the final whistle, the referee's agreement and the points the relay pays.
 *
 * The match is shortened to twenty seconds of game time so a test can be watched end to end;
 * everything else (kick-off, half time, second half, full time, the two reports, the points)
 * is the real path. With -Ddrop=true the guest's socket is cut for a few seconds mid-match.
 *
 *   java -cp out/test -Drelay=wss://... -Ddrop=true ppitch.OnlineMatchTest
 */
public class OnlineMatchTest {

    static final String URL = System.getProperty("relay", "ws://127.0.0.1:8080/ws");
    static final boolean DROP = Boolean.getBoolean("drop");
    static int pass = 0, fail = 0;
    static void check(boolean ok, String what) {
        if (ok) { pass++; System.out.println("ok   " + what); }
        else { fail++; System.out.println("FAIL " + what); }
    }

    static void cut(OnlineSession s) throws Exception {
        Field lf = OnlineSession.class.getDeclaredField("link");
        lf.setAccessible(true);
        Object link = lf.get(s);
        Field sf = link.getClass().getDeclaredField("socket");
        sf.setAccessible(true);
        Socket sock = (Socket) sf.get(link);
        if (sock != null) sock.close();
    }

    /** The host's own hands: carry the ball at the goal and shoot. */
    static void hostPlay(OnlineSession net, Sim s) {
        if (s == null || s.over) return;
        if (s.pause > 0 || s.kickoffPause) { s.moveX = 0; s.moveY = 0; return; }
        Sim.Player p = s.active;
        if (p == null) return;
        float gx = s.goalX(0), gy = Sim.GOAL_Y;
        if (s.ball.owner == p) {
            float dx = gx - p.x, dy = gy - p.y;
            float d = Math.max(0.1f, (float) Math.sqrt(dx * dx + dy * dy));
            s.moveX = dx / d; s.moveY = dy / d;
            // the host's button goes through the session, so the guest's referee sees it too
            if (d < 30f) net.hostAct(NetCodec.ACT_SHOOT, (100 << 8) | 100);
        } else {
            float dx = s.ball.x - p.x, dy = s.ball.y - p.y;
            float d = Math.max(0.1f, (float) Math.sqrt(dx * dx + dy * dy));
            s.moveX = dx / d; s.moveY = dy / d;
        }
    }

    public static void main(String[] a) throws Exception {
        System.out.println("relay: " + URL + (DROP ? "  (with a mid-match drop)" : ""));

        Meta hm = new Meta(new Meta.MemKV()), gm = new Meta(new Meta.MemKV());
        OnlineTest.Rec hr = new OnlineTest.Rec(), gr = new OnlineTest.Rec();
        OnlineSession host = new OnlineSession(), guest = new OnlineSession();
        host.bind(hr, hm);
        host.host(URL, "وكيل أ");
        long t0 = System.currentTimeMillis();
        while (host.roomCode.isEmpty() && System.currentTimeMillis() - t0 < 15000) { host.tick(1f / 60f); Thread.sleep(20); }
        check(!host.roomCode.isEmpty(), "the room is open (" + host.roomCode + ")");
        if (host.roomCode.isEmpty()) { System.out.println("OnlineMatchTest: " + pass + " passed, " + fail + " failed"); System.exit(1); }
        guest.bind(gr, gm);
        guest.join(URL, host.roomCode, "وكيل ب");
        OnlineTest.pump(host, guest, 400, 10);
        check(host.state == OnlineSession.READY && host.peerReady, "the guest is in and ready (" + host.statusText() + ")");
        System.out.println("     host device " + hm.deviceId().substring(0, 8) + "…, guest device " + gm.deviceId().substring(0, 8) + "…");

        host.hostStart();
        OnlineTest.pump(host, guest, 120, 5);
        Sim s = host.sim();
        check(host.state == OnlineSession.PLAYING && guest.state == OnlineSession.PLAYING, "the match is running on both phones");
        if (s == null) { System.out.println("OnlineMatchTest: no match"); System.exit(1); }
        // twenty seconds of football, both halves, on all three copies
        s.matchLen = 20f;
        if (guest.shadow() != null) guest.shadow().matchLen = 20f;
        if (guest.sim() != null) guest.sim().matchLen = 20f;

        boolean dropped = false;
        int frames = 0;
        while (frames++ < 4200 && host.state == OnlineSession.PLAYING) {
            hostPlay(host, s);
            // the guest: chase the ball on its picture and let one fly now and then
            Sim pic = guest.sim();
            if (pic != null && pic.ball != null && pic.t[1].p.length > 0) {
                Sim.Player mine = pic.netActive != null ? pic.netActive : pic.t[1].p[0];
                float dx = pic.ball.x - mine.x, dy = pic.ball.y - mine.y;
                float d = Math.max(0.1f, (float) Math.sqrt(dx * dx + dy * dy));
                guest.setStick(dx / d, dy / d);
                if (frames % 45 == 0) guest.act(NetCodec.ACT_SHOOT, (100 << 8) | 100);
                if (frames % 150 == 0) guest.act(NetCodec.ACT_POWER, 0);
            }
            if (DROP && !dropped && frames > 260) { dropped = true; System.out.println("     ... cutting the guest's socket mid-match"); cut(guest); }
            OnlineTest.pump(host, guest, 1, 16);
        }
        System.out.println("     final score on the host: " + s.t[0].goals + "-" + s.t[1].goals
                + " · shadow " + (guest.shadow() == null ? "?" : guest.shadow().t[0].goals + "-" + guest.shadow().t[1].goals)
                + " · time " + Math.round(s.time) + "s · over " + s.over);

        OnlineTest.pump(host, guest, 300, 10);
        check(host.state == OnlineSession.OVER, "the host reached full time (state " + host.state + " · " + host.problem + ")");
        check(guest.state == OnlineSession.OVER, "the guest reached full time (state " + guest.state + " · " + guest.problem + ")");
        check(host.pointsKnown, "the host was paid (" + host.pointsNote + ")");
        check(guest.pointsKnown, "the guest was paid (" + guest.pointsNote + ")");
        boolean decided = s.t[0].goals != s.t[1].goals;
        if (decided) {
            check((host.pointsDelta == 25 && guest.pointsDelta == -15) || (host.pointsDelta == -15 && guest.pointsDelta == 25),
                    "the winner got +25 and the loser -15 (host " + host.pointsDelta + ", guest " + guest.pointsDelta + ")");
        } else {
            check(host.pointsDelta == 0 && guest.pointsDelta == 0, "a draw pays nothing (host " + host.pointsDelta + ", guest " + guest.pointsDelta + ")");
        }
        System.out.println("     points: host " + host.pointsDelta + " → " + host.pointsTotal + ", guest " + guest.pointsDelta + " → " + guest.pointsTotal);
        System.out.println("     devices: " + hm.deviceId() + " " + gm.deviceId());

        host.leave(); guest.leave();
        System.out.println("OnlineMatchTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
