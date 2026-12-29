'use strict';
/*
 * Where points live.
 *
 * The relay never trusts one phone's word: both phones report the score of the same
 * match, and points are only written when the two reports agree. A room code is
 * counted once, so a reconnected phone cannot be paid twice.
 *
 * With DATABASE_URL set (Neon) the points go to Postgres; without it everything
 * stays in memory, which is what the tests and a fresh server use.
 */

const WIN = 25;
const LOSS = -15;
const DRAW = 0;

// the weekly league: three tiers, ten up, ten down, and the ends stay put
const TIERS = 3;
const PROMOTE = 10;
const DEMOTE = 10;
const WEEK_MS = 7 * 24 * 60 * 60 * 1000;

/** Monday 00:00 UTC of the week that holds this moment. */
function weekStartOf(ms) {
  const d = new Date(ms);
  const day = (d.getUTCDay() + 6) % 7;         // 0 = Monday
  d.setUTCDate(d.getUTCDate() - day);
  d.setUTCHours(0, 0, 0, 0);
  return d.getTime();
}

/** What one phone earns for a match, from its own side of the score. */
function deltaFor(goalsFor, goalsAgainst) {
  if (goalsFor > goalsAgainst) return WIN;
  if (goalsFor < goalsAgainst) return LOSS;
  return DRAW;
}

/** A player never falls below zero, however many matches are lost. */
function applyFloor(points, delta) {
  return Math.max(0, points + delta);
}

function memoryStore() {
  const players = new Map();   // device_id -> player
  const counted = new Set();   // room codes already paid
  const matches = [];          // { at, host, guest, g0, g1 }
  const closed = new Set();    // week starts already closed

  function ensure(id, name) {
    let p = players.get(id);
    if (!p) {
      p = { device_id: id, name: name || '', points: 0, wins: 0, losses: 0, draws: 0, played: 0, tier: 0 };
      players.set(id, p);
    }
    if (name) p.name = name;
    return p;
  }

  function bump(id, name, goalsFor, goalsAgainst) {
    const p = ensure(id, name);
    const delta = deltaFor(goalsFor, goalsAgainst);
    p.points = applyFloor(p.points, delta);
    p.played += 1;
    if (goalsFor > goalsAgainst) p.wins += 1;
    else if (goalsFor < goalsAgainst) p.losses += 1;
    else p.draws += 1;
    return { delta, total: p.points };
  }

  return {
    kind: 'memory',
    async recordMatch(code, host, guest, g0, g1, nowMs) {
      if (counted.has(code)) return null;
      counted.add(code);
      matches.push({ at: nowMs || Date.now(), host: host.id, guest: guest.id, g0, g1 });
      return {
        host: bump(host.id, host.name, g0, g1),
        guest: bump(guest.id, guest.name, g1, g0),
      };
    },
    async player(id) {
      const p = players.get(id);
      return p ? { ...p } : null;
    },
    async top(n) {
      return [...players.values()]
        .sort((a, b) => b.points - a.points || b.wins - a.wins || a.device_id.localeCompare(b.device_id))
        .slice(0, n)
        .map((p) => ({ ...p }));
    },
    async league(deviceId, nowMs) {
      return standings(players, matches, deviceId, nowMs || Date.now());
    },
    async closeWeek(nowMs) {
      const start = weekStartOf(nowMs || Date.now());
      if (closed.has(start)) return null;
      closed.add(start);
      return closeTiers(players, matches, start);
    },
    async rankOf(id) {
      const all = [...players.values()].sort((a, b) => b.points - a.points || b.wins - a.wins || a.device_id.localeCompare(b.device_id));
      const i = all.findIndex((p) => p.device_id === id);
      return i < 0 ? null : { rank: i + 1, ...all[i] };
    },
  };
}

/**
 * One week's table, per tier: the points a player collected in matches played inside the week.
 * Only the online match points count, exactly the ones the relay pays.
 */
function standings(players, matches, deviceId, nowMs) {
  const start = weekStartOf(nowMs);
  const end = start + WEEK_MS;
  const rows = [[], [], []];
  const byId = new Map();
  for (const p of players.values()) {
    const r = { device_id: p.device_id, name: p.name, points: 0, wins: 0, losses: 0, played: 0 };
    const tier = Math.max(0, Math.min(TIERS - 1, p.tier || 0));
    rows[tier].push(r);
    byId.set(p.device_id, r);
  }
  for (const m of matches) {
    if (m.at < start || m.at >= end) continue;
    const h = byId.get(m.host), g = byId.get(m.guest);
    if (h) { h.points += deltaFor(m.g0, m.g1); h.played++; if (m.g0 > m.g1) h.wins++; else if (m.g0 < m.g1) h.losses++; }
    if (g) { g.points += deltaFor(m.g1, m.g0); g.played++; if (m.g1 > m.g0) g.wins++; else if (m.g1 < m.g0) g.losses++; }
  }
  const out = rows.map((list, tier) => list
    .sort((a, b) => b.points - a.points || b.wins - a.wins || a.device_id.localeCompare(b.device_id))
    .map((r, i) => ({ rank: i + 1, ...r, tier })));
  let me = null;
  out.forEach((list, tier) => {
    for (const r of list) {
      if (r.device_id !== deviceId) continue;
      me = { ...r, tier, canPromote: tier < TIERS - 1, canDemote: tier > 0 };
      me.inPromotion = me.canPromote && r.rank <= PROMOTE;
      me.inRelegation = me.canDemote && r.rank > list.length - DEMOTE;
    }
  });
  return { weekStart: start, weekEnd: end, tiers: out, me };
}

