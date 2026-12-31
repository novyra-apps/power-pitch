package ppitch;

import java.util.Locale;

/**
 * The wire format of an online match. One line per message, fields separated by spaces,
 * lists separated by commas. Every number is an integer (centimetres, hundredths, ticks)
 * so a float can never arrive as "NaN" or in a locale that writes 1,5 instead of 1.5.
 *
 * Messages
 *   HELLO v role name                 both ways, right after the link opens
 *   START seed arena len n kit0 kit1 crest0 crest1 p0 p1 p2 p3 names0 names1
 *   IN mx my                          guest's stick, 30 times a second
 *   ACT code arg                      guest's button
 *   FR t g0 g1 sw pause golden bx by bz owner act2 players
 *   EV type team arg                  host tells the guest what just happened
 *   END g0 g1
 *   BYE reason
 */
public final class NetCodec {

    public static final String VERSION = "PP1";

    // guest button codes
    public static final int ACT_SHOOT = 1;   // arg = charge 0..100
    public static final int ACT_LOB = 2;     // arg = charge 0..100
    public static final int ACT_PASS = 3;    // arg = joystick packed
    public static final int ACT_TACKLE = 4;
    public static final int ACT_SWITCH = 5;
    public static final int ACT_DRIBBLE = 6;
    public static final int ACT_POWER = 7;   // arg = slot 0..3
    public static final int ACT_DIVE = 8;    // arg = -1 / 0 / +1

    public static final float FRAME_HZ = 20f;
    public static final float INPUT_HZ = 30f;
    public static final float TICK = 1f / 60f;

    private NetCodec() {}

    public static String hello(boolean host, String name) {
        return "HELLO " + VERSION + " " + (host ? "host" : "guest") + " " + clean(name);
    }

    public static String start(Sim s, long seed) {
        StringBuilder sb = new StringBuilder("START ");
        sb.append(seed).append(' ')
          .append(s.arena == null ? 0 : s.arena.id).append(' ')
          .append(Math.round(s.matchLen)).append(' ')
          .append(s.t[0].p.length).append(' ')
          .append(s.t[0].kit).append(' ')
          .append(s.t[1].kit).append(' ')
          .append(s.t[0].boss > 0 ? 1 : 0).append(' ')
          .append(s.t[1].boss > 0 ? 1 : 0).append(' ');
        for (int i = 0; i < 4; i++) sb.append(s.t[1].powers[i]).append(i == 3 ? ' ' : ',');
        sb.append(names(s.t[0].p)).append(' ').append(names(s.t[1].p));
        return sb.toString();
    }

