package ppitch;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Pure-Java match simulation. No Android imports so it runs in JVM tests. */
public class Sim {
    public static final float W = 100f, H = 60f, GOAL_HALF = 7.5f, GOAL_Y = 30f;
    public static final int GK = 0, DEF = 1, WL = 2, WR = 3, ST = 4;
    /** Squad size per side: 5 is the classic shape, 10 the full eleven-a-side pitch. */
    public static final int MIN_SQUAD = 5, MAX_SQUAD = 10;
    public static final int P_FREEZE = 0, P_GIANT = 1, P_ROCKET = 2, P_SPEED = 3, P_SHIELD = 4, P_MAGNET = 5;
    public static final float[] P_CD = {18, 20, 16, 15, 25, 16};
    public static final float[] P_DUR = {3, 5, 0, 5, 6, 4};
    // events
    public static final String[] NAMES = {"سالم","كريم","يوسف","ماجد","رامي","عمر","زياد","فارس","بشار","نايف","طلال","حمزة","سامي","وليد","جابر","عدنان","منير","خالد","أمين","نبيل","سيف","مروان","أنس","رياض"};
    public static final int E_GOAL = 1, E_SHOT = 2, E_PASS = 3, E_TACKLE = 4, E_SAVE = 5, E_POWER = 6, E_WHISTLE = 7, E_HIT = 8, E_HALF = 9, E_DRIBBLE = 10, E_RESTART = 11, E_FOUL = 12;
    /** restarts after the ball leaves the pitch */
    public static final int R_THROW = 1, R_CORNER = 2, R_GOAL_KICK = 3, R_FREE = 4;
    // opponent playing styles: how a team behaves without the ball and how it breaks
    public static final int STYLE_BALANCED = 0, STYLE_PRESS = 1, STYLE_COUNTER = 2, STYLE_PARK = 3;

    public static class Ev { public int type, team, arg; public Player who; public Ev(int t, int tm) { type = t; team = tm; } }

    public static class Arena {
        public String name; public float accel, ballFric, speedMul, shotMul; public int id;
        public static Arena of(int id) {
            Arena a = new Arena(); a.id = id;
            switch (id % 4) {
                case 1: a.name = "ملعب الجليد"; a.accel = 2.6f; a.ballFric = 0.35f; a.speedMul = 1f; a.shotMul = 1f; break;
                case 2: a.name = "ملعب الرمال"; a.accel = 14f; a.ballFric = 1.6f; a.speedMul = 0.78f; a.shotMul = 0.95f; break;
                case 3: a.name = "جاذبية منخفضة"; a.accel = 9f; a.ballFric = 0.12f; a.speedMul = 1.05f; a.shotMul = 1.25f; break;
                default: a.name = "العشب"; a.accel = 14f; a.ballFric = 0.75f; a.speedMul = 1f; a.shotMul = 1f; break;
            }
            return a;
        }
    }

    public static class Player {
        public int team, role, num; public String name = "";
        public float x, y, vx, vy, fx = 1, fy = 0;
        public float spd, shoot, def, keep;
        public float frozen, giant, boost, shield, tackleCd, aiT, passT, stun;
        public float runPh, kickT, hitT, gk;
        public float diveT, diveDir, slideT; // keeper dive / slide tackle visuals
        public float dribT, dribCd;           // step-over animation, cooldown
        public float homeU, homeY;
        public float r() { return giant > 0 ? 3.6f : 2.2f; }
        public boolean isKeeper() { return role == GK; }
    }

    public static class Ball {
        public float ownT, x = 50, y = 30, vx, vy, spin; public Player owner; public Player lastTouch;
        public float noPick, spinT; public boolean curveShot; public float curveT; public float z, vz;
    }

    public static class Rocket { public float x, y, vx, vy, life; public int team; }

    public static class Team {
        public Player[] p = new Player[MIN_SQUAD];
        public int[] powers = new int[]{-1, -1, -1, -1};
        public int[] powerLvl = new int[6];
        public float[] cd = new float[4];
        public int[] uses = new int[4]; // limited uses per match
        public float magnet, aiLevel; public int goals;
        public int style; public float baseAi; // baseAi = difficulty the team was built with; aiLevel drifts around it
        public boolean isUser;
        public int kit, boss;
    }

    public final Team[] t = new Team[2];
    public final Ball ball = new Ball();
    public final List<Rocket> rockets = new ArrayList<Rocket>();
    public final List<Ev> events = new ArrayList<Ev>();
    public final Arena arena;
    public final Random rng;
    public float time, matchLen = 90f, extraLen = 30f;
    public boolean keeperCtl, rainy; public int keeperMode = 1; public static final float DIVE_OFF = 10f; public int userTarget, mods; public boolean userPowersOff;
    public float lastShotCharge;
    public boolean golden, over, kickoffPause, halfSent, halfBreak; public float pause, adaptT = 2f; public int lastScorer = -1;
    public int restartType, restartTeam; public float restartX, restartY;
    public int winner = -1; // 0 user, 1 opp, 2 draw
    public Player active; public float manualT;
    public float moveX, moveY; // user input
    // stats for missions
    public int userTackles, userPowers, userCurveGoals, userShots;
    public int shots0, shots1, poss0, poss1, saves0, saves1; // full-time stats
    public float goalFlash;
    public boolean cleanSheet() { return t[1].goals == 0; }

    public Sim(long seed, Arena arena) { this.rng = new Random(seed); this.arena = arena; }

    /** The four shapes a player picks between before kick-off. Each one is a share of the
     *  outfield players across three lines (defence, midfield, attack) plus how high that
     *  line stands off its own goal, so a 5-3-2 really does defend deeper than a 3-5-2 presses. */
    public static final String[] FORM_NAMES = {"متوازن", "هجومي", "دفاعي", "ضغط"};
    static final int[][] FORM_W = {{4, 4, 2}, {4, 3, 3}, {6, 3, 2}, {2, 6, 2}};
    static final float[][] FORM_U = {{22f, 41f, 47f}, {26f, 42f, 47f}, {14f, 34f, 46f}, {30f, 46f, 47f}};
    public static int formCount() { return FORM_NAMES.length; }
    public static int clampForm(int f) { return f < 0 ? 0 : f >= FORM_NAMES.length ? FORM_NAMES.length - 1 : f; }

    /** Kick-off shape for a squad of n in a given formation: {role, u (from own goal), y (across)} per player, keeper first. */
    public static int[][] formation(int n, int form) {
        int sz = Math.max(MIN_SQUAD, Math.min(MAX_SQUAD, n));
        int f = clampForm(form);
        int[] w = FORM_W[f]; float[] u = FORM_U[f];
        int out = sz - 1, wsum = w[0] + w[1] + w[2];
        int[] c = new int[3]; int given = 0;
        for (int i = 0; i < 3; i++) { c[i] = out * w[i] / wsum; given += c[i]; }
        while (given < out) { // hand the rounding remainder to the line that is owed the most
            int best = 0; float bf = -1f;
            for (int i = 0; i < 3; i++) { float fr = out * w[i] / (float) wsum - c[i]; if (fr > bf) { bf = fr; best = i; } }
            c[best]++; given++;
        }
        // a small squad must still keep one man up front and one at the back
        if (out >= 3) {
            for (int need = 2; need >= 0; need -= 2) {
                if (c[need] > 0) continue;
                int big = c[0] >= c[1] && c[0] >= c[2] ? 0 : c[1] >= c[2] ? 1 : 2;
                if (big != need && c[big] > 1) { c[big]--; c[need]++; }
            }
        }
        int[][] r = new int[sz][]; int k = 0;
        r[k++] = new int[]{GK, 3, 30};
        for (int line = 0; line < 3; line++) {
            for (int i = 0; i < c[line]; i++) {
                float y = 60f * (i + 1) / (c[line] + 1);
                int role = line == 0 ? DEF : line == 1 ? (i % 2 == 0 ? WL : WR) : ST;
                float uu = u[line] - (line == 2 && i % 2 == 1 ? 2f : 0f);
                r[k++] = new int[]{role, Math.round(uu), Math.round(y)};
            }
        }
        return r;
    }
    public static int[][] formation(int n) { return formation(n, 0); }

