package ppitch;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Progression, save data, missions, chests, ladder. Pure Java. */
public class Meta {
    public interface KV { int get(String k, int d); void put(String k, int v); void commit(); }

    public static class MemKV implements KV {
        public java.util.HashMap<String, Integer> m = new java.util.HashMap<String, Integer>();
        public int get(String k, int d) { Integer v = m.get(k); return v == null ? d : v; }
        public void put(String k, int v) { m.put(k, v); }
        public void commit() {}
    }

    public static class Char { public String name; public int role; public float[] base; public int startOwned;
        Char(String n, int r, float sp, float sh, float df, float kp, int so) { name = n; role = r; base = new float[]{sp, sh, df, kp}; startOwned = so; } }

    // role: 0 GK 1 DEF 2 WING 3 STR
    public static final Char[] CHARS = {
        new Char("الصقر", 0, 4, 3, 5, 6, 1), new Char("الجدار", 0, 3, 3, 6, 8, 0),
        new Char("الحصن", 1, 5, 4, 7, 1, 1), new Char("الدرع", 1, 4, 3, 8, 1, 0),
        new Char("البرق", 2, 8, 5, 3, 1, 1), new Char("الفهد", 2, 7, 6, 3, 1, 1),
        new Char("الريح", 2, 9, 4, 2, 1, 0), new Char("الظل", 2, 6, 7, 4, 1, 0),
        new Char("المدفع", 3, 5, 8, 3, 1, 1), new Char("القناص", 3, 5, 9, 2, 1, 0),
        new Char("الهدّاف", 3, 6, 7, 3, 1, 0), new Char("الملك", 3, 7, 8, 4, 1, 0)
    };
    public static final String[] ROLE_NAMES = {"حارس", "مدافع", "جناح", "مهاجم"};
    public static final String[] POWER_NAMES = {"تجميد", "عملاق", "صاروخ", "سرعة", "درع الحارس", "مغناطيس"};
    public static final String[] POWER_DESC = {"يجمّد أقرب لاعبَين للكرة", "تكبر وتصير أسرع وأقوى", "صاروخ يطيّر الخصم ويسقط الكرة", "كل فريقك أسرع", "حارسك يصدّ كل شيء", "الكرة تنجذب إليك"};
    public static final int[] POWER_UNLOCK_COST = {0, 0, 300, 0, 400, 500};
    public static final int[] KIT_COST = {0, 100, 150, 200, 300};
    public static final int[] KIT_COLOR = {0xFF2E86FF, 0xFFE8344E, 0xFFF2B01E, 0xFF22B573, 0xFFA855F7};
    public static final String[] KIT_NAME = {"الأزرق", "الأحمر", "الذهبي", "الأخضر", "البنفسجي"};
    public static final int[] BALL_COST = {0, 80, 120, 200};
    public static final String[] BALL_NAME = {"كلاسيك", "ناري", "جليدي", "ذهبي"};
    public static final int MAX_LV = 10;

    /** Opponent kit colour that stays readable against the player's chosen kit. */
    public int oppKit(int oppIdx) {
        int c = LADDER[oppIdx].color, u = KIT_COLOR[kit()];
        int dr = ((c >> 16) & 255) - ((u >> 16) & 255), dg = ((c >> 8) & 255) - ((u >> 8) & 255), db = (c & 255) - (u & 255);
        if ((float) Math.sqrt(dr * dr + dg * dg + db * db) < 135f) {
            float lum = 0.299f * ((u >> 16) & 255) + 0.587f * ((u >> 8) & 255) + 0.114f * (u & 255);
            return lum > 120f ? 0xFF16181D : 0xFFF2F2F2;
        }
        return c;
    }

