package ppitch;

import java.lang.reflect.Field;
import java.net.Socket;

/**
 * The thing that happens on a real phone: the guest's socket dies after it joined, and the
 * match must still start. The guest has to take its seat back on its own, and the host has to
 * end up with the guest's squad and the start button, without anybody pressing anything again.
 *
 *   node server/server.js &
 *   java -cp out/test -Drelay=ws://127.0.0.1:8080/ws ppitch.OnlineReconnectTest
 */
public class OnlineReconnectTest {

    static int pass = 0, fail = 0;
    static void check(boolean ok, String what) {
        if (ok) { pass++; System.out.println("ok   " + what); }
        else { fail++; System.out.println("FAIL " + what); }
    }

    static boolean startButton(OnlineSession o) { return o.state == OnlineSession.READY && o.host && o.peerReady; }

    /** Cuts the guest's TCP connection under it, the way a lost network does. */
    static void cut(OnlineSession s) throws Exception {
        Field lf = OnlineSession.class.getDeclaredField("link");
        lf.setAccessible(true);
        Object link = lf.get(s);
        Field sf = link.getClass().getDeclaredField("socket");
        sf.setAccessible(true);
        Socket sock = (Socket) sf.get(link);
        if (sock != null) sock.close();
    }

    public static void main(String[] a) throws Exception {
        OnlineTest.Pair p = OnlineTest.ready();
        if (p == null) { System.out.println("OnlineReconnectTest: could not open a room"); System.exit(1); }
        check(startButton(p.host), "the start button is there before the drop");

        cut(p.guest);
        System.out.println("     ... the guest's socket is gone, waiting for it to come back");
        OnlineTest.pump(p.host, p.guest, 1200, 10);   // twelve seconds: the gap is five

        check(p.guest.state != OnlineSession.DEAD, "the guest did not die (state " + p.guest.state + " · " + p.guest.problem + ")");
        check(p.guest.socketOpen(), "the guest has a socket again");
        check(p.host.peerReady, "the host still has the guest's squad (" + p.host.statusText() + ")");
        check(startButton(p.host), "the host still has the start button");

        p.host.hostStart();
        OnlineTest.pump(p.host, p.guest, 120, 5);
        check(p.host.state == OnlineSession.PLAYING && p.guest.state == OnlineSession.PLAYING,
                "and the match starts after the drop (host " + p.host.state + ", guest " + p.guest.state + ")");

        // the other side of the same coin: the host's phone goes to the background and its
        // socket dies. It must take its own room back, and the guest must keep waiting for it.
        OnlineTest.Pair q = OnlineTest.ready();
        if (q == null) { check(false, "a second room for the host drop"); return; }
        cut(q.host);
        System.out.println("     ... the host's socket is gone, waiting for it to come back");
        OnlineTest.pump(q.host, q.guest, 1200, 10);

        check(q.host.socketOpen(), "the host has a socket again");
        check(!q.guest.roomGone(), "the guest still has its room (it did not give up)");
        check(startButton(q.host), "the host has its room and the start button back (" + q.host.statusText() + ")");
        q.host.hostStart();
        OnlineTest.pump(q.host, q.guest, 120, 5);
        check(q.host.state == OnlineSession.PLAYING && q.guest.state == OnlineSession.PLAYING,
                "and a match starts after the host came back (host " + q.host.state + ", guest " + q.guest.state + ")");
        q.host.leave(); q.guest.leave();

        p.host.leave(); p.guest.leave();
        System.out.println("OnlineReconnectTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