    /** The shape the numbers spell out for this squad size, e.g. "5-2-2". */
    public static String formLabel(int n, int form) {
        int[] c = formLines(n, form);
        return c[0] + "-" + c[1] + "-" + c[2];
    }

    /** How many players a formation puts in each line {defence, midfield, attack} for a squad of n. */
    public static int[] formLines(int n, int form) {
        int[][] f = formation(n, form); int[] c = new int[3];
        for (int i = 1; i < f.length; i++) c[f[i][0] == DEF ? 0 : f[i][0] == ST ? 2 : 1]++;
        return c;
    }
    /** Shirt numbers stay inside the player's role and never repeat inside a team. */
    static final int[][] SHIRTS = {{1, 12}, {4, 5, 3, 6, 2}, {7, 8, 14, 17}, {11, 16, 15, 19}, {9, 10, 18, 20}};

    /** stats: per player {spd, shoot, def, keep} on 1..10 scale; the array length is the squad size. */
    public void setupTeam(int ti, float[][] stats, int[] powers, int[] powerLvl, float aiLevel, boolean user, int kit, int boss) { setupTeam(ti, stats, powers, powerLvl, aiLevel, user, kit, boss, STYLE_BALANCED, 0); }
    public void setupTeam(int ti, float[][] stats, int[] powers, int[] powerLvl, float aiLevel, boolean user, int kit, int boss, int style) { setupTeam(ti, stats, powers, powerLvl, aiLevel, user, kit, boss, style, 0); }
    public void setupTeam(int ti, float[][] stats, int[] powers, int[] powerLvl, float aiLevel, boolean user, int kit, int boss, int style, int form) {
        Team tm = new Team(); t[ti] = tm; tm.isUser = user; tm.aiLevel = aiLevel; tm.baseAi = aiLevel; tm.style = style; tm.kit = kit; tm.boss = boss;
        int n = Math.max(MIN_SQUAD, Math.min(MAX_SQUAD, stats.length));
        int[][] f = formation(n, form); tm.p = new Player[n];
        int[] used = new int[5];
        for (int i = 0; i < n; i++) {
            int role = f[i][0]; int[] nums = SHIRTS[role];
            Player p = new Player(); p.team = ti; p.role = role;
            p.num = nums[Math.min(used[role], nums.length - 1)]; used[role]++;
            p.name = NAMES[(ti * 5 + i * 3) % NAMES.length];
            p.spd = 11f + 0.95f * stats[i][0]; p.shoot = stats[i][1]; p.def = stats[i][2]; p.keep = stats[i][3];
            p.homeU = f[i][1]; p.homeY = f[i][2]; tm.p[i] = p;
        }
        for (int i = 0; i < 4 && i < powers.length; i++) tm.powers[i] = powers[i];
        for (int i = 0; i < 6; i++) tm.powerLvl[i] = Math.max(1, powerLvl[i]);
        for (int i = 0; i < 4; i++) tm.cd[i] = user ? 3f : 6f + rng.nextFloat() * 6;
        for (int i = 0; i < 4; i++) tm.uses[i] = tm.powers[i] >= 0 ? 3 : 0;
        if (boss > 0) for (int i = 0; i < 4; i++) tm.cd[i] = 4f;
    }

    public void kickoff(int teamWithBall) {
        for (int ti = 0; ti < 2; ti++) for (Player p : t[ti].p) {
            float u = p.homeU; if (p.role >= 2) u = Math.min(u, 47f);
            p.x = onLeft(ti) ? u : W - u; p.y = p.homeY; p.vx = p.vy = 0; p.fx = onLeft(ti) ? 1 : -1; p.fy = 0;
            p.frozen = 0; p.giant = 0; p.boost = 0; p.shield = 0; p.stun = 0; p.diveT = 0; p.slideT = 0;
        }
        rockets.clear();
        Player k = t[teamWithBall].p[ST];
        k.x = W / 2 + (onLeft(teamWithBall) ? -2.5f : 2.5f); k.y = H / 2;
        ball.x = W / 2; ball.y = H / 2; ball.vx = ball.vy = 0; ball.spin = 0; ball.owner = k; ball.lastTouch = k; ball.noPick = 0; ball.curveShot = false;
        active = t[0].p[ST]; if (teamWithBall == 0) active = k; else active = t[0].p[ST];
        kickoffPause = true; pause = 1.2f; events.add(new Ev(E_WHISTLE, 0));
        t[0].magnet = t[1].magnet = 0;
    }

    public static float dist(float ax, float ay, float bx, float by) { float dx = ax - bx, dy = ay - by; return (float) Math.sqrt(dx * dx + dy * dy); }
    public boolean swapped; // sides change at half time
    boolean onLeft(int team) { return (team == 0) != swapped; }
    public float goalX(int team) { return onLeft(team) ? W : 0; } // goal team attacks
    float ownGoalX(int team) { return onLeft(team) ? 0 : W; }
    float dirOf(int team) { return onLeft(team) ? 1 : -1; }

    public Player nearestToBall(int team, boolean noKeeper, Player except) {
        Player best = null; float bd = 1e9f;
        for (Player p : t[team].p) { if (noKeeper && p.isKeeper()) continue; if (p == except) continue; float d = dist(p.x, p.y, ball.x, ball.y); if (d < bd) { bd = d; best = p; } }
        return best;
    }

    public void step(float dt) {
        if (over) return;
        events.clear();
        if (goalFlash > 0) goalFlash -= dt;
        if (pause > 0) { pause -= dt; if (pause <= 0) { kickoffPause = false; if (halfBreak) { halfBreak = false; swapped = !swapped; kickoff(1); pause = 1.2f; } } updateTimers(dt); return; }
        time += dt;
        if (!halfSent && time >= matchLen * 0.5f && userTarget == 0) { halfSent = true; halfBreak = true; events.add(new Ev(E_HALF, 0)); pause = Math.max(pause, 5f); }
        adaptT -= dt; if (adaptT <= 0) { adaptT = 2f; adaptAI(); }
        updateTimers(dt);
        // timeout
        if (!golden && time >= matchLen) {
            if (userTarget > 0) { over = true; winner = t[0].goals >= userTarget ? 0 : 1; events.add(new Ev(E_WHISTLE, 0)); }
            else if (t[0].goals == t[1].goals) { golden = true; events.add(new Ev(E_WHISTLE, 0)); }
            else finish();
        } else if (golden && time >= matchLen + extraLen) { finish(); }
        if (over) return;
        chooseActive(dt);
        if (netCtrl) chooseNetActive(dt);
        for (int ti = 0; ti < 2; ti++) for (Player p : t[ti].p) {
            if (p.frozen > 0 || p.stun > 0) { p.vx *= 0.9f; p.vy *= 0.9f; }
            else if (ti == 0 && p == active && (!p.isKeeper() || (keeperCtl && keeperMode != 2))) userMove(p, dt);
            else if (ti == 1 && netCtrl && p == netActive && (!p.isKeeper() || (keeperCtl && keeperMode != 2))) netMove(p, dt);
            else ai(p, dt);
        }
        if (t[1].aiLevel > 0 && !netCtrl) aiPowers(1, dt);
        if (t[0].aiLevel > 0 && !t[0].isUser) aiPowers(0, dt);
        movePlayers(dt);
        updateRockets(dt);
        updateBall(dt);
        if (ball.owner != null) { if (ball.owner.team == 0) poss0++; else poss1++; }
    }

