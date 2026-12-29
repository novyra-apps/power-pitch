'use strict';
/*
 * The weekly league, tested without a server and without a database: the memory store holds
 * the same rules the SQL does, and the clock is passed in so a week can be closed on demand.
 */
const assert = require('assert');
const { memoryStore, weekStartOf, WEEK_MS, TIERS } = require('./store.js');

let pass = 0;
function check(ok, what) { assert.ok(ok, what); pass++; }

const MON = Date.UTC(2026, 11, 28, 12, 0, 0);   // a Monday noon
const WEEK1 = weekStartOf(MON);                  // Monday 00:00 of that week
const END1 = WEEK1 + WEEK_MS - 1000;             // one second before week 1 ends

async function main() {
  {
    const s = memoryStore();
    const dev = { id: 'device-aaaa-0001', name: 'أحمد' };
    const foe = { id: 'device-bbbb-0002', name: 'خصم' };
    await s.recordMatch('R1', dev, foe, 2, 1, MON - WEEK_MS);
    await s.recordMatch('R2', dev, foe, 2, 1, MON + 1000);
    const w = await s.league(dev.id, MON + 2000);
    check(w.me && w.me.points === 25, 'this week\'s win counts once (got ' + (w.me && w.me.points) + ')');
    check(w.me.played === 1, 'last week\'s match is not in this week (played ' + w.me.played + ')');
    const last = await s.league(dev.id, MON - WEEK_MS + 2000);
    check(last.me.points === 25, 'last week has its own table (got ' + last.me.points + ')');
  }

  {
    const s = memoryStore();
    const a = { id: 'device-aaaa-0001', name: 'أ' }, b = { id: 'device-bbbb-0002', name: 'ب' };
    await s.recordMatch('SAME', a, b, 3, 0, MON + 1000);
    await s.recordMatch('SAME', a, b, 3, 0, MON + 1000);
    const w = await s.league(a.id, MON + 2000);
    check(w.me.points === 25, 'a room counted once is one win in the table (' + w.me.points + ')');
  }

  {
    const s = memoryStore();
    const ids = [];
    for (let i = 0; i < 30; i++) ids.push({ id: 'device-' + String(i).padStart(4, '0') + '-x', name: 'p' + i });
    for (let i = 0; i < 30; i++) {
      for (let k = 0; k < (30 - i); k++) {
        await s.recordMatch('M' + i + '_' + k, ids[i], ids[(i + 1) % 30], 2, 0, MON + 1000 + k);
      }
    }
    const before = await s.league(ids[0].id, MON + 5000);
    check(before.tiers[0].length === 30, 'all thirty start in the beginner tier');
    check(before.me.inPromotion, 'the leader is in the promotion zone');
    check(before.me.inRelegation === false, 'the beginner tier never relegates its leader');

    const closed = await s.closeWeek(END1);
    check(closed && closed.moved.length === 10, 'ten players moved up (' + (closed && closed.moved.length) + ')');
    check(closed.moved.every((m) => m.from === 0 && m.to === 1), 'all of them beginner to pro');
    const after = await s.league(ids[0].id, MON + WEEK_MS + 1000);
    check(after.tiers[1].length === 10, 'the pro tier now holds ten (' + after.tiers[1].length + ')');
    check(after.tiers[0].length === 20, 'the beginner tier keeps twenty');
    check(after.tiers[2].length === 0, 'nobody reached elite from the beginner tier');

    const again = await s.closeWeek(END1);
    check(again === null, 'the same week cannot be closed twice');
    const twice = await s.league(ids[0].id, MON + WEEK_MS + 1000);
    check(twice.tiers[1].length === 10, 'and nobody was promoted a second time');
  }

  {
    const s = memoryStore();
    const ids = [];
    for (let i = 0; i < 25; i++) ids.push({ id: 'device-e' + String(i).padStart(4, '0') + '-x', name: 'e' + i });
    for (let i = 0; i < 25; i++) {
      for (let k = 0; k < (25 - i); k++) await s.recordMatch('E' + i + '_' + k, ids[i], ids[(i + 1) % 25], 2, 0, MON + 1000 + k);
    }
    await s.closeWeek(END1);
    await s.closeWeek(END1 + WEEK_MS);
    const w = await s.league(ids[0].id, MON + 2 * WEEK_MS + 1000);
    check(w.tiers[0].length + w.tiers[1].length + w.tiers[2].length === 25, 'every player is in exactly one tier');
    const closed = await s.closeWeek(END1 + WEEK_MS);
    check(closed === null, 'a closed week stays closed');
  }

  // ---- a moment inside the running week closes the week that ended, not the one in play
  {
    const s = memoryStore();
    const a = { id: 'device-aaaa-0001', name: 'أ' }, b = { id: 'device-bbbb-0002', name: 'ب' };
    await s.recordMatch('W1', a, b, 2, 0, MON + 1000);
    const now = MON + WEEK_MS + 1000;
    const weekOne = weekStartOf(MON);
    const closed = await s.closeWeek(now - WEEK_MS);
    check(closed && closed.weekStart === weekOne, 'the week that ended is the one closed');
    const next = await s.closeWeek(now);
    check(next && next.weekStart === weekOne + WEEK_MS, 'the running week is closed only when it has ended');
    const again = await s.closeWeek(now - WEEK_MS);
    check(again === null, 'the week that ended is closed exactly once');
    const w = await s.league(a.id, now);
    check(closed.moved.length === 0, 'two players is too small a tier to split, so nobody moved');
    check(w.tiers[0].length === 2, 'and both are still in the beginner tier');
  }

  // ---- a tier too small to split moves nobody
  {
    const s = memoryStore();
    const ids = [];
    for (let i = 0; i < 15; i++) ids.push({ id: 'device-s' + String(i).padStart(4, '0') + '-x', name: 's' + i });
    for (let i = 0; i < 15; i++) {
      for (let k = 0; k < (15 - i); k++) await s.recordMatch('S' + i + '_' + k, ids[i], ids[(i + 1) % 15], 2, 0, MON + 1000 + k);
    }
    const closed = await s.closeWeek(END1);
    check(closed && closed.moved.length === 0, 'fifteen players: nobody moves (' + (closed && closed.moved.length) + ')');
    const w = await s.league(ids[0].id, MON + 5000);
    check(w.tiers[0].length === 15, 'and the tier is unchanged');
  }

  // ---- a player who played nothing sits last, and never moves
  {
    const s = memoryStore();
    const a = { id: 'device-aaaa-0001', name: 'لاعب' }, b = { id: 'device-bbbb-0002', name: 'خصم' };
    for (let i = 0; i < 25; i++) {
      await s.recordMatch('Q' + i, a, b, 2, 0, MON + 1000 + i);
    }
    const idle = { id: 'device-idle-9999', name: 'غايب' };
    await s.recordMatch('OLD', idle, a, 0, 2, MON - WEEK_MS + 1000);   // they exist: they played last week
    const before = await s.league(idle.id, MON + 5000);
    const me = before.me;
    check(me && me.points === 0 && me.played === 0, 'an idle player is in the table with zero');
    check(me.rank === 2, 'zero points sits above a player who lost every match (' + me.rank + ')');
    check(me.inRelegation === false, 'the beginner tier does not relegate anyone anyway');
    await s.closeWeek(END1);
    const after = await s.league(idle.id, MON + WEEK_MS + 1000);
    check(after.me.tier === 0, 'the idle player did not move (' + after.me.tier + ')');
  }

  // ---- ties are ordered the same way every time
  {
    const s = memoryStore();
    const ids = [];
    for (let i = 0; i < 6; i++) ids.push({ id: 'device-t' + String(i).padStart(4, '0') + '-x', name: 't' + i });
    for (let i = 0; i < 6; i += 2) await s.recordMatch('T' + i, ids[i], ids[i + 1], 1, 1, MON + 1000);
    const one = await s.league(ids[0].id, MON + 2000);
    const two = await s.league(ids[0].id, MON + 3000);
    const order1 = one.tiers[0].map((r) => r.device_id).join(',');
    const order2 = two.tiers[0].map((r) => r.device_id).join(',');
    check(order1 === order2, 'the same table twice is the same order');
    check(order1 === ids.map((x) => x.id).sort().join(','), 'and ties fall back to the device id, not to chance');
  }

  {
    const monday = weekStartOf(Date.UTC(2026, 11, 28, 0, 0, 0));
    const sunday = weekStartOf(Date.UTC(2026, 11, 27, 23, 59, 0));
    check(monday === Date.UTC(2026, 11, 28), 'Monday 00:00 starts its own week');
    check(sunday === Date.UTC(2026, 11, 21), 'Sunday night still belongs to the week before');
    check(WEEK_MS === 7 * 24 * 3600 * 1000, 'a week is seven days');
    check(TIERS === 3, 'three tiers');
  }

  console.log('LeagueTest: ' + pass + ' passed, 0 failed');
}

main().catch((e) => { console.error('FAIL: ' + e.message); process.exit(1); });
