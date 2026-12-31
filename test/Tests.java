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
        check(!s.usePower(0, 0), "abilities locked before the first goal");
        s.t[0].goals = 1;
        check(s.usePower(0, 0), "freeze usable"); int fr = 0; for (Sim.Player p : s.t[1].p) if (p.frozen > 0) fr++; check(fr == 2, "freeze hits 2 opponents: " + fr);
        check(!s.usePower(0, 0), "freeze on cooldown");
        s.t[0].cd[1] = 0; check(s.usePower(0, 1), "giant"); check(s.active.giant > 0, "active is giant");
        s.t[0].cd[2] = 0; check(s.usePower(0, 2), "speed"); check(s.t[0].p[1].boost > 0, "team boosted");
        s.t[0].cd[3] = 0; check(s.usePower(0, 3), "rocket"); check(s.rockets.size() == 1, "rocket spawned");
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
        s.kickoff(0); s.pause = 0; s.halfSent = true; s.time = 89.99f; s.step(0.05f); check(s.golden, "tie at 90 -> golden goal");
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
            int expect = 3;
            check(sp.t[0].uses[slot] == expect, "power uses = 3 per match");
            sp.t[0].goals = 1;
            sp.t[0].cd[slot] = 0; check(sp.usePower(0, slot), "ability fires once unlocked");
            check(Math.abs(sp.t[0].cd[slot] - 5f) < 0.01f, "cooldown is 5s, got " + sp.t[0].cd[slot]);
            int ok = 1; while (ok < 9) { sp.t[0].cd[slot] = 0; if (!sp.usePower(0, slot)) break; ok++; }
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
        // v0.34: any squad size from 5 to 10 builds, plays and stays on the pitch
        {
            for (int n = Sim.MIN_SQUAD; n <= Sim.MAX_SQUAD; n++) {
                Meta mq = new Meta(new Meta.MemKV()); mq.setSquadN(n);
                Sim sn = mq.buildMatch(2, 900 + n);
                check(sn.t[0].p.length == n && sn.t[1].p.length == n, "squad " + n + " v " + n + " both sides");
                int guard = 0;
                while (!sn.over && guard++ < 60 * 240) { bot(sn); sn.step(1f / 60f); }
                check(sn.over, "squad " + n + " match ends");
                boolean ok = true;
                for (int ti = 0; ti < 2; ti++) for (Sim.Player q : sn.t[ti].p) if (q.x < 0 || q.x > 100 || q.y < 0 || q.y > 60) ok = false;
                check(ok, "squad " + n + " players stay in bounds");
                java.util.HashSet<Integer> nums = new java.util.HashSet<Integer>();
                for (Sim.Player q : sn.t[0].p) nums.add(q.num);
                check(nums.size() == n, "squad " + n + " shirt numbers unique");
            }
        }
        // formation: keeper first, nobody stacked on a teammate
        {
            for (int n = Sim.MIN_SQUAD; n <= Sim.MAX_SQUAD; n++) {
                int[][] f = Sim.formation(n);
                check(f.length == n && f[0][0] == Sim.GK, "formation " + n + " starts with the keeper");
                boolean spread = true;
                for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) {
                    float dx = f[i][1] - f[j][1], dy = f[i][2] - f[j][2];
                    if (Math.sqrt(dx * dx + dy * dy) < 6f) spread = false;
                }
                check(spread, "formation " + n + " leaves space between players");
            }
        }
        // save commentary names the keeper who made the stop, on the right side
        {
            String mine = Sim.saveCommentary(0, "الصقر"), theirs = Sim.saveCommentary(1, "سالم");
            check(mine.contains("الصقر") && mine.contains("حارسك"), "save by your keeper reads as yours: " + mine);
            check(theirs.contains("سالم") && theirs.contains("الخصم") && !theirs.contains("حارسك"), "save by their keeper reads as theirs: " + theirs);
        }
        // every E_SAVE carries the keeper's own team (the bug Ahmad heard in commentary)
        {
            Sim se = new Meta(new Meta.MemKV()).buildMatch(1, 4242);
            se.matchLen = 600f; boolean ok = true; int saves = 0; int guard = 0;
            while (!se.over && guard++ < 60 * 400) {
                bot(se); se.step(1f / 60f);
                for (Sim.Ev e : se.events) if (e.type == Sim.E_SAVE) { saves++; if (se.ball.owner != se.t[e.team].p[Sim.GK]) ok = false; }
            }
            check(ok && saves > 0, "every save belongs to the keeper of its team, saves=" + saves);
        }
        // difficulty and squad size reach the built match
        {
            Meta md = new Meta(new Meta.MemKV());
            md.setDifficulty(0); float easy = md.buildMatch(6, 77).t[1].baseAi;
            md.setDifficulty(3); float hard = md.buildMatch(6, 77).t[1].baseAi;
            check(hard > easy + 2f, "difficulty raises opponent level: " + easy + " -> " + hard);
            check(md.difficulty() == 3, "difficulty stored");
            md.setSquadN(10); check(md.squadN() == 10, "squad stored");
            md.setSquadN(99); check(md.squadN() == 10, "squad clamps high");
            md.setSquadN(1); check(md.squadN() == 5, "squad clamps low");
            md.setMatchLen(180); check(md.buildMatch(3, 78).matchLen == 180f, "pre-match length applies");
        }
        // freeze with a big squad still freezes exactly two different players
        {
            Sim sf = new Sim(9, Sim.Arena.of(0)); float[][] st10 = new float[10][];
            for (int i = 0; i < 10; i++) st10[i] = new float[]{5, 5, 5, 5};
            sf.setupTeam(0, st10, new int[]{0, 1, 3, 2}, new int[]{1, 1, 1, 1, 1, 1}, 0, true, 0, 0);
            sf.setupTeam(1, st10, new int[]{0, 1, 3, 2}, new int[]{1, 1, 1, 1, 1, 1}, 0, false, -1, 0);
            sf.kickoff(0); sf.pause = 0; for (int q = 0; q < 4; q++) sf.t[0].cd[q] = 0; sf.t[0].goals = 1;
            check(sf.usePower(0, 0), "freeze usable at 10 v 10");
            int frz = 0; for (Sim.Player p : sf.t[1].p) if (p.frozen > 0) frz++;
            check(frz == 2, "freeze hits 2 of 10: " + frz);
        }
        // v0.36: the dribble button beats the man on your right, the ball stays with you
        {
            Sim sd = m.buildMatch(0, 77); sd.pause = 0; sd.kickoffPause = false;
            Sim.Player da = sd.active; sd.ball.owner = da; da.x = 40; da.y = 30; da.fx = 1; da.fy = 0; da.vx = 0; da.vy = 0;
            Sim.Player d = sd.t[1].p[1]; d.x = 42.5f; d.y = 31f; d.tackleCd = 0;
            float y0 = da.y;
            check(sd.userDribble(), "dribble fires");
            check(sd.ball.owner == da, "ball stays with the dribbler");
            check(da.vy > 0.5f, "pushed to his right, vy=" + da.vy);
            for (int i = 0; i < 12; i++) sd.step(1f / 60f);
            check(da.y > y0 + 0.05f, "he steps to his right, y " + y0 + " -> " + da.y);
            check(d.tackleCd > 0.5f, "the beaten defender cannot tackle");
            check(da.dribCd > 2f, "dribble cooldown set");
            check(!sd.userDribble(), "dribble blocked during cooldown");
            for (int i = 0; i < 60 * 3; i++) sd.step(1f / 60f);
            check(da.dribCd <= 0, "dribble back after ~2.5s");
        }
        // unlock is per match: a new match starts locked again
        {
            Sim su = m.buildMatch(0, 78); check(!su.abilitiesUnlocked(), "new match starts locked");
            su.t[0].goals = 1; check(su.abilitiesUnlocked(), "first goal unlocks");
            su.kickoff(1); check(su.abilitiesUnlocked(), "kickoff after a goal does not re-lock");
            Sim su2 = m.buildMatch(0, 79); check(!su2.abilitiesUnlocked(), "the next match is locked again");
        }
        // v0.39: the ball leaving the pitch becomes a restart, not a bounce
        {
            Sim sr = m.buildMatch(0, 91); sr.pause = 0; sr.kickoffPause = false;
            sr.ball.owner = null; sr.ball.x = 50; sr.ball.y = 0.5f; sr.ball.vx = 0; sr.ball.vy = -30f; sr.ball.lastTouch = sr.t[0].p[2];
            sr.step(1f / 60f);
            check(sr.restartType == Sim.R_THROW && sr.restartTeam == 1, "touchline gives a throw-in to the other side: " + sr.restartType + "/" + sr.restartTeam);
            check(sr.ball.owner != null && sr.ball.owner.team == 1, "throw-in is taken by the right side");
            check(sr.pause > 0.5f, "play stops for the restart");
            Sim sc = m.buildMatch(0, 92); sc.pause = 0; sc.kickoffPause = false;
            sc.ball.owner = null; sc.ball.x = 99.5f; sc.ball.y = 20f; sc.ball.vx = 30f; sc.ball.vy = 0; sc.ball.lastTouch = sc.t[1].p[2];
            sc.step(1f / 60f);
            check(sc.restartType == Sim.R_CORNER && sc.restartTeam == 0, "defender behind his own line gives a corner: " + sc.restartType + "/" + sc.restartTeam);
            Sim sk = m.buildMatch(0, 93); sk.pause = 0; sk.kickoffPause = false;
            sk.ball.owner = null; sk.ball.x = 99.5f; sk.ball.y = 20f; sk.ball.vx = 30f; sk.ball.vy = 0; sk.ball.lastTouch = sk.t[0].p[2];
            sk.step(1f / 60f);
            check(sk.restartType == Sim.R_GOAL_KICK && sk.restartTeam == 1, "attacker behind the line gives a goal kick: " + sk.restartType + "/" + sk.restartTeam);
        }
        // v0.39: half time holds play for a break, then the sides change ends
        {
            Sim sh = m.buildMatch(0, 94); sh.pause = 0; sh.matchLen = 60f;
            boolean before = sh.onLeft(0);
            sh.time = 29.9f; sh.step(0.2f);
            check(sh.halfSent, "half time flagged");
            check(sh.pause > 4f, "half time break holds play, pause=" + sh.pause);
            for (int i = 0; i < 60 * 7; i++) sh.step(1f / 60f);
            check(sh.onLeft(0) != before, "sides swapped after the break");
            check(sh.t[0].goals == 0 && sh.t[1].goals == 0, "the swap does not change the score");
        }
        // v0.40: the career is three seasons of twelve stages
        {
            Meta msn = new Meta(new Meta.MemKV());
            check(msn.season() == 1 && msn.careerStage() == 1, "career starts at season 1, stage 1");
            check(msn.careerStages() == 36, "36 stages in the career");
            msn.kv.put("ladder", 11); msn.kv.commit();
            Sim s12 = msn.buildMatch(11, 501); s12.t[0].goals = 2; s12.t[1].goals = 0; s12.winner = 0; msn.finishMatch(11, s12);
            check(msn.season() == 2 && msn.ladderOpen() == 0, "season 1 rolls into season 2");
            check(msn.careerStage() == 13, "stage counter continues, got " + msn.careerStage());
            msn.kv.put("ladder", 11); msn.kv.commit();
            Sim s24 = msn.buildMatch(11, 502); s24.t[0].goals = 1; s24.t[1].goals = 0; s24.winner = 0; msn.finishMatch(11, s24);
            check(msn.season() == 3, "season 2 rolls into season 3");
            msn.kv.put("ladder", 11); msn.kv.commit();
            Sim s36 = msn.buildMatch(11, 503); s36.t[0].goals = 1; s36.t[1].goals = 0; s36.winner = 0; msn.finishMatch(11, s36);
            check(msn.careerDone() && msn.season() == 3, "career completes after three seasons");
            check(msn.seasonLift() > 0.5f, "later seasons are harder, lift=" + msn.seasonLift());
            Meta mdiv = new Meta(new Meta.MemKV());
            check(mdiv.division() == 1 && mdiv.divName().equals("القسم الثاني"), "a new career starts in the second division");
        }
        // v0.41: twenty-player squad and four pre-match formations
        {
            Meta mf = new Meta(new Meta.MemKV());
            check(Meta.CHARS.length == 20, "roster holds twenty players, got " + Meta.CHARS.length);
            boolean shapeOk = true, diffOk = false, roleOk = true, boundOk = true;
            for (int n = Sim.MIN_SQUAD; n <= Sim.MAX_SQUAD; n++) {
                java.util.HashSet<String> seen = new java.util.HashSet<String>();
                for (int f = 0; f < Sim.formCount(); f++) {
                    int[][] sh = Sim.formation(n, f);
                    if (sh.length != n) shapeOk = false;
                    if (sh[0][0] != Sim.GK) shapeOk = false;
                    int[] ln = Sim.formLines(n, f);
                    if (ln[0] + ln[1] + ln[2] != n - 1) roleOk = false;
                    StringBuilder sig = new StringBuilder();
                    for (int i = 0; i < n; i++) {
                        if (sh[i][1] < 0 || sh[i][1] > 47 || sh[i][2] < 0 || sh[i][2] > 60) boundOk = false;
                        sig.append(sh[i][0]).append(',').append(sh[i][1]).append(',').append(sh[i][2]).append(';');
                    }
                    seen.add(sig.toString());
                }
                if (seen.size() > 1) diffOk = true;
            }
            check(shapeOk, "every formation fields exactly n players with a keeper first");
            check(roleOk, "formation lines add up to the outfield players");
            check(boundOk, "formation positions stay on the pitch and in its own half at kick-off");
            check(diffOk, "the four shapes really differ");
            int[] lb = Sim.formLines(10, 0), la = Sim.formLines(10, 1), ld = Sim.formLines(10, 2), lp = Sim.formLines(10, 3);
            check(ld[0] > lb[0] && lb[0] > lp[0], "defensive shape puts more at the back, pressing fewer: " + ld[0] + "/" + lb[0] + "/" + lp[0]);
            check(lp[1] > lb[1] && lb[1] >= la[1], "pressing loads the midfield: " + lp[1] + "/" + lb[1] + "/" + la[1]);
            check(ld[2] >= 1 && lp[2] >= 1, "every shape keeps a striker up front");
            System.out.println("shapes at 10: balanced " + Sim.formLabel(10, 0) + ", attacking " + Sim.formLabel(10, 1) + ", defensive " + Sim.formLabel(10, 2) + ", pressing " + Sim.formLabel(10, 3));
            mf.setSquadN(10);
            boolean lineupOk = true;
            for (int f = 0; f < Sim.formCount(); f++) {
                int[] who = mf.teamChars(10, f);
                java.util.HashSet<Integer> uniq = new java.util.HashSet<Integer>();
                for (int i = 0; i < who.length; i++) {
                    if (who[i] < 0) continue;
                    if (!uniq.add(who[i]) || !mf.owned(who[i])) lineupOk = false;
                    if (i == 0 && Meta.CHARS[who[i]].role != 0) lineupOk = false;
                }
            }
            check(lineupOk, "each slot gets one owned player of the right role, no duplicates");
            check(mf.form() == 0 && Sim.clampForm(9) == 3 && Sim.clampForm(-2) == 0, "formation selection is clamped");
            mf.setForm(2); Sim sBack = mf.buildMatch(0, 77L);
            mf.setForm(3); Sim sPress = mf.buildMatch(0, 77L);
            int bd = 0, pd = 0;
            for (Sim.Player pp : sBack.t[0].p) if (pp.role == Sim.DEF) bd++;
            for (Sim.Player pp : sPress.t[0].p) if (pp.role == Sim.DEF) pd++;
            check(bd == Sim.formLines(10, 2)[0] && pd == Sim.formLines(10, 3)[0] && bd > pd, "the built match fields the chosen shape: " + bd + "/" + pd);
            check(sBack.t[0].p[0].name.equals(Meta.CHARS[mf.lineup(0)].name), "keeper keeps his name from the lineup");
        }
        // v0.42: FPS readout, match speed, extra cameras, full pause menu
        {
            Meta mv = new Meta(new Meta.MemKV());
            check(!mv.fpsOn(), "the frames readout starts off");
            mv.toggleFps(); check(mv.fpsOn(), "the readout can be switched on");
            check(mv.speed() == 1 && Math.abs(mv.speedMul() - 1f) < 1e-4f, "match speed starts normal");
            mv.setSpeed(0); check(mv.speedMul() < 1f, "slower speed scales the clock down");
            mv.setSpeed(2); check(mv.speedMul() > 1f, "faster speed scales the clock up");
            mv.setSpeed(9); check(mv.speed() == 2, "speed clamps at the top"); mv.setSpeed(-3); check(mv.speed() == 0, "speed clamps at the bottom");
            mv.setSound(false); check(!mv.music() && !mv.sfx(), "one switch silences music and effects");
            mv.setSound(true); check(mv.music() && mv.sfx(), "and turns both back on");
            mv.setVib(false); check(!mv.vib(), "vibration switches off");
            check(Meta.CAM_NAMES.length == 9 && Meta.CAM_NAMES[8].equals("تلقائية"), "nine camera angles, automatic still last");
            // the new angles must be real camera positions, not copies of an old one
            Sim sc = new Meta(new Meta.MemKV()).buildMatch(0, 91L);
            Render3D rc = new Render3D(); rc.setViewport(1600, 720);
            java.util.HashSet<String> cams = new java.util.HashSet<String>();
            for (int v = 0; v < 8; v++) {
                rc.view = v; rc.camInit = false; rc.updateCamera(sc, 1f / 60f, 1f, 0, 0);
                cams.add(Math.round(rc.camX) + "," + Math.round(rc.camY) + "," + Math.round(rc.camZ));
            }
            check(cams.size() == 8, "the eight fixed angles are all different: " + cams.size());
        }
        // v0.43: 120 Hz target with an automatic fallback and a manual choice
        {
            Meta mf2 = new Meta(new Meta.MemKV());
            check(mf2.frameMode() == 2, "frame rate starts on automatic");
            check(mf2.frameTarget() == 120, "automatic starts at 120");
            mf2.setAutoTarget(60); check(mf2.frameTarget() == 60, "automatic falls back to 60 once the phone drops it");
            mf2.setFrameMode(0); check(mf2.frameTarget() == 120, "120 stays 120 even after a fallback");
            mf2.setFrameMode(1); check(mf2.frameTarget() == 60, "60 stays 60");
            mf2.setFrameMode(9); check(mf2.frameMode() == 2, "the choice is clamped");
            check(Meta.FRAME_NAMES.length == 3, "three frame-rate choices");
        }
        System.out.println("passes=" + passes + " fails=" + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}

