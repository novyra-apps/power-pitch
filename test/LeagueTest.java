package ppitch;
public class LeagueTest {
    static int f = 0, p = 0;
    static void check(boolean c, String m) { if (c) p++; else { f++; System.out.println("FAIL: " + m); } }
    public static void main(String[] a) {
        Meta m = new Meta(new Meta.MemKV());
        check(m.lgOn() == 0, "league off at start");
        m.leagueStart();
        check(m.lgOn() == 1 && m.lgRound() == 0, "league started");
        int[][] t0 = m.lgTable();
        check(t0.length == 8, "8 rows");
        for (int r = 0; r < Meta.LG_ROUNDS; r++) {
            Sim s = m.buildLeagueMatch(1234L + r);
            check(s != null && s.t[0] != null && s.t[1] != null, "match built r" + r);
            s.t[0].goals = 3; s.t[1].goals = 0; s.winner = 0;
            Meta.Result res = m.finishLeague(s);
            check(res != null && res.win, "win recorded r" + r);
            check(m.lgRound() == r + 1, "round advanced " + r);
        }
        check(m.lgOver(), "season over");
        int[][] t = m.lgTable();
        int pts = 0, gd = 0, played = 0;
        for (int[] row : t) if (row[0] == 0) { pts = row[4]; gd = row[5]; played = row[1]; }
        check(played == Meta.LG_ROUNDS, "user played " + Meta.LG_ROUNDS + ", got " + played);
        check(pts == 3 * Meta.LG_ROUNDS, (3 * Meta.LG_ROUNDS) + " points, got " + pts);
        check(gd == 3 * Meta.LG_ROUNDS, "gd " + (3 * Meta.LG_ROUNDS) + ", got " + gd);
        check(m.lgPos() == 1, "top of table, got " + m.lgPos());
        check(m.leagueTitles() == 1, "title counted");
        check(m.coins() > 400, "champion prize paid, coins " + m.coins());
        m.leagueStart();
        check(m.lgRound() == 0 && m.lgOn() == 1, "new season resets");
        System.out.println("league checks: " + p + " passed, " + f + " failed");
    }
}