    void updateTimers(float dt) {
        for (int ti = 0; ti < 2; ti++) {
            Team tm = t[ti];
            for (int i = 0; i < 4; i++) if (tm.cd[i] > 0) tm.cd[i] -= dt;
            if (tm.magnet > 0) tm.magnet -= dt;
            for (Player p : tm.p) {
                if (p.frozen > 0) p.frozen -= dt; if (p.giant > 0) p.giant -= dt; if (p.boost > 0) p.boost -= dt;
                if (p.shield > 0) p.shield -= dt; if (p.tackleCd > 0) p.tackleCd -= dt; if (p.stun > 0) p.stun -= dt;
                if (p.passT > 0) p.passT -= dt; if (p.kickT > 0) p.kickT -= dt; if (p.hitT > 0) p.hitT -= dt; if (p.diveT > 0) p.diveT -= dt; if (p.slideT > 0) p.slideT -= dt;
                if (p.dribT > 0) p.dribT -= dt; if (p.dribCd > 0) p.dribCd -= dt;
            }
        }
        if (ball.noPick > 0) ball.noPick -= dt;
        if (manualT > 0) manualT -= dt;
        if (ball.curveT > 0) ball.curveT -= dt;
    }

    /** Difficulty breathes around the built level: the opponent pushes when behind, sits on a lead, and
     *  never drifts far from its real strength - it plays like a team, not a difficulty wall. */
    void adaptAI() {
        Team o = t[1]; if (o.baseAi <= 0) return;
        float lead = t[0].goals - t[1].goals;
        float want = o.baseAi;
        if (lead < 0) want += Math.min(1.2f, 0.35f * -lead);            // behind: push forward
        else if (lead > 0) want -= Math.min(0.7f, 0.25f * lead);        // ahead: manage the game
        if (time > matchLen * 0.85f) want += lead < 0 ? 0.6f : -0.3f;   // late-game urgency
        if (golden) want = o.baseAi + 0.4f;
        want = clamp(want, o.baseAi - 0.8f, o.baseAi + 1.4f);
        o.aiLevel += (want - o.aiLevel) * 0.5f;
    }

    void finish() {
        over = true;
        winner = t[0].goals > t[1].goals ? 0 : (t[1].goals > t[0].goals ? 1 : 2);
        events.add(new Ev(E_WHISTLE, 0));
    }

    void chooseActive(float dt) {
        if (keeperCtl) {
            Player k = t[0].p[GK];
            boolean need = ball.owner == k || (ball.owner != null && ball.owner.team == 1 && ball.owner.x < 27f) || (ball.owner == null && ball.x < 26f && ball.vx < -6f);
            if (need && k.frozen <= 0) { active = k; manualT = 0.6f; return; }
            if (active == k) { active = null; manualT = 0f; }
        }
        if (ball.owner != null && ball.owner.team == 0 && !ball.owner.isKeeper()) {
            if (active != ball.owner) { active = ball.owner; }
            return;
        }
        if (manualT <= 0) {
            Player n = nearestToBall(0, true, null);
            if (n != null && (active == null || active.isKeeper() || dist(n.x, n.y, ball.x, ball.y) + 3 < dist(active.x, active.y, ball.x, ball.y))) active = n;
        }
    }

    public void switchTo(Player p) { if (p != null && p.team == 0 && !p.isKeeper()) { active = p; manualT = 1.8f; } }

    // ---------------- online: team 1 driven by the other phone ----------------
    /** When set, team 1 stops being an AI team and answers netMoveX/netMoveY instead. */
    public boolean netCtrl;
    public float netMoveX, netMoveY;
    public Player netActive;
    public float netManualT;

    /** The guest's man: keeper when keeperCtl threatens own goal, carrier, or outfielder nearest ball. */
    void chooseNetActive(float dt) {
        if (netManualT > 0) netManualT -= dt;
        if (keeperCtl) {
            Player k = t[1].p[GK];
            float gx = ownGoalX(1), d = dirOf(1);
            boolean need = ball.owner == k
                    || (ball.owner != null && ball.owner.team == 0 && Math.abs(ball.owner.x - gx) < 27f)
                    || (ball.owner == null && Math.abs(ball.x - gx) < 26f && ball.vx * d < -6f);
            if (need && k.frozen <= 0) { netActive = k; netManualT = 0.6f; return; }
            if (netActive == k) { netActive = null; netManualT = 0f; }
        }
        if (ball.owner != null && ball.owner.team == 1 && !ball.owner.isKeeper()) { netActive = ball.owner; netManualT = 0.8f; return; }
        if (netManualT <= 0) {
            Player n = nearestToBall(1, true, null);
            if (n != null && (netActive == null || netActive.isKeeper() || dist(n.x, n.y, ball.x, ball.y) + 3 < dist(netActive.x, netActive.y, ball.x, ball.y))) netActive = n;
        }
    }

    void netMove(Player p, float dt) { movePlayer(p, netMoveX, netMoveY, dt); }

    public boolean netTackle() {
        if (netActive == null) return false;
        if (netActive.isKeeper()) {
            int dir = netMoveY > 0.25f ? 1 : netMoveY < -0.25f ? -1 : 0;
            return netDive(dir);
        }
        return tackle(netActive);
    }

    public boolean netDive(int dir) {
        Player k = netActive;
        if (k == null || !k.isKeeper() || k.diveT > 0 || pause > 0 || over) return false;
        if (dir == 0) dir = ball.y >= k.y ? 1 : -1;
        k.diveT = 0.7f; k.diveDir = dir; k.vy += dir * 26f; k.vx += (ball.x - k.x) * 0.3f; return true;
    }

    public boolean netPass(float jx, float jy) {
        Player q = passTarget(1, jx, jy);
        if (q == null || netActive == null || pause > 0 || over) return false;
        pass(netActive, q); return true;
    }

    /** Same one-button shot as the home player, aimed at the goal team 1 attacks. */
    public boolean netShoot(float charge, float aimY) { return netShot(charge, aimY, false); }
    public boolean netLob(float charge, float aimY) { return netShot(charge, aimY, true); }

    boolean netShot(float charge, float aimY, boolean lob) {
        Player p = netActive;
        if (p == null || ball.owner != p || pause > 0 || over) return false;
        if (aimY == 0f) { Player kp = t[0].p[GK]; aimY = kp.y > GOAL_Y ? -0.55f : 0.55f; }
        float gx = goalX(1), gy = GOAL_Y + clamp(aimY, -1f, 1f) * (GOAL_HALF - 1.2f);
        if (lob) {
            float pow = clamp(charge, 0.35f, 1f);
            shoot(p, gx - p.x, gy - p.y, pow * 0.62f, 0f);
            ball.vz = 13f + 9f * pow; ball.z = 0.4f; lastShotCharge = pow; return true;
        }
        float spin = 0f; float dd = Math.abs(gx - p.x);
        if (Math.abs(aimY) > 0.55f && dd > 20f) { gy += aimY * 6f; spin = -Math.signum(aimY) * 0.7f; }
        shoot(p, gx - p.x, gy - p.y, clamp(charge, 0.3f, 1f), spin); return true;
    }

    public boolean netSwitch() {
        Player cur = netActive, best = null; float bd = 1e9f;
        for (Player q : t[1].p) { if (q.isKeeper() || q == cur) continue; float d = dist(q.x, q.y, ball.x, ball.y); if (d < bd) { bd = d; best = q; } }
        if (best == null) return false;
        netActive = best; netManualT = 1.8f; return true;
    }

    public boolean netDribble() {
        Player p = netActive;
        if (p == null || ball.owner != p || pause > 0 || over || p.dribCd > 0 || p.isKeeper()) return false;
        float fx = p.fx, fy = p.fy; float m = (float) Math.sqrt(fx * fx + fy * fy);
        if (m < 0.01f) { fx = dirOf(p.team); fy = 0; m = 1; }
        fx /= m; fy /= m;
        float rx = -fy, ry = fx;
        float sp = speedOf(p);
        p.vx = (fx * 1.20f + rx * 0.95f) * sp; p.vy = (fy * 1.20f + ry * 0.95f) * sp;
        float bx2 = p.vx, by2 = p.vy; float bm = (float) Math.sqrt(bx2 * bx2 + by2 * by2);
        if (bm > 0.01f) { p.fx = bx2 / bm; p.fy = by2 / bm; }
        p.dribT = 0.45f; p.dribCd = 2.5f;
        Player o = nearestOpp(p);
        if (o != null && dist(p.x, p.y, o.x, o.y) < 9f) { o.tackleCd = Math.max(o.tackleCd, 0.85f); o.vx += rx * 7f; o.vy += ry * 7f; o.aiT = Math.max(o.aiT, 0.25f); }
        events.add(new Ev(E_DRIBBLE, p.team));
        return true;
    }

