package ppitch;

public class Tests {
    static int fails = 0, passes = 0;
    static void check(boolean c, String msg) { if (c) passes++; else { fails++; System.out.println("FAIL: " + msg); } }

    /** simple bot standing in for the human: chase the ball, dribble right, shoot near goal. */
    static void bot(Sim s) {
        Sim.Player a = s.active; if (a == null) return;
        if (s.ball.owner == a) {
            float dx = Sim.W - a.x, dy = 30 - a.y; float m = (float) Math.sqrt(dx * dx + dy * dy);
            s.moveX = dx / m; s.moveY = dy / m * 0.6f;
            if (Math.abs(Sim.W - a.x) < 30) s.shoot(a, dx, dy + (s.rng.nextFloat() - 0.5f) * 8f, 1f, s.rng.nextFloat() < 0.3f ? 0.6f : 0f);
        } else {
            float dx = s.ball.x - a.x, dy = s.ball.y - a.y; float m = Math.max(0.1f, (float) Math.sqrt(dx * dx + dy * dy)); s.moveX = dx / m; s.moveY = dy / m;
            if (m < 4) s.userTackle();
        }
        if (s.rng.nextFloat() < 0.01f) s.usePower(0, s.rng.nextInt(4));
    }

    static Sim play(Meta m, int opp, long seed) {
        Sim s = m.buildMatch(opp, seed);
        int guard = 0;
        while (!s.over && guard++ < 60 * 200) { bot(s); s.step(1f / 60f); }
        return s;
    }

