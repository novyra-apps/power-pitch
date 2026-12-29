package ppitch;

/**
 * Where online play goes looking for the relay.
 *
 * The relay is a tiny free Node service (see server/ in this repository). Point this at
 * whatever address it is deployed on; the path must be /ws. Use ws:// for a local test
 * server and wss:// for anything public, because Android blocks cleartext by default.
 */
public final class NetConfig {
    public static final String SERVER_URL = "wss://power-pitch-relay.onrender.com/ws";

    /** For a test against a relay running on the same machine as an emulator. */
    public static final String LOCAL_URL = "ws://10.0.2.2:8080/ws";

    private NetConfig() {}
}