    public boolean netPower(int slot) { return usePower(1, slot); }

    void userMove(Player p, float dt) { movePlayer(p, moveX, moveY, dt); }

    /** The same movement, for any stick: the local one, or the one arriving from the network. */
    void movePlayer(Player p, float mxIn, float myIn, float dt) {
        float mx = mxIn, my = myIn; float m = (float) Math.sqrt(mx * mx + my * my);
        float sp = speedOf(p);
        if (m > 0.08f) {
            if (m > 1) { mx /= m; my /= m; m = 1; }
            float ax = Math.min(1, arena.accel * dt);
            p.vx += (mx * sp - p.vx) * ax; p.vy += (my * sp - p.vy) * ax;
            p.fx = mx / m; p.fy = my / m;
        } else {
            float ax = Math.min(1, arena.accel * 0.8f * dt);
            p.vx -= p.vx * ax; p.vy -= p.vy * ax;
        }
    }

    float speedOf(Player p) {
        float s = p.spd * arena.speedMul * 1.08f;
        if (p.boost > 0) s *= 1.5f;
        if (p.giant > 0) s *= 1.2f;
        if (ball.owner == p) s *= 0.9f;
        return s;
    }

    void moveTo(Player p, float tx, float ty, float dt, float fast) {
        float dx = tx - p.x, dy = ty - p.y; float d = (float) Math.sqrt(dx * dx + dy * dy);
        float sp = speedOf(p) * fast * (0.8f + 0.2f * Math.min(1f, t[p.team].aiLevel / 6f + 0.5f));
        if (d < 0.6f) { float ax = Math.min(1, 8 * dt); p.vx -= p.vx * ax; p.vy -= p.vy * ax; return; }
        float sc = Math.min(1f, d / 4f);
        float ax = Math.min(1, arena.accel * dt);
        p.vx += (dx / d * sp * sc - p.vx) * ax; p.vy += (dy / d * sp * sc - p.vy) * ax;
        p.fx = dx / d; p.fy = dy / d;
    }

    void movePlayers(float dt) {
        for (int ti = 0; ti < 2; ti++) for (Player p : t[ti].p) {
            if (p.frozen > 1e8f && p.isKeeper()) { p.x = -99; p.y = 30; continue; }
            p.x += p.vx * dt; p.y += p.vy * dt; p.runPh += (float) Math.sqrt(p.vx * p.vx + p.vy * p.vy) * dt * 0.55f;
            float lo = 1.5f, hi = W - 1.5f;
            if (p.isKeeper()) { if (ti == 0) hi = 14f; else lo = W - 14f; }
            if (p.x < lo) { p.x = lo; p.vx = 0; } if (p.x > hi) { p.x = hi; p.vx = 0; }
            if (p.y < 1.5f) { p.y = 1.5f; p.vy = 0; } if (p.y > H - 1.5f) { p.y = H - 1.5f; p.vy = 0; }
        }
        // separation (any squad size: both teams, whatever their player count)
        int n0 = t[0].p.length, n1 = t[1].p.length, tot = n0 + n1;
        for (int a = 0; a < tot; a++) for (int b = a + 1; b < tot; b++) {
            Player p = a < n0 ? t[0].p[a] : t[1].p[a - n0], q = b < n0 ? t[0].p[b] : t[1].p[b - n0];
            float dx = q.x - p.x, dy = q.y - p.y; float d = (float) Math.sqrt(dx * dx + dy * dy); float min = p.r() + q.r() - 0.6f;
            if (d < min && d > 0.001f) {
                float push = (min - d) * 0.5f; float nx = dx / d, ny = dy / d;
                float wp = p.giant > 0 ? 0.3f : 1f, wq = q.giant > 0 ? 0.3f : 1f;
                p.x -= nx * push * wp; p.y -= ny * push * wp; q.x += nx * push * wq; q.y += ny * push * wq;
            }
        }
    }

    // ---------------- AI ----------------
    void ai(Player p, float dt) {
        Team tm = t[p.team]; Team opp = t[1 - p.team];
        float lvl = tm.aiLevel > 0 ? tm.aiLevel : 5f;
        float d = dirOf(p.team);
        float ballU = onLeft(p.team) ? ball.x : W - ball.x;
        boolean ours = ball.owner != null && ball.owner.team == p.team;
        boolean theirs = ball.owner != null && ball.owner.team != p.team;
        boolean press = tm.style == STYLE_PRESS, counter = tm.style == STYLE_COUNTER, park = tm.style == STYLE_PARK;
        // keeper
        if (p.isKeeper()) { keeperAI(p, dt, ours); return; }
        if (ball.owner == p) { carrierAI(p, dt, lvl); return; }
        Player nearest = nearestToBall(p.team, true, null);
        boolean userSide = p.team == 0 && tm.isUser;
        boolean chase = nearest == p && !(userSide && ball.owner != null && ball.owner.team == 0);
        if (userSide && p == active) chase = false;
        if (userSide && nearest == active) {
            Player second = nearestToBall(0, true, active); chase = second == p && !ours && dist(p.x, p.y, ball.x, ball.y) < 22f;
        }
        if (chase && !ours) {
            float tx = ball.x, ty = ball.y;
            if (ball.owner != null) { tx = ball.owner.x - ball.owner.fx * 1.0f; ty = ball.owner.y - ball.owner.fy * 1.0f; }
            else { tx += ball.vx * 0.25f; ty += ball.vy * 0.25f; }
            moveTo(p, tx, ty, dt, press ? 1.08f : 1.0f);
            if (theirs && p.tackleCd <= 0 && dist(p.x, p.y, ball.owner.x, ball.owner.y) < (p.giant > 0 ? 5.5f : (press ? 4.8f : 4.2f))) {
                p.aiT -= dt; if (p.aiT <= 0) { tackle(p); p.aiT = 0.35f + (10f - lvl) * 0.06f; }
            }
            return;
        }
        // pressing sides send a second man after the ball carrier
        if (press && theirs && ball.owner != null && !p.isKeeper() && dist(p.x, p.y, ball.owner.x, ball.owner.y) < 16f && rng.nextFloat() < 0.02f) {
            moveTo(p, ball.owner.x - ball.owner.fx * 1.2f, ball.owner.y - ball.owner.fy * 1.2f, dt, 1.0f);
            return;
        }
        // loose ball and teammate not closest: support
        float u = p.homeU + clamp((ballU - 50f) * 0.35f, -14f, 20f);
        if (ours) u += 14f;
        if (p.role == DEF) u = Math.min(u, ours ? 55f : (park ? 30f : 40f));
        if (park) u -= 4f;
        float uy = p.homeY;
        if (ours && ball.owner != null) uy = p.homeY * 0.6f + ball.owner.y * 0.4f;
        if (theirs && p.role == DEF) uy = p.homeY * 0.5f + ball.y * 0.5f;
        float tx = onLeft(p.team) ? u : W - u;
        moveTo(p, tx, uy, dt, 0.9f);
        // strikers/wingers receive: if ball loose and close
        if (ball.owner == null && dist(p.x, p.y, ball.x, ball.y) < 9f && !(userSide && p == active)) moveTo(p, ball.x, ball.y, dt, 1f);
    }

