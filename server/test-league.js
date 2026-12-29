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

    const closed = await s.closeWeek(MON + WEEK_MS - 1);
    check(closed && closed.moved.length === 10, 'ten players moved up (' + (closed && closed.moved.length) + ')');
    check(closed.moved.every((m) => m.from === 0 && m.to === 1), 'all of them beginner to pro');
    const after = await s.league(ids[0].id, MON + WEEK_MS + 1000);
    check(after.tiers[1].length === 10, 'the pro tier now holds ten (' + after.tiers[1].length + ')');
    check(after.tiers[0].length === 20, 'the beginner tier keeps twenty');
    check(after.tiers[2].length === 0, 'nobody reached elite from the beginner tier');

    const again = await s.closeWeek(MON + WEEK_MS - 1);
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
    await s.closeWeek(MON + WEEK_MS - 1);
    await s.closeWeek(MON + 2 * WEEK_MS - 1);
    const w = await s.league(ids[0].id, MON + 2 * WEEK_MS + 1000);
    check(w.tiers[0].length + w.tiers[1].length + w.tiers[2].length === 25, 'every player is in exactly one tier');
    const closed = await s.closeWeek(MON + 2 * WEEK_MS - 1);
    check(closed === null, 'a closed week stays closed');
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