    public static class Opp { public String name; public int color; public int boss; public Opp(String n, int c, int b) { name = n; color = c; boss = b; } }
    public static final Opp[] LADDER = {
        new Opp("نجوم الحي", 0xFFE8344E, 0), new Opp("أسود الشارع", 0xFFF28C28, 0), new Opp("فرسان الرمل", 0xFFC9A227, 0),
        new Opp("حامي البوابة (زعيم)", 0xFF7A1FA2, 1),
        new Opp("عواصف الشمال", 0xFF2FA8CC, 0), new Opp("ذئاب الليل", 0xFF3B3B58, 0), new Opp("صقور الجبل", 0xFF2E7D32, 0),
        new Opp("سيّد الجليد (زعيم)", 0xFF1E88E5, 2),
        new Opp("نيران الجنوب", 0xFFD84315, 0), new Opp("ملوك الدلتا", 0xFFAD1457, 0), new Opp("حرس الذهب", 0xFFFFB300, 0),
        new Opp("بطل العالم (زعيم)", 0xFF000000, 3)
    };

    // ----- mission types -----
    public static final String[] MISSION_TEXT = {"سجّل %d أهداف", "افز بـ %d مباريات", "افز دون أن تستقبل هدفاً", "سجّل %d هدفاً بتسديدة ملتوية", "استخدم القوى %d مرات", "اخطف الكرة %d مرات"};

    public final KV kv;
    public Meta(KV kv) { this.kv = kv; ensureDay(today()); }
    public static int today() { return (int) (System.currentTimeMillis() / 86400000L); }

    // ----- basic state -----
    public int coins() { return kv.get("coins", 100); }
    public void addCoins(int n) { kv.put("coins", Math.max(0, coins() + n)); kv.commit(); }
    public int trophies() { return kv.get("trophies", 0); }
    public int ladderOpen() { return kv.get("ladder", 0); } // index of highest unlocked opponent
    public boolean tutorialDone() { return kv.get("tut", 0) == 1; }
    public int matchLen() { return kv.get("mlen", 90); }
    public void cycleMatchLen() { int[] o = {60, 90, 120, 180}; int cur = matchLen(); int n = 60; for (int i = 0; i < o.length; i++) if (o[i] == cur) { n = o[(i + 1) % o.length]; break; } kv.put("mlen", n); kv.commit(); }
    public void setTutorialDone() { kv.put("tut", 1); kv.commit(); }
    public boolean music() { return kv.get("music", 1) == 1; }
    public boolean sfx() { return kv.get("sfx", 1) == 1; }
    public boolean vib() { return kv.get("vib", 1) == 1; }
    public static final String[] CAM_NAMES = {"خلف الكرة", "قريبة", "خلف المرمى"};
    public int pskin() { return kv.get("pskin", 0); }
    public void cyclePskin() { kv.put("pskin", (pskin() + 1) % 6); kv.commit(); }
    public int phair() { return kv.get("phair", 0); }
    public void cyclePhair() { kv.put("phair", (phair() + 1) % 5); kv.commit(); }
    public static final String[] HAIR_NAMES = {"متنوع", "قصير", "حليق", "ربطة رأس", "لحية"};
    public int cam() { return kv.get("cam", 0); }
    public void cycleCam() { kv.put("cam", (cam() + 1) % 3); kv.commit(); }
    public boolean keeperCtl() { return keeperMode() > 0; }
    public int keeperMode() { return kv.get("kmode", 2); }
    public void cycleKeeperMode() { kv.put("kmode", (keeperMode() + 1) % 3); kv.commit(); }
    public static final String[] KMODE_NAMES = {"تلقائي", "عصا + غطس", "غطس باللمس"};
    public int arenaSel() { return kv.get("arenaSel", 0); }
    public void cycleArena() { kv.put("arenaSel", (arenaSel() + 1) % 6); kv.commit(); }
    public static final String[] ARENA_SEL = {"عشوائي", "العشب", "الجليد", "الرمال", "الفضاء", "حسب الخصم"};
    public int sens() { return kv.get("sens", 5); } // 1..10
    public void toggle(String k, int def) { kv.put(k, kv.get(k, def) == 1 ? 0 : 1); kv.commit(); }
    public void setSens(int v) { kv.put("sens", Math.max(1, Math.min(10, v))); kv.commit(); }
    public int wins() { return kv.get("wins", 0); }
    public int goalsTotal() { return kv.get("goalsT", 0); }