    void keeperAI(Player p, float dt, boolean ours) {
        float gx = ownGoalX(p.team); float d = dirOf(p.team);
        float homeX = gx + d * 3.5f;
        float ty = clamp(ball.y, GOAL_Y - 9f, GOAL_Y + 9f);
        float tx = homeX;
        boolean ballInZone = Math.abs(ball.x - gx) < 20f;
        if (ball.owner == p) {
            p.aiT -= dt;
            if (p.aiT <= 0) { Player tgt = bestPassTarget(p); if (tgt != null) pass(p, tgt); else kickClear(p); }
            return;
        }
        if (ball.owner != null && ball.owner.team != p.team && Math.abs(ball.owner.x - gx) < 30f) {
            tx = gx + d * 8f; ty = clamp(ball.owner.y * 0.7f + 30f * 0.3f, GOAL_Y - 8f, GOAL_Y + 8f);
        }
        if (ball.owner == null && ballInZone && Math.abs(ball.y - GOAL_Y) < 16f && dist(p.x, p.y, ball.x, ball.y) < 12f && Math.abs(ball.vx) < 25f) { tx = ball.x; ty = ball.y; }
        // anticipate shot
        if (ball.owner == null && ball.vx * d < -12f) { float tt = (gx - ball.x) / ball.vx; if (tt > 0 && tt < 1.5f) ty = clamp(ball.y + ball.vy * tt, GOAL_Y - 8.5f, GOAL_Y + 8.5f); }
        float lvl = Math.max(3f, t[p.team].aiLevel > 0 ? t[p.team].aiLevel : 6f);
        float old = p.spd; p.spd = old * (0.85f + lvl * 0.025f);
        moveTo(p, tx, ty, dt, 1.15f);
        p.spd = old;
    }

    void carrierAI(Player p, float dt, float lvl) {
        float d = dirOf(p.team); float gx = goalX(p.team);
        float distGoal = Math.abs(gx - p.x);
        Player opp = nearestOpp(p);
        float pressure = opp == null ? 99 : dist(p.x, p.y, opp.x, opp.y);
        p.aiT -= dt;
        // aim point for dribbling
        float ty = GOAL_Y; if (opp != null && pressure < 12f) ty = p.y + (p.y > opp.y ? 1 : -1) * 14f;
        ty = clamp(ty, 6f, H - 6f);
        float tx = gx;
        if (distGoal > 30f) moveTo(p, p.x + d * 10f, ty, dt, 1f); else moveTo(p, tx - d * 6f, GOAL_Y + (p.y > GOAL_Y ? 5f : -5f), dt, 1f);
        float shootRange = 26f + lvl * 1.8f;
        if (t[p.team].style == STYLE_COUNTER && distGoal > 30f && p.aiT <= 0 && rng.nextFloat() < 0.5f) {
            Player tgt = bestPassTarget(p); if (tgt != null && (tgt.x - p.x) * d > 8f) { pass(p, tgt); return; }
        }
        if (p.aiT <= 0) {
            p.aiT = 0.3f + (11f - lvl) * 0.04f;
            Player kp = t[1 - p.team].p[GK];
            if (distGoal < shootRange && rng.nextFloat() < 0.55f + lvl * 0.03f) {
                float side = kp.y > GOAL_Y ? -1 : 1; float err = (11f - lvl) * 0.45f;
                float ay = GOAL_Y + side * 4.5f + (rng.nextFloat() - 0.5f) * err * 2f;
                float dx = gx - p.x, dy = ay - p.y; float m = (float) Math.sqrt(dx * dx + dy * dy);
                shoot(p, dx / m, dy / m, 0.9f + rng.nextFloat() * 0.1f, 0f);
                return;
            }
            if (pressure < 7f && rng.nextFloat() < 0.5f) {
                Player tgt = bestPassTarget(p); if (tgt != null) { pass(p, tgt); return; }
            }
        }
    }

    Player nearestOpp(Player p) {
        Player best = null; float bd = 1e9f;
        for (Player q : t[1 - p.team].p) { float dd = dist(p.x, p.y, q.x, q.y); if (dd < bd) { bd = dd; best = q; } }
        return best;
    }

    Player bestPassTarget(Player p) {
        Player best = null; float bs = -1e9f; float d = dirOf(p.team);
        for (Player q : t[p.team].p) {
            if (q == p || q.isKeeper() && p.isKeeper() == false) continue;
            float adv = (q.x - p.x) * d; float dd = dist(p.x, p.y, q.x, q.y);
            if (dd < 6f || dd > 55f) continue;
            float open = 30f; for (Player o : t[1 - p.team].p) open = Math.min(open, dist(q.x, q.y, o.x, o.y));
            float s = adv * 0.5f + open * 1.2f - dd * 0.2f;
            if (s > bs) { bs = s; best = q; }
        }
        if (p.isKeeper() && best == null) best = t[p.team].p[DEF];
        return best;
    }

    void kickClear(Player p) { float d = dirOf(p.team); shoot(p, d, (rng.nextFloat() - 0.5f) * 0.6f, 0.7f, 0f); }

    // ---------------- actions ----------------
    public void shoot(Player p, float dx, float dy, float power, float spin) {
        if (ball.owner != p) return;
        float m = (float) Math.sqrt(dx * dx + dy * dy); if (m < 0.001f) { dx = p.fx; dy = p.fy; m = 1; }
        dx /= m; dy /= m;
        float speed = (34f + 3.4f * p.shoot) * (0.55f + 0.45f * power) * arena.shotMul; if (p.giant > 0) speed *= 1.1f;
        ball.owner = null; ball.vx = dx * speed; ball.vy = dy * speed; ball.spin = spin * 1.1f; ball.lastTouch = p; ball.noPick = 0.35f;
        ball.x = p.x + dx * (p.r() + 1.2f); ball.y = p.y + dy * (p.r() + 1.2f);
        ball.curveShot = Math.abs(spin) > 0.25f; ball.curveT = 4f;
        p.fx = dx; p.fy = dy; saveCheck.clear(); p.kickT = 0.3f; ball.vz = 5f + 8f * power * (arena.id % 4 == 3 ? 0.8f : 0.6f); ball.z = 0.3f; lastShotCharge = power;
        if (p.team == 0) userShots++;
        if (p.team == 0) shots0++; else shots1++;
        events.add(new Ev(E_SHOT, p.team));
    }

    public void pass(Player p, Player q) {
        if (ball.owner != p || q == null) return;
        float lead = 0.25f; float tx = q.x + q.vx * lead, ty = q.y + q.vy * lead;
        float dx = tx - p.x, dy = ty - p.y; float m = (float) Math.sqrt(dx * dx + dy * dy); if (m < 0.01f) return;
        float speed = Math.min(62f, 24f + m * 0.9f);
        ball.owner = null; ball.vx = dx / m * speed; ball.vy = dy / m * speed; ball.spin = 0; ball.lastTouch = p; ball.noPick = 0.22f; ball.curveShot = false;
        ball.x = p.x + dx / m * (p.r() + 1.2f); ball.y = p.y + dy / m * (p.r() + 1.2f);
        saveCheck.clear(); p.kickT = 0.25f; ball.vz = 2.5f; ball.z = 0.2f;
        events.add(new Ev(E_PASS, p.team));
    }

    public boolean tackle(Player p) {
        if (p.tackleCd > 0 || p.frozen > 0 || p.stun > 0) return false;
        p.tackleCd = 0.9f;
        Player c = ball.owner; if (c == null || c.team == p.team) return false;
        float reach = p.giant > 0 ? 5.5f : 4.2f;
        if (dist(p.x, p.y, c.x, c.y) > reach) return false;
        float ch = 0.5f + (p.def - c.def) * 0.04f;
        float toward = (c.x - p.x) * c.fx + (c.y - p.y) * c.fy; // carrier facing away from tackler = easier
        if (toward > 0) ch += 0.1f;
        if (p.giant > 0) ch = 1f; if (c.giant > 0) ch = Math.min(ch, 0.2f);
        ch = clamp(ch, 0.15f, 0.88f);
        events.add(new Ev(E_TACKLE, p.team)); p.kickT = 0.3f; p.slideT = 0.55f; c.hitT = 0.4f;
        if (rng.nextFloat() < ch) {
            if (p.team == 0) userTackles++;
            if (rng.nextFloat() < 0.6f) { ball.owner = p; ball.lastTouch = p; }
            else { ball.owner = null; float a = rng.nextFloat() * 6.28f; ball.vx = (float) Math.cos(a) * 14f; ball.vy = (float) Math.sin(a) * 14f; ball.noPick = 0.25f; ball.spin = 0; }
            c.stun = 0.35f;
            return true;
        } else { p.stun = 0.4f; if (rng.nextFloat() < 0.30f) foul(p, c); return false; }
    }