/** Ten up, ten down. A player moves at most once, and the top and bottom tiers keep theirs. */
function closeTiers(players, matches, weekStart) {
  const week = standings(players, matches, '', weekStart + WEEK_MS - 1);
  const moved = [];
  const done = new Set();
  for (let tier = 0; tier < TIERS; tier++) {
    // a player who did not play this week neither climbs nor falls
    const list = week.tiers[tier].filter((r) => r.played > 0);
    // a tier too small to split cleanly moves nobody: with fifteen players the top ten and
    // the bottom ten would be the same people, and a coin toss is not a rule
    if (list.length < PROMOTE + DEMOTE) continue;
    if (tier < TIERS - 1) {
      for (const r of list.slice(0, PROMOTE)) {
        if (done.has(r.device_id)) continue;
        const p = players.get(r.device_id);
        if (!p) continue;
        p.tier = tier + 1; done.add(r.device_id); moved.push({ id: r.device_id, from: tier, to: tier + 1, why: 'up' });
      }
    }
    if (tier > 0) {
      for (const r of list.slice(Math.max(0, list.length - DEMOTE))) {
        if (done.has(r.device_id)) continue;
        const p = players.get(r.device_id);
        if (!p) continue;
        p.tier = tier - 1; done.add(r.device_id); moved.push({ id: r.device_id, from: tier, to: tier - 1, why: 'down' });
      }
    }
  }
  return { weekStart, moved };
}