    // ----- characters -----
    public int level(int c) { return kv.get("lv" + c, 1); }
    public int cards(int c) { return kv.get("cd" + c, 0); }
    public boolean owned(int c) { return kv.get("own" + c, CHARS[c].startOwned) == 1; }
    public static int unlockCards() { return 5; }
    public int upgradeCoins(int c) { return 40 * level(c); }
    public int upgradeCards(int c) { return level(c) + 1; }
    public boolean canUnlock(int c) { return !owned(c) && cards(c) >= unlockCards(); }
    public boolean unlock(int c) { if (!canUnlock(c)) return false; kv.put("cd" + c, cards(c) - unlockCards()); kv.put("own" + c, 1); autoLineup(); kv.commit(); return true; }
    public boolean canUpgrade(int c) { return owned(c) && level(c) < MAX_LV && coins() >= upgradeCoins(c) && cards(c) >= upgradeCards(c); }
    public boolean upgrade(int c) {
        if (!canUpgrade(c)) return false;
        kv.put("coins", coins() - upgradeCoins(c)); kv.put("cd" + c, cards(c) - upgradeCards(c)); kv.put("lv" + c, level(c) + 1); kv.commit(); return true;
    }
    /** effective stats {spd, shoot, def, keep} 1..10+ */
    public float[] stats(int c) {
        float[] b = CHARS[c].base; float bonus = 0.4f * (level(c) - 1); float[] r = new float[4];
        for (int i = 0; i < 4; i++) r[i] = b[i] + (b[i] >= 4 ? bonus : bonus * 0.3f);
        return r;
    }
    // lineup slots: 0 gk, 1 def, 2 wl, 3 wr, 4 st
    public int lineup(int slot) {
        int def = new int[]{0, 2, 4, 5, 8}[slot];
        int v = kv.get("lu" + slot, def); if (!owned(v)) v = def; return v;
    }
    public void setLineup(int slot, int c) {
        if (!owned(c)) return; int role = CHARS[c].role; int need = slot == 0 ? 0 : slot == 1 ? 1 : slot == 4 ? 3 : 2;
        if (role != need) return;
        if (slot == 2 && lineup(3) == c) kv.put("lu3", lineup(2));
        if (slot == 3 && lineup(2) == c) kv.put("lu2", lineup(3));
        kv.put("lu" + slot, c); kv.commit();
    }
    void autoLineup() {}
    public float[][] teamStats() { float[][] r = new float[5][]; for (int i = 0; i < 5; i++) r[i] = stats(lineup(i)); return r; }

    // ----- powers -----
    public int powerLevel(int p) { return kv.get("pl" + p, POWER_UNLOCK_COST[p] == 0 ? 1 : 0); }
    public boolean powerOwned(int p) { return powerLevel(p) > 0; }
    public boolean unlockPower(int p) { if (powerOwned(p) || coins() < POWER_UNLOCK_COST[p]) return false; kv.put("coins", coins() - POWER_UNLOCK_COST[p]); kv.put("pl" + p, 1); kv.commit(); return true; }
    public int powerUpgradeCost(int p) { return 80 * powerLevel(p); }
    public boolean upgradePower(int p) { if (!powerOwned(p) || powerLevel(p) >= 5 || coins() < powerUpgradeCost(p)) return false; kv.put("coins", coins() - powerUpgradeCost(p)); kv.put("pl" + p, powerLevel(p) + 1); kv.commit(); return true; }
    public boolean equipped(int p) { return (kv.get("eq", (1 << 0) | (1 << 1) | (1 << 3)) >> p & 1) == 1; }
    public int equippedCount() { int n = 0; for (int i = 0; i < 6; i++) if (equipped(i) && powerOwned(i)) n++; return n; }
    public boolean toggleEquip(int p) {
        if (!powerOwned(p)) return false; int m = kv.get("eq", (1 << 0) | (1 << 1) | (1 << 3));
        if (equipped(p)) { if (equippedCount() <= 1) return false; m &= ~(1 << p); } else { if (equippedCount() >= 4) return false; m |= 1 << p; }
        kv.put("eq", m); kv.commit(); return true;
    }
    public int[] equippedList() { int[] r = new int[]{-1, -1, -1, -1}; int n = 0; for (int i = 0; i < 6 && n < 4; i++) if (equipped(i) && powerOwned(i)) r[n++] = i; return r; }
    public int[] powerLevels() { int[] r = new int[6]; for (int i = 0; i < 6; i++) r[i] = Math.max(1, powerLevel(i)); return r; }

