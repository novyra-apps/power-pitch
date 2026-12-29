package ppitch;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * The online table: the fifty best players, and where this phone stands among them.
 *
 * The relay answers /leaderboard with a small JSON object, so there is nothing to keep in
 * sync here and no dependency to add.
 */
public final class Board {

    public static final class Row {
        public int rank, points, wins, losses, draws, played;
        public String name = "";
        public boolean me;
    }

    public interface Cb { void onBoard(List<Row> rows, Row me, String problem); }

    /** wss://host/ws becomes https://host/leaderboard, so the same setting drives both. */
    public static String urlFor(String relayUrl, String device) {
        String u = relayUrl == null ? "" : relayUrl.trim();
        if (u.startsWith("wss://")) u = "https://" + u.substring(6);
        else if (u.startsWith("ws://")) u = "http://" + u.substring(5);
        int i = u.indexOf("/ws");
        if (i > 0) u = u.substring(0, i);
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u + "/leaderboard?50" + (device == null || device.isEmpty() ? "" : "&device=" + device);
    }

    public static void fetch(final String url, final Cb cb) {
        new Thread(new Runnable() {
            public void run() {
                List<Row> rows = new ArrayList<Row>();
                Row me = null;
                String problem = "";
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(12000);
                    c.setReadTimeout(12000);
                    c.setRequestProperty("accept", "application/json");
                    if (c.getResponseCode() != 200) throw new Exception("http " + c.getResponseCode());
                    String body = read(c.getInputStream());
                    rows = players(body);
                    me = me(body);
                } catch (Exception e) {
                    problem = "ما وصلنا للخادم — جرّب مرة تانية بعد شوي";
                }
                if (cb != null) cb.onBoard(rows, me, problem);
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

    /** Every {...} object inside the named array. */
    static List<Row> players(String json) {
        List<Row> out = new ArrayList<Row>();
        int a = json.indexOf("\"players\"");
        if (a < 0) return out;
        int open = json.indexOf('[', a), close = json.indexOf(']', open < 0 ? a : open);
        if (open < 0 || close < 0) return out;
        for (String obj : objects(json.substring(open + 1, close))) out.add(row(obj, false));
        return out;
    }

    static Row me(String json) {
        int a = json.indexOf("\"me\"");
        if (a < 0) return null;
        int open = json.indexOf('{', a);
        int close = json.indexOf('}', open < 0 ? a : open);
        if (open < 0 || close < 0) return null;
        return row(json.substring(open, close + 1), true);
    }

    static List<String> objects(String s) {
        List<String> out = new ArrayList<String>();
        int depth = 0, start = -1;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') { if (depth == 0) start = i; depth++; }
            else if (c == '}') { depth--; if (depth == 0 && start >= 0) { out.add(s.substring(start, i + 1)); start = -1; } }
        }
        return out;
    }

    static Row row(String obj, boolean isMe) {
        Row r = new Row();
        r.me = isMe;
        r.rank = (int) num(obj, "rank");
        r.points = (int) num(obj, "points");
        r.wins = (int) num(obj, "wins");
        r.losses = (int) num(obj, "losses");
        r.draws = (int) num(obj, "draws");
        r.played = (int) num(obj, "played");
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