function pgStore(connectionString) {
  const { Pool } = require('pg');
  const pool = new Pool({ connectionString, max: 4, idleTimeoutMillis: 30000 });

  async function bump(client, id, name, goalsFor, goalsAgainst) {
    const delta = deltaFor(goalsFor, goalsAgainst);
    const win = goalsFor > goalsAgainst ? 1 : 0;
    const loss = goalsFor < goalsAgainst ? 1 : 0;
    const draw = win === 0 && loss === 0 ? 1 : 0;
    const r = await client.query(
      `insert into player (device_id, name, points, wins, losses, draws, played)
       values ($1, $2, greatest(0, $3), $4, $5, $6, 1)
       on conflict (device_id) do update set
         name = coalesce(nullif(excluded.name, ''), player.name),
         points = greatest(0, player.points + $3),
         wins = player.wins + $4,
         losses = player.losses + $5,
         draws = player.draws + $6,
         played = player.played + 1,
         updated_at = now()
       returning points`,
      [id, name || '', delta, win, loss, draw]
    );
    return { delta, total: r.rows[0].points };
  }

  return {
    kind: 'postgres',
    async league(deviceId, nowMs) {
      const start = weekStartOf(nowMs || Date.now());
      const end = start + WEEK_MS;
      // two indexed scans and one aggregate: the OR join could not use an index, and a tier
      // with five hundred players made it read every match twice
      const q = await pool.query(
        `with side as (
           select host_device as device_id, points_host as pts,
                  case when goals_host > goals_guest then 1 else 0 end as win
           from match where created_at >= to_timestamp($1 / 1000.0) and created_at < to_timestamp($2 / 1000.0)
           union all
           select guest_device as device_id, points_guest as pts,
                  case when goals_guest > goals_host then 1 else 0 end as win
           from match where created_at >= to_timestamp($1 / 1000.0) and created_at < to_timestamp($2 / 1000.0)
         ), agg as (
           select device_id, sum(pts)::int as points, count(*)::int as played, sum(win)::int as wins
           from side group by device_id
         )
         select p.device_id, p.name, p.tier,
                coalesce(a.points, 0) as points,
                coalesce(a.played, 0) as played,
                coalesce(a.wins, 0) as wins
         from player p left join agg a on a.device_id = p.device_id`,
        [start, end]
      );
      const tiers = [[], [], []];
      for (const r of q.rows) {
        const t = Math.max(0, Math.min(TIERS - 1, Number(r.tier) || 0));
        tiers[t].push({ device_id: r.device_id, name: r.name, points: Number(r.points) || 0, wins: Number(r.wins) || 0, played: Number(r.played) || 0 });
      }
      const out = tiers.map((list, tier) => list
        .sort((a, b) => b.points - a.points || b.wins - a.wins || a.device_id.localeCompare(b.device_id))
        .map((r, i) => ({ rank: i + 1, ...r, tier })));
      let me = null;
      out.forEach((list, tier) => {
        for (const r of list) {
          if (r.device_id !== deviceId) continue;
          me = { ...r, tier, canPromote: tier < TIERS - 1, canDemote: tier > 0 };
          me.inPromotion = me.canPromote && r.rank <= PROMOTE;
          me.inRelegation = me.canDemote && r.rank > list.length - DEMOTE;
        }
      });
      return { weekStart: start, weekEnd: end, tiers: out, me };
    },
    async closeWeek(nowMs) {
      const start = weekStartOf(nowMs || Date.now());
      const client = await pool.connect();
      try {
        await client.query('begin');
        const ins = await client.query('insert into league_week (week_start) values (to_timestamp($1 / 1000.0)::date) on conflict do nothing returning week_start', [start]);
        if (ins.rowCount === 0) { await client.query('rollback'); return null; }
        const week = await this.league('', start + WEEK_MS - 1);
        const moved = [];
        const done = new Set();
        for (let tier = 0; tier < TIERS; tier++) {
          // a player who did not play this week neither climbs nor falls, and a tier too small
          // to split cleanly moves nobody
          const list = (week.tiers[tier] || []).filter((r) => r.played > 0);
          if (list.length < PROMOTE + DEMOTE) continue;
          if (tier < TIERS - 1) {
            for (const r of list.slice(0, PROMOTE)) {
              if (done.has(r.device_id)) continue;
              await client.query('update player set tier = tier + 1, updated_at = now() where device_id = $1 and tier = $2', [r.device_id, tier]);
              done.add(r.device_id); moved.push({ id: r.device_id, from: tier, to: tier + 1, why: 'up' });
            }
          }
          if (tier > 0) {
            for (const r of list.slice(Math.max(0, list.length - DEMOTE))) {
              if (done.has(r.device_id)) continue;
              await client.query('update player set tier = tier - 1, updated_at = now() where device_id = $1 and tier = $2', [r.device_id, tier]);
              done.add(r.device_id); moved.push({ id: r.device_id, from: tier, to: tier - 1, why: 'down' });
            }
          }
        }
        await client.query('commit');
        return { weekStart: start, moved };
      } catch (e) {
        try { await client.query('rollback'); } catch (ignored) { /* connection gone */ }
        throw e;
      } finally {
        client.release();
      }
    },
    async recordMatch(code, host, guest, g0, g1) {
      const client = await pool.connect();
      try {
        await client.query('begin');
        const ins = await client.query(
          `insert into match (room_code, host_device, guest_device, goals_host, goals_guest, points_host, points_guest)
           values ($1, $2, $3, $4, $5, $6, $7)
           on conflict (room_code) do nothing
           returning id`,
          [code, host.id, guest.id, g0, g1, deltaFor(g0, g1), deltaFor(g1, g0)]
        );
        if (ins.rowCount === 0) { await client.query('rollback'); return null; }
        const h = await bump(client, host.id, host.name, g0, g1);
        const g = await bump(client, guest.id, guest.name, g1, g0);
        await client.query('commit');
        return { host: h, guest: g };
      } catch (e) {
        try { await client.query('rollback'); } catch (ignored) { /* the connection is already gone */ }
        throw e;
      } finally {
        client.release();
      }
    },
    async player(id) {
      const r = await pool.query('select * from player where device_id = $1', [id]);
      return r.rows[0] || null;
    },
    async top(n) {
      const r = await pool.query(
        'select * from player order by points desc, wins desc, updated_at asc limit $1',
        [Math.max(1, Math.min(100, n))]
      );
      return r.rows;
    },
    async rankOf(id) {
      const r = await pool.query(
        `select rank, points, wins, losses, draws, played, name from (
           select device_id, name, points, wins, losses, draws, played,
                  row_number() over (order by points desc, wins desc, updated_at asc) as rank
           from player
         ) t where device_id = $1`,
        [id]
      );
      return r.rows[0] || null;
    },
    async close() { await pool.end(); },
  };
}

function makeStore(env) {
  const url = env && env.DATABASE_URL;
  if (!url) return memoryStore();
  try {
    return pgStore(url);
  } catch (e) {
    console.log('[relay] no postgres driver, keeping points in memory:', e.message);
    return memoryStore();
  }
}

module.exports = { WIN, LOSS, DRAW, TIERS, PROMOTE, DEMOTE, WEEK_MS, weekStartOf, standings, deltaFor, applyFloor, memoryStore, pgStore, makeStore };