    // ----- cosmetics -----
    public boolean kitOwned(int k) { return k == 0 || kv.get("kit" + k, 0) == 1; }
    public int kit() { return kv.get("kitSel", 0); }
    public boolean buyOrSelectKit(int k) { if (!kitOwned(k)) { if (coins() < KIT_COST[k]) return false; kv.put("coins", coins() - KIT_COST[k]); kv.put("kit" + k, 1); } kv.put("kitSel", k); kv.commit(); return true; }
    public boolean ballOwned(int k) { return k == 0 || kv.get("ball" + k, 0) == 1; }
    public int ball() { return kv.get("ballSel", 0); }
    public boolean buyOrSelectBall(int k) { if (!ballOwned(k)) { if (coins() < BALL_COST[k]) return false; kv.put("coins", coins() - BALL_COST[k]); kv.put("ball" + k, 1); } kv.put("ballSel", k); kv.commit(); return true; }

    // ----- missions -----
    public int[] mType = new int[3], mTarget = new int[3], mReward = new int[3];
    public void ensureDay(int day) {
        Random r = new Random(day * 7919L + 13);
        List<Integer> ids = new ArrayList<Integer>(); for (int i = 0; i < 6; i++) ids.add(i); java.util.Collections.shuffle(ids, r);
        for (int i = 0; i < 3; i++) {
            int ty = ids.get(i); mType[i] = ty; int hard = r.nextInt(2);
            switch (ty) { case 0: mTarget[i] = hard == 0 ? 3 : 5; break; case 1: mTarget[i] = hard == 0 ? 1 : 2; break; case 2: mTarget[i] = 1; break;
                case 3: mTarget[i] = hard == 0 ? 1 : 2; break; case 4: mTarget[i] = hard == 0 ? 4 : 6; break; default: mTarget[i] = hard == 0 ? 3 : 5; }
            mReward[i] = 60 + 20 * hard + (ty == 2 ? 30 : 0);
        }
        if (kv.get("mDay", -1) != day) { kv.put("mDay", day); for (int i = 0; i < 3; i++) { kv.put("mp" + i, 0); kv.put("mc" + i, 0); } kv.commit(); }
    }
    public int missionProgress(int i) { return kv.get("mp" + i, 0); }
    public boolean missionClaimed(int i) { return kv.get("mc" + i, 0) == 1; }
    public boolean missionDone(int i) { return missionProgress(i) >= mTarget[i]; }
    public String missionText(int i) { String s = MISSION_TEXT[mType[i]]; return s.contains("%d") ? String.format(s, mTarget[i]) : s; }
    public boolean claim(int i) { if (!missionDone(i) || missionClaimed(i)) return false; kv.put("mc" + i, 1); kv.put("coins", coins() + mReward[i]); kv.commit(); return true; }
    void bump(int type, int n) { for (int i = 0; i < 3; i++) if (mType[i] == type && !missionClaimed(i)) kv.put("mp" + i, Math.min(mTarget[i], missionProgress(i) + n)); }


    // ----- team identity -----
    public static final String[] TEAM_NAMES = {"أنت", "نسور الحارة", "صقور القوى", "فهود المدينة", "رعد الشرق", "أبطال الليل", "نجوم الفجر", "أسود الأطلس"};
    public int crest() { return kv.get("crest", 0); }
    public void setCrest(int c) { kv.put("crest", ((c % 6) + 6) % 6); kv.commit(); }
    public int teamNameIdx() { return kv.get("tname", 0); }
    public void setTeamName(int i) { kv.put("tname", ((i % TEAM_NAMES.length) + TEAM_NAMES.length) % TEAM_NAMES.length); kv.commit(); }
    public String teamName() { return TEAM_NAMES[teamNameIdx()]; }

