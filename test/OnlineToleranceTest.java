package ppitch;

import java.lang.reflect.Field;
import java.net.Socket;

/**
 * A silent opponent must not end a match quickly any more: the host keeps the match alive well
 * past the twenty seconds it used to allow, and only then gives up.
 */
public class OnlineToleranceTest {

    static final String URL = System.getProperty("relay", "ws://127.0.0.1:8080/ws");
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
        check(host.state == OnlineSession.PLAYING, "the match started");

        System.out.println("     ... the guest goes silent; the host keeps waiting");
        cut(guest);
        // sixty seconds with the guest frozen: twice the old limit, two thirds of the new one
        for (int i = 0; i < 6000 && host.state == OnlineSession.PLAYING; i++) { host.tick(1f / 60f); Thread.sleep(10); }
        check(host.state == OnlineSession.PLAYING, "the host still has the match after a minute of silence (state " + host.state + " · " + host.problem + ")");
        System.out.println("     host says: " + host.statusText());

        host.leave(); guest.leave();
        System.out.println("OnlineToleranceTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