    public static void main(String[] a) {
        // 1. match always terminates, scores sane
        Meta m = new Meta(new Meta.MemKV());
        { Meta ma = new Meta(new Meta.MemKV()); java.util.HashSet<Integer> seen = new java.util.HashSet<Integer>(); for (int i = 0; i < 60; i++) seen.add(ma.buildMatch(0, 1000L + i * 7919L).arena.id % 4); check(seen.size() == 4, "random arena covers all 4: " + seen); ma.kv.put("arenaSel", 3); check(ma.buildMatch(0, 5L).arena.id % 4 == 2, "arena select sand"); ma.kv.put("arenaSel", 5); check(ma.buildMatch(1, 5L).arena.id % 4 == 1, "arena by opponent"); ma.kv.put("kmode", 2); check(ma.buildMatch(0, 5L).keeperMode == 2, "keeper mode applied"); }
        int totalGoals = 0, ends = 0; int[] res = new int[3];
        for (int i = 0; i < 24; i++) { Sim s = play(m, i % 12, 100 + i); if (s.over) ends++; totalGoals += s.t[0].goals + s.t[1].goals; res[s.winner]++; check(s.time <= 90 + 30 + 1, "time bound " + s.time); }
        check(ends == 24, "all matches end");
        check(totalGoals >= 8 && totalGoals <= 24 * 30, "goal count plausible: " + totalGoals);
        System.out.println("24 matches: goals=" + totalGoals + " user/opp/draw=" + res[0] + "/" + res[1] + "/" + res[2]);

        // 2. determinism
        Sim s1 = play(new Meta(new Meta.MemKV()), 3, 42), s2 = play(new Meta(new Meta.MemKV()), 3, 42);
        check(s1.t[0].goals == s2.t[0].goals && s1.t[1].goals == s2.t[1].goals && Math.abs(s1.time - s2.time) < 1e-3, "deterministic with same seed");

        // 3. ball/players stay in bounds
        Sim s = m.buildMatch(1, 7); boolean inb = true;
        for (int i = 0; i < 60 * 60; i++) { bot(s); s.step(1f / 60f); for (int ti = 0; ti < 2; ti++) for (Sim.Player p : s.t[ti].p) if (p.x < 0 || p.x > 100 || p.y < 0 || p.y > 60) inb = false; if (s.ball.y < -0.5f || s.ball.y > 60.5f) inb = false; }
        check(inb, "everything stays in bounds");

        // 4. goal logic: ball into open net scores for right team
        s = new Sim(1, Sim.Arena.of(0)); float[][] st = new float[5][]; for (int i = 0; i < 5; i++) st[i] = new float[]{5, 5, 5, 5};
        s.setupTeam(0, st, new int[]{0, 1, 3, -1}, new int[]{1,1,1,1,1,1}, 0, true, 0, 0); s.setupTeam(1, st, new int[]{0, 1, 3, -1}, new int[]{1,1,1,1,1,1}, 5, false, -1, 0);
        s.kickoff(0); s.pause = 0; s.kickoffPause = false; s.ball.owner = null; s.ball.x = 95; s.ball.y = 30; s.ball.vx = 40; s.ball.vy = 0; s.t[1].p[0].y = 5; s.t[1].p[0].x = 97;
        s.saveCheck.add(s.t[1].p[0]);
        for (int i = 0; i < 30; i++) s.step(1f / 60f);
        check(s.t[0].goals == 1, "user scores into right goal, goals=" + s.t[0].goals);
        check(s.kickoffPause || s.pause > 0, "kickoff pause after goal");

        // 5. powers
        s = new Sim(2, Sim.Arena.of(0)); s.setupTeam(0, st, new int[]{0, 1, 3, 2}, new int[]{1,1,1,1,1,1}, 0, true, 0, 0); s.setupTeam(1, st, new int[]{0, 1, 3, 2}, new int[]{1,1,1,1,1,1}, 0, false, -1, 0);
        s.kickoff(0); s.pause = 0; for (int q = 0; q < 4; q++) s.t[0].cd[q] = 0;
        check(s.usePower(0, 0), "freeze usable"); int fr = 0; for (Sim.Player p : s.t[1].p) if (p.frozen > 0) fr++; check(fr == 2, "freeze hits 2 opponents: " + fr);
        check(!s.usePower(0, 0), "freeze on cooldown");
        check(s.usePower(0, 1), "giant"); check(s.active.giant > 0, "active is giant");
        check(s.usePower(0, 2), "speed"); check(s.t[0].p[1].boost > 0, "team boosted");
        check(s.usePower(0, 3), "rocket"); check(s.rockets.size() == 1, "rocket spawned");
        // cooldown ends
        for (int i = 0; i < 60 * 20; i++) s.step(1f / 60f);
        check(s.t[0].cd[0] <= 0, "cooldown expires");

        // 6. keeper shield always saves
        s = new Sim(3, Sim.Arena.of(0)); s.setupTeam(0, st, new int[]{4, -1, -1, -1}, new int[]{1,1,1,1,1,1}, 0, true, 0, 0); s.setupTeam(1, st, new int[]{4, -1, -1, -1}, new int[]{1,1,1,1,1,1}, 5, false, -1, 0);
        int saved = 0;
        for (int k = 0; k < 20; k++) { s = new Sim(10 + k, Sim.Arena.of(0)); s.setupTeam(0, st, new int[]{4, -1, -1, -1}, new int[]{1,1,1,1,1,1}, 0, true, 0, 0); s.setupTeam(1, st, new int[]{4, -1, -1, -1}, new int[]{1,1,1,1,1,1}, 5, false, -1, 0);
            s.kickoff(0); s.pause = 0; s.ball.owner = null; s.ball.x = 80; s.ball.y = 30; s.ball.vx = 60; s.ball.vy = 0; s.t[1].p[0].shield = 5; s.t[1].p[0].x = 96; s.t[1].p[0].y = 30; s.ball.lastTouch = s.t[0].p[4];
            for (int i = 0; i < 40; i++) s.step(1f / 60f); if (s.t[0].goals == 0) saved++; }
        check(saved == 20, "shielded keeper saves all: " + saved);

        // 7. golden goal & tie
        s = new Sim(5, Sim.Arena.of(0)); s.setupTeam(0, st, new int[]{4,-1,-1,-1}, new int[]{1,1,1,1,1,1}, 0, true, 0, 0); s.setupTeam(1, st, new int[]{4,-1,-1,-1}, new int[]{1,1,1,1,1,1}, 5, false, -1, 0);
        s.kickoff(0); s.pause = 0; s.time = 89.99f; s.step(0.05f); check(s.golden, "tie at 90 -> golden goal");
        s.time = 119.9f; s.step(0.3f); check(s.over && s.winner == 2, "still tied after golden window -> draw");
        s = new Sim(6, Sim.Arena.of(0)); s.setupTeam(0, st, new int[]{4,-1,-1,-1}, new int[]{1,1,1,1,1,1}, 0, true, 0, 0); s.setupTeam(1, st, new int[]{4,-1,-1,-1}, new int[]{1,1,1,1,1,1}, 5, false, -1, 0);
        s.kickoff(0); s.pause = 0; s.t[0].goals = 1; s.time = 89.99f; s.step(0.05f); check(s.over && s.winner == 0, "lead at 90 wins");

        // 8. progression
        Meta.MemKV kv = new Meta.MemKV(); m = new Meta(kv);
        check(m.coins() == 100, "start coins"); check(m.owned(0) && m.owned(2) && m.owned(4) && m.owned(5) && m.owned(8), "starting squad owned");
        check(!m.owned(1), "locked char"); check(m.lineup(0) == 0 && m.lineup(4) == 8, "default lineup");
        check(m.powerOwned(0) && m.powerOwned(1) && m.powerOwned(3) && !m.powerOwned(2), "starting powers");
        check(!m.unlockPower(2), "cannot unlock rocket with 100 coins"); m.addCoins(500); check(m.unlockPower(2), "unlock rocket"); check(m.coins() == 300, "coins deducted " + m.coins());
        check(m.toggleEquip(2), "rocket equips as 4th power"); check(!m.toggleEquip(4) , "5th power refused (shield not owned)");
        Sim ms = play(m, 0, 1); Meta.Result r = m.finishMatch(0, ms);
        check(m.coins() >= 300, "coins grow after match");
        if (r.win) { check(r.chestCards.length >= 2, "chest on win"); check(m.ladderOpen() == 1, "next opponent unlocked"); check(m.trophies() == 30, "trophies +30"); }
        else check(m.trophies() == 0, "no negative trophies");
        // unlock via cards
        kv.put("cd1", 5); check(m.unlock(1), "unlock char via 5 cards"); check(m.owned(1) && m.cards(1) == 0, "owned, cards spent");
        m.setLineup(0, 1); check(m.lineup(0) == 1, "lineup swap keeper"); m.setLineup(0, 4); check(m.lineup(0) == 1, "wrong role rejected");
        kv.put("cd4", 10); kv.put("coins", 1000); int lv = m.level(4); check(m.upgrade(4) && m.level(4) == lv + 1, "upgrade char");
        float[] s0 = new Meta(new Meta.MemKV()).stats(4), s1b = m.stats(4); check(s1b[0] > s0[0], "upgrade raises stats");
        kv.put("coins", 0); check(!m.upgradePower(0), "no coins no upgrade");
        // missions deterministic per day and claim
        Meta a1 = new Meta(new Meta.MemKV()), a2 = new Meta(new Meta.MemKV()); a1.ensureDay(20000); a2.ensureDay(20000); boolean same = true; for (int i = 0; i < 3; i++) if (a1.mType[i] != a2.mType[i]) same = false; check(same, "missions same per day");
        a1.ensureDay(20001); a2.ensureDay(20000); boolean diff = false; for (int i = 0; i < 3; i++) if (a1.mType[i] != a2.mType[i] || a1.mTarget[i] != a2.mTarget[i]) diff = true; check(diff, "missions change per day (usually)");
        Meta mm = new Meta(new Meta.MemKV()); int day = Meta.today(); mm.ensureDay(day);
        for (int i = 0; i < 3; i++) { mm.kv.put("mp" + i, mm.mTarget[i]); int c0 = mm.coins(); check(mm.claim(i), "claim mission"); check(mm.coins() == c0 + mm.mReward[i], "reward paid"); check(!mm.claim(i), "no double claim"); }
        // cosmetics
        check(!m.buyOrSelectKit(4), "cannot buy kit without coins"); m.addCoins(400); check(m.buyOrSelectKit(4) && m.kit() == 4, "buy+select kit");
        // opponent difficulty grows
        int g0 = 0, g1 = 0; Meta mx = new Meta(new Meta.MemKV());
        for (int i = 0; i < 8; i++) { g0 += play(mx, 0, 500 + i).t[1].goals; g1 += play(mx, 11, 500 + i).t[1].goals; }
        System.out.println("opponent goals vs ladder 0: " + g0 + ", vs ladder 11: " + g1);
        check(g1 >= g0, "last opponent scores at least as much as first");
        // arenas
        check(Sim.Arena.of(1).accel < Sim.Arena.of(0).accel, "ice slides"); check(Sim.Arena.of(2).speedMul < 1, "sand slows"); check(Sim.Arena.of(3).shotMul > 1, "low gravity stronger shots");
        for (int o = 0; o < 12; o += 1) { int w = 0, n = 10; Meta mz = new Meta(new Meta.MemKV()); for (int i = 0; i < n; i++) if (play(mz, o, 900 + i).winner == 0) w++; System.out.println("bot wins vs ladder " + o + ": " + w + "/" + n); }
        // v0.3: limited power uses
        {
            Sim sp = m.buildMatch(0, 42); sp.pause = 0;
            int slot = -1; for (int i = 0; i < 4; i++) if (sp.t[0].powers[i] >= 0) { slot = i; break; }
            check(slot >= 0, "user has at least one power equipped");
            int expect = 2 + sp.t[0].powerLvl[sp.t[0].powers[slot]] / 2;
            check(sp.t[0].uses[slot] == expect, "power uses = 2 + level/2");
            sp.t[0].cd[slot] = 0; int ok = 0; while (sp.usePower(0, slot)) { ok++; sp.t[0].cd[slot] = 0; if (ok > 9) break; }
            check(ok == expect, "power stops after uses exhausted, got " + ok + " want " + expect);
        }
        // v0.3: lob lifts the ball, stays airborne over reach, charged ground shot stays low
        {
            Sim sl = m.buildMatch(0, 43); sl.pause = 0;
            Sim.Player la = sl.active; sl.ball.owner = la; la.x = 70; la.y = 30; la.fx = 1; la.fy = 0;
            check(sl.userLob(1f, 0f), "lob fires");
            check(sl.ball.vz > 12f, "lob lifts ball, vz=" + sl.ball.vz);
            for (int i = 0; i < 12; i++) sl.step(1f / 60f); // 0.2s in
            check(sl.ball.z > 2.2f || sl.ball.vz != 0, "lob still airborne");
            Sim sg = m.buildMatch(0, 44); sg.pause = 0;
            Sim.Player la2 = sg.active; sg.ball.owner = la2; la2.x = 70; la2.y = 30; la2.fx = 1; la2.fy = 0;
            check(sg.userShoot(1f, 0f), "charged shot fires");
            check(sg.ball.vz < 12f, "ground shot lower than lob");
        }
        // v0.3: match length setting
        {
            m.kv.put("mlen", 60); check(m.buildMatch(0, 45).matchLen == 60f, "match length 60 applies");
            m.kv.put("mlen", 180); check(m.buildMatch(0, 46).matchLen == 180f, "match length 180 applies");
            check(m.buildChallenge(0, 47).matchLen == 45f, "challenge keeps its own length");
            m.kv.put("mlen", 90);
        }
        System.out.println("passes=" + passes + " fails=" + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}