    // ----- cup tournament (8 teams: quarter, semi, final) -----
    public static final String[] CUP_ROUNDS = {"ربع النهائي", "نصف النهائي", "النهائي"};
    public int cupStage() { return kv.get("cupSt", -1); } // -1 none, 0..2 round, 3 champion, 4 knocked out
    public void cupStart() { kv.put("cupSt", 0); kv.put("cupSeed", (int) (System.nanoTime() & 0x7fffffff)); kv.commit(); }
    static int pick(int a, int b, Random r) { return r.nextFloat() < 0.7f ? Math.max(a, b) : Math.min(a, b); }
    /** t0..t6 = the seven rivals (ascending strength), 7..9 = quarter winners, 10 = AI finalist. */
    public int[] cupBracket() {
        Random r = new Random(kv.get("cupSeed", 1)); List<Integer> l = new ArrayList<Integer>(); for (int i = 0; i < LADDER.length; i++) l.add(i);
        java.util.Collections.shuffle(l, r); int[] t = new int[7]; for (int i = 0; i < 7; i++) t[i] = l.get(i); java.util.Arrays.sort(t);
        int[] o = new int[11]; for (int i = 0; i < 7; i++) o[i] = t[i];
        Random r2 = new Random(kv.get("cupSeed", 1) ^ 0x9e3779b9);
        o[7] = pick(t[1], t[2], r2); o[8] = pick(t[3], t[4], r2); o[9] = pick(t[5], t[6], r2); o[10] = pick(o[8], o[9], r2);
        return o;
    }
    /** Opponent ladder index for the user's current cup round (capped so it stays reachable). */
    public int cupOpp() {
        int[] b = cupBracket(); int open = ladderOpen(); int st = cupStage();
        if (st == 0) return b[0]; if (st == 1) return Math.min(b[7], open + 2); return Math.min(b[10], open + 3);
    }
    public Result finishCup(Sim s) {
        ensureDay(today()); Result r = new Result(); r.goalsFor = s.t[0].goals; r.goalsAgainst = s.t[1].goals; r.win = s.winner == 0; r.draw = s.winner == 2;
        bump(0, r.goalsFor); if (r.win) bump(1, 1); if (r.win && s.cleanSheet()) bump(2, 1); bump(3, s.userCurveGoals); bump(4, s.userPowers); bump(5, s.userTackles);
        kv.put("goalsT", goalsTotal() + r.goalsFor);
        int st = cupStage();
        if (r.draw) { r.coins = 10; }
        else if (r.win) {
            r.coins = new int[]{50, 90, 250}[st]; r.trophyDelta = new int[]{15, 25, 60}[st]; kv.put("wins", wins() + 1); kv.put("cupSt", st + 1);
            if (st == 2) { r.chestTier = 2; int n = 7; r.chestCards = new int[n]; r.chestChars = new int[n]; Random rr = new Random(System.nanoTime());
                for (int i = 0; i < n; i++) { int c = rr.nextInt(CHARS.length); r.chestChars[i] = c; kv.put("cd" + c, cards(c) + 1); } kv.put("cups", kv.get("cups", 0) + 1); }
        } else { r.coins = 10 + 2 * r.goalsFor; kv.put("cupSt", 4); }
        kv.put("trophies", Math.max(0, trophies() + r.trophyDelta)); kv.put("coins", coins() + r.coins); kv.commit(); return r;
    }

    // ----- matches -----
    public static class Result { public boolean win, draw; public int coins, trophyDelta, goalsFor, goalsAgainst; public int[] chestCards; public int[] chestChars; public int chestTier = -1; public boolean unlockedNext; }