    private static String names(Sim.Player[] p) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < p.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(clean(p[i].name));
        }
        return sb.toString();
    }

    /** No spaces or commas: the whole protocol splits on them. */
    static String clean(String s) {
        if (s == null) return "_";
        String r = s.replace(' ', '_').replace(',', '_').replace(';', '_').replace('\n', '_').replace('\r', '_');
        return r.isEmpty() ? "_" : r;
    }

    static String dirty(String s) { return s == null ? "" : s.replace('_', ' '); }

    // ---------------- state frame ----------------

    /** A snapshot of the whole pitch as the host saw it. Positions in centimetres. */
    public static final class Snap {
        public float t;
        public int g0, g1;
        public boolean swapped, pause, golden;
        public int bx, by, bz;         // ball, centimetres
        public int owner = -1;         // global player index, -1 for a free ball
        public int act2 = -1;          // the guest's controlled player, global index
        public int[] cd = new int[4];  // team 1 power cooldowns, tenths of a second
        public int[] uses = new int[4];
        public int n0, n1;
        public int tick;
        public int[] x, y, fx, fy, flags, runPh, diveDir;

        public int size() { return n0 + n1; }
    }

    private static final int F_FROZEN = 1, F_GIANT = 2, F_BOOST = 4, F_SHIELD = 8,
            F_STUN = 16, F_KICK = 32, F_SLIDE = 64, F_DIVE = 128,
            F_TACKLE_CD = 256, F_DRIB_CD = 512;

    public static String frame(Sim s, int tick) {
        Snap k = new Snap();
        k.t = s.time; k.g0 = s.t[0].goals; k.g1 = s.t[1].goals;
        k.swapped = s.swapped; k.pause = s.pause > 0; k.golden = s.golden;
        k.bx = cm(s.ball.x); k.by = cm(s.ball.y); k.bz = cm(s.ball.z);
        k.n0 = s.t[0].p.length; k.n1 = s.t[1].p.length;
        int n = k.size();
        k.x = new int[n]; k.y = new int[n]; k.fx = new int[n]; k.fy = new int[n];
        k.flags = new int[n]; k.runPh = new int[n]; k.diveDir = new int[n];
        int gi = 0;
        for (int ti = 0; ti < 2; ti++) {
            for (Sim.Player p : s.t[ti].p) {
                k.x[gi] = cm(p.x); k.y[gi] = cm(p.y);
                k.fx[gi] = Math.round(p.fx * 100f); k.fy[gi] = Math.round(p.fy * 100f);
                int f = 0;
                if (p.frozen > 0) f |= F_FROZEN;
                if (p.giant > 0) f |= F_GIANT;
                if (p.boost > 0) f |= F_BOOST;
                if (p.shield > 0) f |= F_SHIELD;
                if (p.stun > 0) f |= F_STUN;
                if (p.kickT > 0) f |= F_KICK;
                if (p.slideT > 0) f |= F_SLIDE;
                if (p.diveT > 0) f |= F_DIVE;
                if (p.tackleCd > 0) f |= F_TACKLE_CD;
                if (p.dribCd > 0) f |= F_DRIB_CD;
                k.flags[gi] = f;
                k.runPh[gi] = ((int) (p.runPh * 10f)) % 1000;
                k.diveDir[gi] = (int) Math.signum(p.diveDir);
                if (p == s.ball.owner) k.owner = gi;
                if (p == s.netActive) k.act2 = gi;
                gi++;
            }
        }
        for (int i = 0; i < 4; i++) { k.cd[i] = Math.round(s.t[1].cd[i] * 10f); k.uses[i] = s.t[1].uses[i]; }
        StringBuilder sb = new StringBuilder("FR ");
        sb.append(tick).append(' ').append(Math.round(s.time * 10)).append(' ').append(k.g0).append(' ').append(k.g1).append(' ')
          .append(k.swapped ? 1 : 0).append(' ').append(k.pause ? 1 : 0).append(' ').append(k.golden ? 1 : 0).append(' ')
          .append(k.bx).append(' ').append(k.by).append(' ').append(k.bz).append(' ')
          .append(k.owner).append(' ').append(k.act2).append(' ');
        for (int i = 0; i < 4; i++) sb.append(k.cd[i]).append(',').append(k.uses[i]).append(i == 3 ? ' ' : ',');
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(';');
            sb.append(k.x[i]).append(',').append(k.y[i]).append(',')
              .append(k.fx[i]).append(',').append(k.fy[i]).append(',')
              .append(k.flags[i]).append(',').append(k.runPh[i]).append(',').append(k.diveDir[i]);
        }
        return sb.toString();
    }

    public static Snap parseFrame(String line) {
        if (line == null || !line.startsWith("FR ")) return null;
        String[] f = line.split(" ");
        if (f.length < 15) return null;
        try {
            Snap k = new Snap();
            k.tick = Integer.parseInt(f[1]);
            k.t = Integer.parseInt(f[2]) / 10f;
            k.g0 = Integer.parseInt(f[3]);
            k.g1 = Integer.parseInt(f[4]);
            k.swapped = "1".equals(f[5]);
            k.pause = "1".equals(f[6]);
            k.golden = "1".equals(f[7]);
            k.bx = Integer.parseInt(f[8]);
            k.by = Integer.parseInt(f[9]);
            k.bz = Integer.parseInt(f[10]);
            k.owner = Integer.parseInt(f[11]);
            k.act2 = Integer.parseInt(f[12]);
            String[] pu = f[13].split(",");
            k.cd = new int[4]; k.uses = new int[4];
            for (int i = 0; i < 4 && i * 2 + 1 < pu.length; i++) {
                k.cd[i] = Integer.parseInt(pu[i * 2]);
                k.uses[i] = Integer.parseInt(pu[i * 2 + 1]);
            }
            String[] ps = f[14].split(";");
            int n = ps.length;
            k.n0 = n; k.n1 = 0; // fixed below by the caller's ghost; counts come from the roster
            k.x = new int[n]; k.y = new int[n]; k.fx = new int[n]; k.fy = new int[n];
            k.flags = new int[n]; k.runPh = new int[n]; k.diveDir = new int[n];
            for (int i = 0; i < n; i++) {
                String[] q = ps[i].split(",");
                k.x[i] = Integer.parseInt(q[0]);
                k.y[i] = Integer.parseInt(q[1]);
                k.fx[i] = Integer.parseInt(q[2]);
                k.fy[i] = Integer.parseInt(q[3]);
                k.flags[i] = Integer.parseInt(q[4]);
                k.runPh[i] = Integer.parseInt(q[5]);
                k.diveDir[i] = Integer.parseInt(q[6]);
            }
            return k;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------- team setup ----------------

    /** One phone's squad, exactly enough for the other phone to build the same eleven. */
    public static final class TeamSetup {
        public int n, kit, style, form, boss;
        public float aiLevel;
        public int[] powers = new int[]{-1, -1, -1, -1};
        public int[] powLvl = new int[]{1, 1, 1, 1, 1, 1};
        public String[] names;
        public float[][] stats;
    }

    public static TeamSetup fromSim(Sim s, int ti) {
        Sim.Team t = s.t[ti];
        TeamSetup k = new TeamSetup();
        k.n = t.p.length;
        k.kit = t.kit;
        k.style = t.style;
        k.boss = t.boss;
        k.aiLevel = t.aiLevel;
        k.powers = new int[]{t.powers[0], t.powers[1], t.powers[2], t.powers[3]};
        k.powLvl = new int[]{t.powerLvl[0], t.powerLvl[1], t.powerLvl[2], t.powerLvl[3], t.powerLvl[4], t.powerLvl[5]};
        k.names = new String[k.n];
        k.stats = new float[k.n][4];
        for (int i = 0; i < k.n; i++) {
            Sim.Player p = t.p[i];
            k.names[i] = p.name;
            k.stats[i][0] = (p.spd - 11f) / 0.95f;   // setupTeam turns the raw stat back into spd
            k.stats[i][1] = p.shoot;
            k.stats[i][2] = p.def;
            k.stats[i][3] = p.keep;
        }
        // the formation is implied by the squad size and the shape index; recover it from the roles
        k.form = formOf(t);
        return k;
    }

    /** Which of the four shapes this team was lined up in, read back from its roles. */
    static int formOf(Sim.Team t) {
        int[] want = new int[3];
        for (Sim.Player p : t.p) {
            if (p.role == Sim.GK) continue;
            if (p.role == Sim.DEF) want[0]++;
            else if (p.role == Sim.ST) want[2]++;
            else want[1]++;
        }
        int best = 0; float bd = 1e9f;
        for (int f = 0; f < 4; f++) {
            int[][] sh = Sim.formation(t.p.length, f);
            int[] have = new int[3];
            for (int i = 0; i < sh.length; i++) {
                if (sh[i][0] == Sim.GK) continue;
                if (sh[i][0] == Sim.DEF) have[0]++;
                else if (sh[i][0] == Sim.ST) have[2]++;
                else have[1]++;
            }
            float d = Math.abs(have[0] - want[0]) + Math.abs(have[1] - want[1]) + Math.abs(have[2] - want[2]);
            if (d < bd) { bd = d; best = f; }
        }
        return best;
    }

    public static String encodeTeam(TeamSetup k) {
        StringBuilder sb = new StringBuilder();
        sb.append(k.n).append(';').append(k.kit).append(';').append(k.style).append(';')
          .append(k.form).append(';').append(Math.round(k.aiLevel * 100f)).append(';');
        for (int i = 0; i < 4; i++) sb.append(k.powers[i]).append(i == 3 ? ';' : ',');
        for (int i = 0; i < 6; i++) sb.append(k.powLvl[i]).append(i == 5 ? ';' : ',');
        for (int i = 0; i < k.n; i++) sb.append(i == 0 ? "" : ",").append(clean(k.names[i]));
        sb.append(';');
        for (int i = 0; i < k.n; i++) {
            for (int j = 0; j < 4; j++) sb.append(i == 0 && j == 0 ? "" : ",").append(Math.round(k.stats[i][j] * 100f));
        }
        return sb.toString();
    }

    public static TeamSetup decodeTeam(String raw) {
        if (raw == null) return null;
        String[] f = raw.split(";");
        if (f.length < 9) return null;
        try {
            TeamSetup k = new TeamSetup();
            k.n = Integer.parseInt(f[0]);
            k.kit = Integer.parseInt(f[1]);
            k.style = Integer.parseInt(f[2]);
            k.form = Integer.parseInt(f[3]);
            k.aiLevel = Integer.parseInt(f[4]) / 100f;
            String[] pw = f[5].split(",");
            for (int i = 0; i < 4 && i < pw.length; i++) k.powers[i] = Integer.parseInt(pw[i]);
            String[] lv = f[6].split(",");
            for (int i = 0; i < 6 && i < lv.length; i++) k.powLvl[i] = Integer.parseInt(lv[i]);
            String[] nm = f[7].split(",");
            String[] st = f[8].split(",");
            int n = Math.max(Sim.MIN_SQUAD, Math.min(Sim.MAX_SQUAD, k.n));
            k.names = new String[n];
            for (int i = 0; i < n && i < nm.length; i++) k.names[i] = dirty(nm[i]);
            k.stats = new float[n][4];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < 4; j++) {
                    int idx = i * 4 + j;
                    k.stats[i][j] = idx < st.length ? Integer.parseInt(st[idx]) / 100f : 5f;
                }
            }
            k.n = n;
            return k;
        } catch (Exception e) {
            return null;
        }
    }

    /** Builds that squad into slot ti of a match, the same way on both phones. */
    public static void applyTeam(Sim s, int ti, TeamSetup k) {
        if (k == null) return;
        s.setupTeam(ti, k.stats, k.powers, k.powLvl, k.aiLevel, true, k.kit, k.boss, k.style, k.form);
        for (int i = 0; i < s.t[ti].p.length && i < k.names.length; i++) {
            if (k.names[i] != null && !k.names[i].isEmpty()) s.t[ti].p[i].name = k.names[i];
        }
    }

    private static int cm(float v) {
        int i = Math.round(v * 100f);
        if (i > 20000) i = 20000;
        if (i < -20000) i = -20000;
        return i;
    }

    /**
     * Writes a snapshot (optionally blended between two of them) into the guest's display copy
     * of the match. The guest never simulates: this is the only thing that moves its players.
     */
    public static void paint(Sim s, Snap a, Snap b, float k) {
        if (s == null || a == null) return;
        if (b == null) b = a;
        if (k < 0f) k = 0f;
        if (k > 1f) k = 1f;
        int gi = 0;
        for (int ti = 0; ti < 2; ti++) {
            for (Sim.Player p : s.t[ti].p) {
                if (gi < a.size() && gi < b.size()) {
                    p.x = lerp(a.x[gi], b.x[gi], k) / 100f;
                    p.y = lerp(a.y[gi], b.y[gi], k) / 100f;
                    p.fx = lerp(a.fx[gi], b.fx[gi], k) / 100f;
                    p.fy = lerp(a.fy[gi], b.fy[gi], k) / 100f;
                    int fl = b.flags[gi];
                    p.frozen = (fl & F_FROZEN) != 0 ? 1f : 0f;
                    p.giant = (fl & F_GIANT) != 0 ? 1f : 0f;
                    p.boost = (fl & F_BOOST) != 0 ? 1f : 0f;
                    p.shield = (fl & F_SHIELD) != 0 ? 1f : 0f;
                    p.stun = (fl & F_STUN) != 0 ? 1f : 0f;
                    p.kickT = (fl & F_KICK) != 0 ? 0.2f : 0f;
                    p.slideT = (fl & F_SLIDE) != 0 ? 0.3f : 0f;
                    p.diveT = (fl & F_DIVE) != 0 ? 0.4f : 0f;
                    p.tackleCd = (fl & F_TACKLE_CD) != 0 ? 0.5f : 0f;
                    p.dribCd = (fl & F_DRIB_CD) != 0 ? 0.5f : 0f;
                    p.runPh = b.runPh[gi] / 10f;
                    p.diveDir = b.diveDir[gi];
                }
                gi++;
            }
        }
        s.ball.x = lerp(a.bx, b.bx, k) / 100f;
        s.ball.y = lerp(a.by, b.by, k) / 100f;
        s.ball.z = lerp(a.bz, b.bz, k) / 100f;
        s.ball.owner = playerAt(s, b.owner);
        s.ball.lastTouch = s.ball.owner;
        s.t[0].goals = b.g0;
        s.t[1].goals = b.g1;
        s.time = b.t;
        s.swapped = b.swapped;
        s.golden = b.golden;
        s.pause = b.pause ? 0.5f : 0f;
        s.netActive = playerAt(s, b.act2);
        s.active = s.netActive; // the guest's own man, so the on-screen buttons match his stick
        for (int i = 0; i < 4; i++) { s.t[1].cd[i] = b.cd[i] / 10f; s.t[1].uses[i] = b.uses[i]; }
        // the host's END message is the real signal; this is only the fallback for a lost END
        if (s.matchLen > 0 && s.time >= s.matchLen && !b.golden) s.over = true;
    }

    private static float lerp(int a, int b, float k) { return a + (b - a) * k; }

    public static Sim.Player playerAt(Sim s, int gi) {
        if (gi < 0) return null;
        int i = gi;
        for (int ti = 0; ti < 2; ti++) {
            Sim.Player[] p = s.t[ti].p;
            if (i < p.length) return p[i];
            i -= p.length;
        }
        return null;
    }

    static String f2(float v) { return String.format(Locale.US, "%.2f", v); }
}