    /** Tap-to-dive keeper: dir = +1 / -1 along the goal line. */
    public boolean keeperDive(int dir) {
        Player k = active; if (k == null || !k.isKeeper() || k.diveT > 0 || pause > 0 || over) return false;
        if (dir == 0) dir = ball.y >= k.y ? 1 : -1;
        k.diveT = 0.7f; k.diveDir = dir; k.vy += dir * 26f; k.vx += (ball.x - k.x) * 0.3f; return true;
    }
    public boolean userTackle() {
        if (active != null && active.isKeeper()) { Player k = active; if (k.diveT > 0 || pause > 0) return false; float dir = moveY > 0.25f ? 1 : moveY < -0.25f ? -1 : 0; if (dir == 0) dir = ball.y >= k.y ? 1 : -1; k.diveT = 0.7f; k.diveDir = dir; k.vy += dir * 26f; k.vx += (ball.x - k.x) * 0.3f; return true; }
        return active != null && tackle(active); }

    /** Abilities stay locked until the player has scored in this match; a new match starts locked again. */
    public boolean abilitiesUnlocked() { return abilitiesUnlocked(0); }
    public boolean abilitiesUnlocked(int team) { return t[team].goals > 0; }

    /** Dribble: push the ball past the man on your right and step through after it. */
    public boolean userDribble() {
        Player p = active;
        if (p == null || ball.owner != p || pause > 0 || over || p.dribCd > 0 || p.isKeeper()) return false;
        float fx = p.fx, fy = p.fy; float m = (float) Math.sqrt(fx * fx + fy * fy);
        if (m < 0.01f) { fx = dirOf(p.team); fy = 0; m = 1; }
        fx /= m; fy /= m;
        float rx = -fy, ry = fx;                       // the player's right, across his run
        float sp = speedOf(p);
        p.vx = (fx * 1.20f + rx * 0.95f) * sp;         // knock it right and go with it
        p.vy = (fy * 1.20f + ry * 0.95f) * sp;
        float bx2 = p.vx, by2 = p.vy; float bm = (float) Math.sqrt(bx2 * bx2 + by2 * by2);
        if (bm > 0.01f) { p.fx = bx2 / bm; p.fy = by2 / bm; }   // the ball rides on his new line
        p.dribT = 0.45f; p.dribCd = 2.5f;
        Player o = nearestOpp(p);
        if (o != null && dist(p.x, p.y, o.x, o.y) < 9f) {
            o.tackleCd = Math.max(o.tackleCd, 0.85f);  // beaten: cannot poke a foot in
            o.vx += rx * 7f; o.vy += ry * 7f;
            o.aiT = Math.max(o.aiT, 0.25f);
        }
        events.add(new Ev(E_DRIBBLE, p.team));
        return true;
    }

    public boolean usePower(int team, int slot) {
        Team tm = t[team]; if (slot < 0 || slot > 3 || tm.powers[slot] < 0 || tm.cd[slot] > 0 || tm.uses[slot] <= 0 || pause > 0 || over) return false;
        if (team == 0 && userPowersOff) return false;
        // a goal opens the abilities; online both seats are a player, so both wait for their own
        if (!abilitiesUnlocked(team) && (team == 0 || netCtrl)) return false;
        int id = tm.powers[slot]; int lv = tm.powerLvl[id];
        float scale = 1f + 0.1f * (lv - 1); float cd = 5f;
        float dur = P_DUR[id] * scale;
        Player act = team == 0 ? active : (ball.owner != null && ball.owner.team == 1 ? ball.owner : nearestToBall(1, true, null));
        if (act == null) return false;
        switch (id) {
            case P_FREEZE: {
                int n = 0; java.util.HashSet<Player> done = new java.util.HashSet<Player>();
                while (n < 2) { Player best = null; float bd = 1e9f; for (Player q : t[1 - team].p) { if (q.isKeeper() || done.contains(q)) continue; float dd = dist(q.x, q.y, ball.x, ball.y); if (dd < bd) { bd = dd; best = q; } }
                    if (best == null) break; done.add(best); best.frozen = dur; n++; if (ball.owner == best) { ball.owner = null; ball.vx = ball.vy = 0; ball.noPick = 0.3f; } }
                break; }
            case P_GIANT: act.giant = dur; break;
            case P_ROCKET: {
                Rocket r = new Rocket(); r.team = team; r.x = act.x; r.y = act.y; float fx = act.fx, fy = act.fy;
                if (team == 1 || (team == 0 && Math.abs(moveX) + Math.abs(moveY) < 0.1f)) { Player tgt = nearestOpp(act); if (tgt != null) { float dx = tgt.x - act.x, dy = tgt.y - act.y; float m = (float) Math.sqrt(dx * dx + dy * dy); if (m > 0.1f) { fx = dx / m; fy = dy / m; } } }
                r.vx = fx * 70f; r.vy = fy * 70f; r.life = 1.4f; rockets.add(r); break; }
            case P_SPEED: for (Player q : tm.p) q.boost = dur; break;
            case P_SHIELD: tm.p[GK].shield = dur; break;
            case P_MAGNET: tm.magnet = dur; break;
        }
        tm.uses[slot]--; tm.cd[slot] = Math.min(cd, 5f);
        if (team == 0) userPowers++;
        Ev pe = new Ev(E_POWER, team); pe.arg = id; events.add(pe);
        return true;
    }

    void updateRockets(float dt) {
        for (int i = rockets.size() - 1; i >= 0; i--) {
            Rocket r = rockets.get(i); r.x += r.vx * dt; r.y += r.vy * dt; r.life -= dt;
            boolean dead = r.life <= 0 || r.x < 0 || r.x > W || r.y < 0 || r.y > H;
            if (!dead) for (Player q : t[1 - r.team].p) {
                if (q.giant > 0 && false) continue;
                if (dist(r.x, r.y, q.x, q.y) < q.r() + 1.6f) {
                    q.frozen = q.giant > 0 ? 0.7f : 1.6f; q.vx = r.vx * 0.3f; q.vy = r.vy * 0.3f;
                    if (ball.owner == q) { ball.owner = null; ball.vx = r.vx * 0.4f; ball.vy = r.vy * 0.4f; ball.noPick = 0.4f; }
                    events.add(new Ev(E_HIT, r.team)); dead = true; break;
                }
            }
            if (dead) rockets.remove(i);
        }
    }

    void aiPowers(int team, float dt) {
        Team tm = t[team]; float lvl = tm.aiLevel;
        if (rng.nextFloat() > dt * (1.2f + lvl * 0.15f)) return;
        for (int s = 0; s < 4; s++) {
            int id = tm.powers[s]; if (id < 0 || tm.cd[s] > 0) continue;
            boolean has = ball.owner != null && ball.owner.team == team, theirs = ball.owner != null && ball.owner.team != team;
            boolean use = false;
            float ownGX = ownGoalX(team);
            switch (id) {
                case P_FREEZE: use = theirs && Math.abs(ball.x - ownGX) < 60f; break;
                case P_GIANT: use = has && Math.abs(goalX(team) - ball.x) < 55f; break;
                case P_ROCKET: { Player o = ball.owner; use = theirs && o != null && Math.abs(o.x - ownGX) < 55f; break; }
                case P_SPEED: use = has || (ball.owner == null && rng.nextFloat() < 0.3f); break;
                case P_SHIELD: use = theirs && Math.abs(ball.x - ownGX) < 30f; break;
                case P_MAGNET: use = ball.owner == null && Math.abs(ball.x - 50f) < 40f; break;
            }
            if (use) { usePower(team, s); return; }
        }
    }

    // ---------------- ball ----------------
    final java.util.HashSet<Player> saveCheck = new java.util.HashSet<Player>();