    public Result finishMatch(int oppIdx, Sim s) {
        ensureDay(today());
        Result r = new Result(); r.goalsFor = s.t[0].goals; r.goalsAgainst = s.t[1].goals;
        r.win = s.winner == 0; r.draw = s.winner == 2;
        bump(0, r.goalsFor); if (r.win) bump(1, 1); if (r.win && s.cleanSheet()) bump(2, 1);
        bump(3, s.userCurveGoals); bump(4, s.userPowers); bump(5, s.userTackles);
        kv.put("goalsT", goalsTotal() + r.goalsFor);
        if (r.win) {
            r.trophyDelta = 30; r.coins = 30 + 10 * oppIdx + (LADDER[oppIdx].boss > 0 ? 60 : 0);
            kv.put("wins", wins() + 1);
            int diff = r.goalsFor - r.goalsAgainst; r.chestTier = diff >= 3 ? 2 : diff == 2 ? 1 : 0;
            r.coins += new int[]{0, 30, 70}[r.chestTier];
            int n = new int[]{2, 4, 7}[r.chestTier]; r.chestCards = new int[n]; r.chestChars = new int[n];
            Random rr = new Random(System.nanoTime());
            for (int i = 0; i < n; i++) { int c = rr.nextInt(CHARS.length); r.chestChars[i] = c; kv.put("cd" + c, cards(c) + 1); }
            if (oppIdx == ladderOpen() && oppIdx < LADDER.length - 1) { kv.put("ladder", oppIdx + 1); r.unlockedNext = true; }
        } else if (r.draw) { r.coins = 10; r.trophyDelta = 0; }
        else { r.trophyDelta = -Math.min(15, trophies()); r.coins = 8 + 2 * r.goalsFor; }
        kv.put("trophies", Math.max(0, trophies() + r.trophyDelta)); kv.put("coins", coins() + r.coins);
        kv.commit(); return r;
    }

    /** Build a match: user team from save vs ladder opponent. */
    public Sim buildMatch(int oppIdx, long seed) {
        Opp o = LADDER[oppIdx]; int arSel = arenaSel(); int arId = arSel == 0 ? new java.util.Random(seed).nextInt(4) : arSel == 5 ? oppIdx : arSel - 1; Sim s = new Sim(seed, Sim.Arena.of(arId));
        s.setupTeam(0, teamStats(), equippedList(), powerLevels(), 0f, true, kit(), 0);
        s.t[0].aiLevel = 6f;
        float d = oppIdx + 1; float base = 3.0f + d * 0.32f; if (o.boss > 0) base += 0.7f;
        float[][] st = new float[5][];
        for (int i = 0; i < 5; i++) { float sp = base, sh = base, df = base, kp = base; if (i == 0) { kp = base + 1.2f + (o.boss > 0 ? 1.5f : 0); } if (i == 4) sh += 0.8f; st[i] = new float[]{sp, sh, df, kp}; }
        int[] pw = new int[4]; java.util.Random r = new java.util.Random(seed ^ 0x5bd1e995L); int[] all = {0, 1, 2, 3, 4, 5};
        for (int i = 5; i > 0; i--) { int j = r.nextInt(i + 1); int t = all[i]; all[i] = all[j]; all[j] = t; }
        for (int i = 0; i < 4; i++) pw[i] = all[i];
        int[] pl = new int[6]; for (int i = 0; i < 6; i++) pl[i] = 1 + (int) (d / 3f);
        int kitOpp = 1; for (int k = 0; k < KIT_COLOR.length; k++) if (KIT_COLOR[k] == o.color) kitOpp = k;
        s.setupTeam(1, st, pw, pl, 2.5f + d * 0.45f + (o.boss > 0 ? 1.0f : 0f), false, -1, o.boss > 0 ? 1 : 0);
        for (int i = 0; i < 5; i++) s.t[0].p[i].name = CHARS[lineup(i)].name;
        for (int i = 0; i < 5; i++) s.t[1].p[i].name = Sim.NAMES[(oppIdx * 7 + i * 5 + 3) % Sim.NAMES.length];
        s.t[1].kit = -1; s.keeperCtl = keeperCtl(); s.keeperMode = keeperMode(); s.matchLen = matchLen(); s.extraLen = s.matchLen >= 150 ? 45f : 30f; s.kickoff(0); return s;
    }

