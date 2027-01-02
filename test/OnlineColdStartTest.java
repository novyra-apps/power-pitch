package ppitch;

/**
 * The relay sleeps when nobody plays, and a sleeping relay does not answer at all for a while.
 * A first connection must keep trying instead of declaring the online mode broken.
 *
 * Point this at a port nothing listens on and it behaves like a relay that is not there yet.
 */
public class OnlineColdStartTest {

    static final String URL = System.getProperty("relay", "ws://127.0.0.1:9/ws");
    static int pass = 0, fail = 0;
    static void check(boolean ok, String what) {
        if (ok) { pass++; System.out.println("ok   " + what); }
        else { fail++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) throws Exception {
        Meta m = new Meta(new Meta.MemKV());
        OnlineSession s = new OnlineSession();
        s.bind(new OnlineTest.Rec(), m);
        s.host(URL, "وكيل أ");

        long t0 = System.currentTimeMillis();
        while (System.currentTimeMillis() - t0 < 20000) { s.tick(1f / 60f); Thread.sleep(50); }

        check(s.connectTries() >= 1, "the phone tried again instead of giving up on the first refusal (" + s.connectTries() + ")");
        check(s.state == OnlineSession.DEAD, "and only then says the relay is unreachable (state " + s.state + ")");
        check(!s.problem.isEmpty(), "with a reason on the screen (" + s.problem + ")");
        s.leave();
        System.out.println("OnlineColdStartTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
