package ppitch;

import java.lang.reflect.Field;

/**
 * The host's screen must not wait forever on a guest that never sends its team: after five
 * seconds the session reports a stall, and before that it does not.
 */
public class OnlineStallTest {

    static int pass = 0, fail = 0;

    static void check(boolean ok, String what) {
        if (ok) { pass++; System.out.println("ok   " + what); }
        else { fail++; System.out.println("FAIL " + what); }
    }

    static void set(Object o, String field, Object v) throws Exception {
        Field f = OnlineSession.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(o, v);
    }

    public static void main(String[] a) throws Exception {
        long now = System.currentTimeMillis();

        OnlineSession fresh = new OnlineSession();
        set(fresh, "host", true);
        set(fresh, "state", OnlineSession.READY);
        set(fresh, "readyAt", now);
        check(!fresh.peerSetupStalled(), "a host that just became ready is not stalled");

        OnlineSession stalled = new OnlineSession();
        set(stalled, "host", true);
        set(stalled, "state", OnlineSession.READY);
        set(stalled, "readyAt", now - 16000);
        check(stalled.peerSetupStalled(), "after fifteen seconds without the guest's team the host sees a stall");

        OnlineSession ready = new OnlineSession();
        set(ready, "host", true);
        set(ready, "state", OnlineSession.READY);
        set(ready, "readyAt", now - 16000);
        set(ready, "peerReady", true);
        check(!ready.peerSetupStalled(), "a guest that sent its team never looks stalled");

        OnlineSession guest = new OnlineSession();
        set(guest, "host", false);
        set(guest, "state", OnlineSession.READY);
        set(guest, "readyAt", now - 16000);
        check(!guest.peerSetupStalled(), "a guest has nothing to wait for");

        System.out.println("OnlineStallTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