    // ----- challenges -----
    public static class Chal { public String name, desc; public int len, target, mods, opp, coins;
        Chal(String n, String d, int l, int t, int m, int o, int c) { name = n; desc = d; len = l; target = t; mods = m; opp = o; coins = c; } }
    public static final Chal[] CHALS = {
        new Chal("الهدف السريع", "سجّل هدفين خلال 45 ثانية", 45, 2, 0, 1, 100),
        new Chal("مرمى مفتوح", "سجّل 5 أهداف خلال 60 ثانية. حارسهم غائب!", 60, 5, 2, 0, 120),
        new Chal("العمالقة", "افز على فريق كل لاعبيه عمالقة", 90, 0, 1, 3, 140),
        new Chal("عودة مستحيلة", "تبدأ متأخراً 0-2. افز بالمباراة", 90, 0, 4, 2, 160),
        new Chal("بدون قوى", "افز دون استخدام أي قوة", 90, 0, 32, 4, 180),
        new Chal("جليد خطر", "سجّل 3 أهداف خلال 75 ثانية على الجليد", 75, 3, 0, 5, 200),
        new Chal("خصم سريع", "خصمك أسرع ومتحمس. افز", 90, 0, 8, 6, 220),
        new Chal("رمال ثقيلة", "سجّل 4 أهداف خلال 90 ثانية على الرمال", 90, 4, 0, 6, 240),
        new Chal("قمر الجاذبية", "سجّل 3 أهداف خلال 60 ثانية بجاذبية منخفضة", 60, 3, 0, 3, 260),
        new Chal("بطل التحدي", "عمالقة ومتأخر 0-2 معاً. افز!", 100, 0, 5, 9, 400)
    };
    public boolean chalDone(int i) { return kv.get("ch" + i, 0) == 1; }
    public int hintsLeft() { return kv.get("hints", 4); }
    public void useHint() { kv.put("hints", Math.max(0, hintsLeft() - 1)); kv.commit(); }

    public Sim buildChallenge(int ci, long seed) {
        Chal c = CHALS[ci]; Sim s = buildMatch(c.opp, seed);
        s.matchLen = c.len; s.userTarget = c.target; s.mods = c.mods;
        if ((c.mods & 1) != 0) for (Sim.Player p : s.t[1].p) p.giant = 1e9f;
        if ((c.mods & 2) != 0) { s.t[1].p[0].frozen = 1e9f; }
        if ((c.mods & 4) != 0) s.t[1].goals = 2;
        if ((c.mods & 8) != 0) { s.t[1].aiLevel += 2.5f; for (Sim.Player p : s.t[1].p) p.spd *= 1.12f; }
        if ((c.mods & 32) != 0) s.userPowersOff = true;
        return s;
    }

    public Result finishChallenge(int ci, Sim s) {
        ensureDay(today()); Chal c = CHALS[ci]; Result r = new Result(); r.goalsFor = s.t[0].goals; r.goalsAgainst = s.t[1].goals; r.win = s.winner == 0; r.draw = s.winner == 2;
        bump(0, r.goalsFor); bump(3, s.userCurveGoals); bump(4, s.userPowers); bump(5, s.userTackles);
        if (r.win) {
            bump(1, 1);
            if (!chalDone(ci)) { kv.put("ch" + ci, 1); r.coins = c.coins; r.chestTier = 1; r.chestCards = new int[3]; r.chestChars = new int[3]; Random rr = new Random(System.nanoTime()); for (int i = 0; i < 3; i++) { int ch = rr.nextInt(CHARS.length); r.chestChars[i] = ch; kv.put("cd" + ch, cards(ch) + 1); } r.unlockedNext = true; }
            else r.coins = 20;
        } else r.coins = 5;
        kv.put("coins", coins() + r.coins); kv.commit(); return r;
    }
}