    void updateBall(float dt) {
        Ball b = ball;
        if (b.owner != null) {
            Player o = b.owner; float f = (float) Math.sqrt(o.fx * o.fx + o.fy * o.fy); if (f < 0.01f) { o.fx = dirOf(o.team); o.fy = 0; f = 1; }
            float spd = (float) Math.sqrt(o.vx * o.vx + o.vy * o.vy); float touch = spd > 2f ? 0.55f * (float) Math.abs(Math.sin(o.runPh * 3.1416f)) : 0f;
            float off = o.r() + 1.0f + touch; float tx2 = o.x + o.fx / f * off, ty2 = o.y + o.fy / f * off;
            if (b.ownT < 0.05f) { b.x = tx2; b.y = ty2; } else { float kk = Math.min(1f, dt * 20f); b.x += (tx2 - b.x) * kk; b.y += (ty2 - b.y) * kk; }
            b.ownT += dt; b.vx = o.vx; b.vy = o.vy;
            // losing ball if frozen
            if (o.frozen > 0) { b.owner = null; b.noPick = 0.3f; }
            return;
        }
        if (b.z > 0 || b.vz != 0) { b.z += b.vz * dt; b.vz -= (arena.id % 4 == 3 ? 22f : 48f) * dt; if (b.z <= 0) { b.z = 0; b.vz = Math.abs(b.vz) > 4f ? -b.vz * 0.4f : 0; } }
        // magnet
        for (int ti = 0; ti < 2; ti++) if (t[ti].magnet > 0) {
            Player target = ti == 0 ? active : nearestToBall(1, true, null);
            if (target != null) { float dd = dist(target.x, target.y, b.x, b.y); if (dd < 24f && dd > 0.5f) { b.vx += (target.x - b.x) / dd * 70f * dt; b.vy += (target.y - b.y) / dd * 70f * dt; float sp = (float) Math.sqrt(b.vx * b.vx + b.vy * b.vy); if (sp > 40f) { b.vx *= 40f / sp; b.vy *= 40f / sp; } } }
        }
        // spin curves velocity
        if (Math.abs(b.spin) > 0.01f) { float ang = b.spin * 1.6f * dt; float c = (float) Math.cos(ang), s = (float) Math.sin(ang); float nx = b.vx * c - b.vy * s, ny = b.vx * s + b.vy * c; b.vx = nx; b.vy = ny; b.spin *= (1f - 0.55f * dt); }
        b.x += b.vx * dt; b.y += b.vy * dt;
        float fr = (float) Math.exp(-arena.ballFric * (rainy ? 0.75f : 1f) * dt); b.vx *= fr; b.vy *= fr;
        // goal line: goal, corner or goal kick
        if (b.x <= 0.06f || b.x >= W - 0.06f) {
            if (Math.abs(b.y - GOAL_Y) <= GOAL_HALF && b.z <= 2.7f) { goal(b.x <= 0.06f ? 1 : 0); return; }
            int def = b.x <= 0.06f ? 0 : 1;
            boolean defenderTouched = b.lastTouch != null && b.lastTouch.team == def;
            if (defenderTouched) restart(R_CORNER, 1 - def, b.x <= 0.06f ? 0.6f : W - 0.6f, b.y < GOAL_Y ? 0.6f : H - 0.6f, null);
            else restart(R_GOAL_KICK, def, ownGoalX(def) + dirOf(def) * 6f, GOAL_Y, null);
            return;
        }
        // touchline: throw-in to the side that did not touch it last
        if (b.y <= 0.06f || b.y >= H - 0.06f) {
            int last = b.lastTouch == null ? 0 : b.lastTouch.team;
            restart(R_THROW, 1 - last, b.x, b.y <= 0.06f ? 0.6f : H - 0.6f, null);
            return;
        }
        // keeper save check
        float sp = (float) Math.sqrt(b.vx * b.vx + b.vy * b.vy);
        for (int ti = 0; ti < 2; ti++) {
            Player k = t[ti].p[GK]; float gx = ownGoalX(ti); float d = dirOf(ti);
            if (saveCheck.contains(k) || k.frozen > 1e8f) continue;
            boolean toward = b.vx * d < -10f;
            boolean ctlK = (ti == 0 && k == active && keeperCtl) || (ti == 1 && netCtrl && k == netActive && keeperCtl);
            float reach = 4.2f + k.keep * 0.35f + (k.shield > 0 ? 3f : 0f) + (ctlK && keeperMode == 2 && k.diveT > 0 && (b.y - k.y) * k.diveDir > 0 ? 3f : 0f);
            if (toward && b.z <= 3.2f && Math.abs(b.x - gx) < 16f && dist(k.x, k.y, b.x, b.y) < reach) {
                saveCheck.add(k); if (ti == 0) saves0++; else saves1++;
                float p = 0.3f + 0.06f * k.keep - 0.004f * sp; if (t[ti].boss > 0) p += 0.08f;
                if (ctlK && keeperMode == 2) { boolean ok = k.diveT > 0 && (b.y - k.y) * k.diveDir > 0; p = clamp(p + (ok ? 0.55f : (k.diveT > 0 ? -0.1f : 0f)), 0.1f, 0.95f); }
                else if (ctlK) { float cl = 1f - dist(k.x, k.y, b.x, b.y) / reach; p = clamp(0.3f + 0.6f * cl + (k.diveT > 0 ? 0.3f : 0f), 0.2f, 0.95f); }
                if (k.shield > 0) p = 1f; p = clamp(p, 0.1f, 0.95f);
                if (b.lastTouch != null && b.lastTouch.team == ti) p = 1f;
                if (rng.nextFloat() < p) { b.owner = k; b.lastTouch = k; k.aiT = 0.7f; b.vx = b.vy = 0; k.diveT = 0.9f; k.diveDir = b.y >= k.y ? 1 : -1; events.add(new Ev(E_SAVE, ti)); return; }
            }
        }
        // pickup
        if (b.noPick <= 0 && sp < 52f && b.z < 2.2f) {
            Player best = null; float bd = 1e9f;
            for (int ti = 0; ti < 2; ti++) for (Player p : t[ti].p) {
                if (p.frozen > 0 || p.stun > 0) continue; float dd = dist(p.x, p.y, b.x, b.y) - p.r();
                if (dd < (ti == 0 ? (p == active ? 2.0f : 1.6f) : 1.4f) && dd < bd) { bd = dd; best = p; }
            }
            if (best != null) { b.owner = best; b.lastTouch = best; best.passT = 0; b.vx = b.vy = 0; b.spin = 0; b.ownT = 0.04f; if (best.isKeeper()) best.aiT = 0.6f; }
        } else if (b.noPick <= 0) {
            // fast ball: giants & keepers can still block
            for (int ti = 0; ti < 2; ti++) for (Player p : t[ti].p) {
                if (p.giant > 0 && p.frozen <= 0 && b.z < 3.5f && dist(p.x, p.y, b.x, b.y) - p.r() < 1f && (b.lastTouch == null || b.lastTouch.team != ti)) { b.owner = p; b.lastTouch = p; b.vx = b.vy = 0; return; }
            }
        }
    }

    /** Out of play: hand the ball to the restarting side at the spot and give the other side a step back. */
    void restart(int type, int team, float x, float y, Player taker) {
        restartType = type; restartTeam = team;
        restartX = clamp(x, 1.5f, W - 1.5f); restartY = clamp(y, 1.5f, H - 1.5f);
        ball.owner = null; ball.vx = ball.vy = 0; ball.vz = 0; ball.z = 0; ball.spin = 0; ball.noPick = 0f;
        ball.x = restartX; ball.y = restartY;
        if (taker == null) { float bd = 1e9f; for (Player q : t[team].p) { float dd = dist(q.x, q.y, restartX, restartY); if (dd < bd) { bd = dd; taker = q; } } }
        if (taker != null) {
            taker.x = clamp(restartX - dirOf(team) * 1.4f, 1.5f, W - 1.5f); taker.y = restartY;
            taker.vx = taker.vy = 0; taker.fx = dirOf(team); taker.fy = 0; taker.stun = 0;
            ball.owner = taker; ball.lastTouch = taker;
            if (team == 0 && !taker.isKeeper()) { active = taker; manualT = 0.8f; }
        }
        for (Player q : t[1 - team].p) if (dist(q.x, q.y, restartX, restartY) < 10f) { q.x += (q.x - restartX) * 0.35f; q.y += (q.y - restartY) * 0.35f; }
        pause = Math.max(pause, 1.0f); kickoffPause = true;
        Ev e = new Ev(E_RESTART, team); e.arg = type; events.add(e);
    }

