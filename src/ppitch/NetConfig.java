package ppitch;

/**
 * Where online play goes looking for the relay — in exactly one place.
 *
 * The relay is the small free Node service in server/. Point this constant at whatever
 * address it ends up on; the path must be /ws. Use ws:// for a local test server and wss://
 * for anything public, because Android refuses cleartext by default.
 *
 * The player can also change it on the phone, from the gear on the online screen, and that
 * choice wins over this constant. So a new relay address never needs a new build.
 */
public final class NetConfig {

    /** The address that ships with the game. */
    public static final String SERVER_URL = "wss://power-pitch-relay.onrender.com/ws";

    /** For a relay running on the machine that hosts the emulator. */
    public static final String LOCAL_URL = "ws://10.0.2.2:8080/ws";

    /** Key the player's own address is stored under. */
    public static final String KEY = "netUrl";

    private NetConfig() {}

    /** What the game should actually connect to: the player's address if they set one. */
    public static String server(Meta meta) {
        String own = meta == null ? "" : meta.kv.getStr(KEY, "");
        return own == null || own.trim().isEmpty() ? SERVER_URL : normalize(own);
    }

    public static boolean isOverridden(Meta meta) {
        String own = meta == null ? "" : meta.kv.getStr(KEY, "");
        return own != null && !own.trim().isEmpty();
    }

    public static void set(Meta meta, String raw) {
        if (meta == null) return;
        meta.kv.putStr(KEY, raw == null ? "" : raw.trim());
        meta.kv.commit();
    }

    /**
     * Accepts what a person would type — "power-pitch-relay.onrender.com" or a full
     * "wss://host/ws" — and returns something the WebSocket client can use.
     */
    public static String normalize(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return SERVER_URL;
        if (!s.startsWith("ws://") && !s.startsWith("wss://")) {
            s = (s.startsWith("http://") ? "ws://" : "wss://") + s.replaceFirst("^https?://", "");
        }
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (!s.endsWith("/ws")) s = s + "/ws";
        return s;
    }

    /** Just the host, for showing on screen. */
    public static String hostOf(String url) {
        String s = url == null ? "" : url.replaceFirst("^wss?://", "");
        int slash = s.indexOf('/');
        return slash > 0 ? s.substring(0, slash) : s;
    }
}
