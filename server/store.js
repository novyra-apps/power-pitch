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

  function ensure(id, name) {
    let p = players.get(id);
    if (!p) {
      p = { device_id: id, name: name || '', points: 0, wins: 0, losses: 0, draws: 0, played: 0 };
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
    async recordMatch(code, host, guest, g0, g1) {
      if (counted.has(code)) return null;
      counted.add(code);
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
    async rankOf(id) {
      const all = [...players.values()].sort((a, b) => b.points - a.points || b.wins - a.wins || a.device_id.localeCompare(b.device_id));
      const i = all.findIndex((p) => p.device_id === id);
      return i < 0 ? null : { rank: i + 1, ...all[i] };
    },
  };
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

module.exports = { WIN, LOSS, DRAW, deltaFor, applyFloor, memoryStore, pgStore, makeStore };