    /** A late tackle: free kick to the man who was fouled. */
    void foul(Player p, Player c) {
        Ev e = new Ev(E_FOUL, p.team); e.who = c; events.add(e);
        c.stun = 0.2f;
        restart(R_FREE, c.team, c.x, c.y, c);
    }

    void goal(int scoringTeam) {
        t[scoringTeam].goals++; lastScorer = scoringTeam;
        Ev ge = new Ev(E_GOAL, scoringTeam);
        if (ball.lastTouch != null && ball.lastTouch.team == scoringTeam) ge.who = ball.lastTouch; else ge.who = t[scoringTeam].p[ST];
        events.add(ge);
        if (scoringTeam == 0 && ball.curveShot && ball.curveT > 0 && ball.lastTouch != null && ball.lastTouch.team == 0) userCurveGoals++;
        goalFlash = 2f;
        if (userTarget > 0 && t[0].goals >= userTarget) { over = true; winner = 0; events.add(new Ev(E_WHISTLE, 0)); return; }
        if (golden) { finish(); return; }
        kickoff(1 - scoringTeam);
        pause = 2.2f;
    }

    /** One-button shoot: auto-aims at the opponent goal. aimY -1..1 picks top/bottom corner; charge 0..1. */
    public boolean userShoot(float charge, float aimY) {
        Player p = active; if (p == null || ball.owner != p || pause > 0 || over) return false;
        if (aimY == 0f) { Player kp = t[1].p[GK]; aimY = kp.y > GOAL_Y ? -0.55f : 0.55f; }
        float gx = goalX(0), gy = GOAL_Y + clamp(aimY, -1f, 1f) * (GOAL_HALF - 1.2f);
        float spin = 0f; float dd = Math.abs(gx - p.x);
        if (Math.abs(aimY) > 0.55f && dd > 20f) { gy += aimY * 6f; spin = -Math.signum(aimY) * 0.7f; }
        float dx = gx - p.x, dy = gy - p.y; shoot(p, dx, dy, clamp(charge, 0.3f, 1f), spin); return true;
    }

    /** Lob/chip: high arcing shot over players and the keeper. Can clear the bar if over-charged. */
    public boolean userLob(float charge, float aimY) {
        Player p = active; if (p == null || ball.owner != p || pause > 0 || over) return false;
        if (aimY == 0f) { Player kp = t[1].p[GK]; aimY = kp.y > GOAL_Y ? -0.55f : 0.55f; }
        float gx = goalX(0), gy = GOAL_Y + clamp(aimY, -1f, 1f) * (GOAL_HALF - 1.2f);
        float pow = clamp(charge, 0.35f, 1f);
        float dx = gx - p.x, dy = gy - p.y;
        shoot(p, dx, dy, pow * 0.62f, 0f);
        ball.vz = 13f + 9f * pow; ball.z = 0.4f; lastShotCharge = pow;
        return true;
    }

    /** Teammate that a pass would reach, given joystick direction (jx,jy), or null. */
    public Player passTarget(float jx, float jy) { return passTarget(0, jx, jy); }

    public Player passTarget(int team, float jx, float jy) {
        Player p = team == 0 ? active : netActive; if (p == null || ball.owner != p) return null;
        float jm = (float) Math.sqrt(jx * jx + jy * jy); Player best = null; float bs = -1e9f;
        for (Player q : t[team].p) {
            if (q == p) continue; if (q.isKeeper()) continue;
            float dx = q.x - p.x, dy = q.y - p.y; float d = (float) Math.sqrt(dx * dx + dy * dy); if (d < 4f) continue;
            float s;
            if (jm > 0.3f) { float al = (dx * jx + dy * jy) / (d * jm); if (al < 0.2f) continue; s = al * 40f - d * 0.15f; }
            else { float open = 30f; for (Player o : t[1 - team].p) open = Math.min(open, dist(q.x, q.y, o.x, o.y)); s = (q.x - p.x) * 0.4f + open - d * 0.2f; }
            if (s > bs) { bs = s; best = q; }
        }
        return best;
    }

    public boolean userPass(float jx, float jy) {
        Player q = passTarget(jx, jy); if (q == null || active == null || pause > 0 || over) return false;
        pass(active, q); return true;
    }

    /** Switch to the teammate closest to the ball (or next closest if already nearest). */
    public void userSwitch() {
        Player cur = active; Player best = null; float bd = 1e9f;
        for (Player q : t[0].p) { if (q.isKeeper() || q == cur) continue; float d = dist(q.x, q.y, ball.x, ball.y); if (d < bd) { bd = d; best = q; } }
        if (best != null) switchTo(best);
    }

    /**
     * A fingerprint of the match, for two phones to compare. Positions are rounded to a
     * quarter of a pitch unit so a last-bit float difference does not raise a false alarm,
     * while any real divergence (a different goal, a different player position) does.
     */
    public long hash() {
        long h = 1125899906842597L;
        h = h * 131 + t[0].goals;
        h = h * 131 + t[1].goals;
        h = h * 131 + Math.round(time * 10f);
        h = h * 131 + Math.round(ball.x * 4f);
        h = h * 131 + Math.round(ball.y * 4f);
        h = h * 131 + Math.round(ball.z * 4f);
        for (int ti = 0; ti < 2; ti++) {
            for (Player p : t[ti].p) {
                h = h * 131 + Math.round(p.x * 4f);
                h = h * 131 + Math.round(p.y * 4f);
            }
        }
        return h;
    }

    /**
     * The guest's display copy of a match: the same teams and names, but never simulated.
     * NetCodec.paint() is the only thing that moves these players.
     */
    public static Sim buildGhost(long seed, int arenaId, int n, int kit0, int kit1, int boss0, int boss1,
                                 int[] powers, String[] names0, String[] names1, float matchLen) {
        int sz = Math.max(MIN_SQUAD, Math.min(MAX_SQUAD, n));
        float[][] st = new float[sz][];
        for (int i = 0; i < sz; i++) st[i] = new float[]{5f, 5f, 5f, 5f};
        Sim s = new Sim(seed, Arena.of(arenaId));
        s.setupTeam(0, st, new int[]{-1, -1, -1, -1}, new int[]{1, 1, 1, 1, 1, 1}, 6f, true, kit0, boss0);
        s.setupTeam(1, st, powers == null ? new int[]{-1, -1, -1, -1} : powers, new int[]{1, 1, 1, 1, 1, 1}, 3f, false, kit1, boss1);
        applyNames(s.t[0].p, names0);
        applyNames(s.t[1].p, names1);
        s.matchLen = matchLen > 0 ? matchLen : 90f;
        s.extraLen = s.matchLen >= 150 ? 45f : 30f;
        s.netCtrl = true;
        s.kickoff(0);
        return s;
    }

    static void applyNames(Player[] ps, String[] names) {
        if (names == null) return;
        for (int i = 0; i < ps.length && i < names.length; i++) {
            if (names[i] != null && !names[i].isEmpty()) ps[i].name = names[i];
        }
    }

    /** Save commentary. team is the SAVE's team - the side whose keeper made the stop - so the line
     *  always names the keeper who actually got the ball and says whose keeper he is. */
    public static String saveCommentary(int team, String keeperName) {
        boolean named = keeperName != null && keeperName.length() > 0;
        String who = named ? "تصدّي " + keeperName : "تصدّي";
        return who + (team == 0 ? " حارسك!" : " حارس الخصم!");
    }

    public static float clamp(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }

    /** Time remaining (regulation or golden). */
    public float timeLeft() { return golden ? Math.max(0, matchLen + extraLen - time) : Math.max(0, matchLen - time); }
}

