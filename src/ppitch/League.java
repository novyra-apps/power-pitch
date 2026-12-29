package ppitch;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * The weekly league: three tiers, the table of this phone's tier, and where the phone stands
 * in it. The relay answers /league with a flat list of rows, each carrying its own tier.
 */
public final class League {

    public static final String[] TIER_NAMES = {"مبتدئ", "محترف", "نخبة"};

    public static final class Row {
        public int rank, points, wins, played, tier;
        public String name = "";
    }

    public static final class Week {
        public long weekStart, endsInSeconds;
        public List<Row> players = new ArrayList<Row>();
        public Row me;
        public boolean meInPromotion, meInRelegation;
        public String problem = "";
    }

    public interface Cb { void onWeek(Week w); }

    public static String urlFor(String relayUrl, String device) {
        String u = relayUrl == null ? "" : relayUrl.trim();
        if (u.startsWith("wss://")) u = "https://" + u.substring(6);
        else if (u.startsWith("ws://")) u = "http://" + u.substring(5);
        int i = u.indexOf("/ws");
        if (i > 0) u = u.substring(0, i);
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u + "/league" + (device == null || device.isEmpty() ? "" : "?device=" + device);
    }

    public static void fetch(final String url, final Cb cb) {
        new Thread(new Runnable() {
            public void run() {
                final Week w = new Week();
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(12000);
                    c.setReadTimeout(12000);
                    c.setRequestProperty("accept", "application/json");
                    if (c.getResponseCode() != 200) throw new Exception("http " + c.getResponseCode());
                    String body = read(c.getInputStream());
                    w.weekStart = (long) num(body, "weekStart");
                    w.endsInSeconds = (long) num(body, "endsInSeconds");
                    for (String obj : objects(body, "players")) w.players.add(row(obj));
                    String me = meObject(body);
                    if (me != null) {
                        w.me = row(me);
                        w.meInPromotion = me.contains("\"inPromotion\":true");
                        w.meInRelegation = me.contains("\"inRelegation\":true");
                    }
                } catch (Exception e) {
                    w.problem = "ما وصلنا للخادم — جرّب مرة تانية بعد شوي";
                }
                if (cb != null) cb.onWeek(w);
            }
        }).start();
    }

    static String read(InputStream in) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[4096];
        int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
        in.close();
        return new String(o.toByteArray(), "UTF-8");
    }

    /** The objects inside the named array. */
    static List<String> objects(String json, String key) {
        List<String> out = new ArrayList<String>();
        int a = json.indexOf("\"" + key + "\"");
        if (a < 0) return out;
        int open = json.indexOf('[', a), close = json.indexOf(']', open < 0 ? a : open);
        if (open < 0 || close < 0) return out;
        String body = json.substring(open + 1, close);
        int depth = 0, start = -1;
        for (int i = 0; i < body.length(); i++) {
            char ch = body.charAt(i);
            if (ch == '{') { if (depth == 0) start = i; depth++; }
            else if (ch == '}') { depth--; if (depth == 0 && start >= 0) { out.add(body.substring(start, i + 1)); start = -1; } }
        }
        return out;
    }

    static String meObject(String json) {
        int a = json.indexOf("\"me\"");
        if (a < 0) return null;
        int open = json.indexOf('{', a);
        int close = json.indexOf('}', open < 0 ? a : open);
        return (open < 0 || close < 0) ? null : json.substring(open, close + 1);
    }

    static Row row(String obj) {
        Row r = new Row();
        r.rank = (int) num(obj, "rank");
        r.points = (int) num(obj, "points");
        r.wins = (int) num(obj, "wins");
        r.played = (int) num(obj, "played");
        r.tier = (int) num(obj, "tier");
        int k = obj.indexOf("\"name\"");
        if (k >= 0) {
            int q1 = obj.indexOf('"', obj.indexOf(':', k));
            int q2 = q1 < 0 ? -1 : obj.indexOf('"', q1 + 1);
            if (q1 >= 0 && q2 > q1) r.name = obj.substring(q1 + 1, q2);
        }
        return r;
    }

    static double num(String obj, String key) {
        int k = obj.indexOf("\"" + key + "\"");
        if (k < 0) return 0;
        int c = obj.indexOf(':', k);
        if (c < 0) return 0;
        int i = c + 1;
        while (i < obj.length() && (obj.charAt(i) == ' ' || obj.charAt(i) == '"')) i++;
        int j = i;
        while (j < obj.length() && (Character.isDigit(obj.charAt(j)) || obj.charAt(j) == '-' || obj.charAt(j) == '.')) j++;
        try { return Double.parseDouble(obj.substring(i, j)); } catch (Exception e) { return 0; }
    }
}
