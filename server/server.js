'use strict';
/*
 * Power Pitch relay — pairs two phones and forwards their messages.
 *
 * It is deliberately dumb: it never simulates the match and never stores a
 * score. The host phone runs the game and sends state; the guest sends its
 * input; the relay only moves bytes between the two sockets of a room.
 *
 * Protocol (JSON, one object per WebSocket text frame):
 *   client -> server   {t:"join", room?, role:"host"|"guest", name?, token?}
 *   server -> client   {t:"room", code, token, role}
 *                      {t:"peer", state:"joined"|"left"|"back"|"full"}
 *                      {t:"msg", d:"..."}      relayed payload, opaque here
 *                      {t:"err", m:"..."}
 *   client -> server   {t:"msg", d:"..."}      -> peer gets {t:"msg", d}
 *                      {t:"bye"}
 *
 * Rooms live in memory only and are dropped after ROOM_TTL_MS of silence.
 */

const http = require('http');
const crypto = require('crypto');
const { WebSocketServer } = require('ws');
const { makeStore } = require('./store.js');

const PORT = Number(process.env.PORT || 8080);
const ROOM_TTL_MS = 5 * 60 * 1000;      // an idle room is forgotten after 5 minutes
const RECONNECT_MS = 90 * 1000;         // a dropped seat can be taken back for 90 s
const ABANDON_MS = 25 * 1000;           // a player who leaves a started match has this long to come back
const MAX_PAYLOAD = 16 * 1024;          // one relayed game message, bytes
const MAX_MSGS_PER_SEC = 300;           // per socket: 60 Hz ticks + 20 Hz state + input, with room for a burst
const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; // no O/0/I/1: read over the phone

/** @type {Map<string, Room>} */
const rooms = new Map();

// points live in Postgres when DATABASE_URL is set, in memory otherwise
const store = makeStore(process.env);
console.log('[relay] points store:', store.kind);

function makeCode() {
  for (;;) {
    let c = '';
    for (let i = 0; i < 6; i++) c += ALPHABET[crypto.randomInt(ALPHABET.length)];
    if (!rooms.has(c)) return c;
  }
}

function token() { return crypto.randomBytes(12).toString('hex'); }

/**
 * The match's settings come from here, never from a phone: a player cannot pick an
 * easier match, a shorter clock or a friendlier pitch.
 */
function makeConfig() {
  const LENGTHS = [90, 120, 150];
  return {
    seed: crypto.randomInt(1, 2147483000),
    len: LENGTHS[crypto.randomInt(0, LENGTHS.length)],
    arena: crypto.randomInt(0, 4),
  };
}

class Room {
  constructor(code) {
    this.code = code;
    this.host = null;
    this.guest = null;
    this.config = makeConfig();
    this.started = false;
    this.settled = false;
    this.round = 0;              // a rematch in the same room is its own match, and its own payment
    this.abandon = null;
    this.lastActive = Date.now();
    this.createdAt = Date.now();
  }
  seat(role) { return role === 'host' ? this.host : this.guest; }
  /** The key a match is counted under: one room can hold several matches, never paying twice for one. */
  key() { return this.round === 0 ? this.code : this.code + ':' + this.round; }
  setSeat(role, s) { if (role === 'host') this.host = s; else this.guest = s; }
  other(role) { return role === 'host' ? this.guest : this.host; }
  empty() { return !this.host && !this.guest; }
}

function send(ws, obj) {
  if (ws && ws.readyState === 1) {
    try { ws.send(JSON.stringify(obj)); } catch (e) { /* the close handler cleans up */ }
  }
}

function seatOf(room, role) { return room ? room.seat(role) : null; }

function dropSeat(room, role, why) {
  const s = room.seat(role);
  if (!s) return;
  s.goneAt = Date.now();
  s.ws = null;
  const peer = room.other(role);
  if (peer && peer.ws) send(peer.ws, { t: 'peer', state: 'left' });
  console.log(`[${room.code}] ${role} left (${why})`);
  armAbandon(room);
}

/**
 * A player who walks out of a started match loses it. The relay waits a little in case the phone
 * only dropped off the network, then counts the match with the seat that stayed as the winner,
 * so leaving is never cheaper than losing.
 */
function armAbandon(room) {
  if (!room.started || room.settled) return;
  if (room.abandon) { clearTimeout(room.abandon); room.abandon = null; }
  room.abandon = setTimeout(() => {
    room.abandon = null;
    if (room.settled || !room.started) return;
    const h = room.host, g = room.guest;
    if (!h || !g) return;
    if (h.ws && g.ws) return;                       // both are here: nothing was abandoned
    if (!h.device || !g.device) return;
    if (h.device === g.device) return;
    const hostLeft = !h.ws;
    const g0 = hostLeft ? 0 : 1, g1 = hostLeft ? 1 : 0;
    store.recordMatch(room.key(), { id: h.device, name: h.name }, { id: g.device, name: g.name }, g0, g1)
      .then((paid) => {
        if (!paid) return;
        room.settled = true;
        const stay = hostLeft ? g : h;
        const side = hostLeft ? paid.guest : paid.host;
        if (stay && stay.ws) send(stay.ws, { t: 'points', ok: true, delta: side.delta, total: side.total, abandoned: true });
        console.log(`[${room.code}] ${hostLeft ? 'host' : 'guest'} walked out: the match counts`);
      })
      .catch((e) => console.log(`[${room.code}] abandoned match not counted:`, e.message));
  }, ABANDON_MS);
  if (room.abandon.unref) room.abandon.unref();
}

function attach(ws, room, role, name, tok, isNew, device) {
  const seat = { ws, role, name: name || role, token: tok, device: device || '', result: null, paid: false,
    joinedAt: Date.now(), goneAt: 0, count: 0, window: 0, msgs: 0 };
  room.setSeat(role, seat);
  room.lastActive = Date.now();
  if (room.abandon) { clearTimeout(room.abandon); room.abandon = null; }
  ws.room = room;
  ws.role = role;
  send(ws, { t: 'room', code: room.code, token: tok, role });
  send(ws, { t: 'config', seed: room.config.seed, len: room.config.len, arena: room.config.arena });
  const peer = room.other(role);
  if (peer && peer.ws) send(peer.ws, { t: 'peer', state: isNew ? 'joined' : 'back' });
  console.log(`[${room.code}] ${role} ${isNew ? 'joined' : 'rejoined'} as "${seat.name}"`);
}

function cleanDevice(v) {
  if (typeof v !== 'string') return '';
  const d = v.replace(/[^A-Za-z0-9_-]/g, '').slice(0, 64);
  return d.length >= 8 ? d : '';
}

/**
 * Both phones report the score of the same match. Points are written only when the two
 * reports agree, and only once per room, so a reconnect cannot pay twice and one phone
 * cannot decide the result alone.
 */
async function settle(room) {
  const h = room.host, g = room.guest;
  if (!h || !g || !h.result || !g.result || h.paid || g.paid) return;
  if (!h.device || !g.device) { console.log(`[${room.code}] result without a device id, not counted`); return; }
  // one phone cannot play itself for points: both seats must be a different phone
  if (h.device === g.device) { console.log(`[${room.code}] both seats are the same phone, not counted`); return; }
  const same = h.result.g0 === g.result.g0 && h.result.g1 === g.result.g1;
  if (!same) {
    console.log(`[${room.code}] the two phones disagree (${h.result.g0}-${h.result.g1} vs ${g.result.g0}-${g.result.g1}), not counted`);
    send(h.ws, { t: 'points', ok: false, m: 'mismatch' });
    send(g.ws, { t: 'points', ok: false, m: 'mismatch' });
    return;
  }
  h.paid = true; g.paid = true;
  room.settled = true;
  try {
    const paid = await store.recordMatch(room.key(),
      { id: h.device, name: h.name }, { id: g.device, name: g.name },
      h.result.g0, h.result.g1);
    if (!paid) return;
    console.log(`[${room.code}] ${h.result.g0}-${h.result.g1} counted: host ${paid.host.delta} (${paid.host.total}), guest ${paid.guest.delta} (${paid.guest.total})`);
    send(h.ws, { t: 'points', ok: true, delta: paid.host.delta, total: paid.host.total });
    send(g.ws, { t: 'points', ok: true, delta: paid.guest.delta, total: paid.guest.total });
  } catch (e) {
    console.log(`[${room.code}] could not store the result:`, e.message);
    h.paid = false; g.paid = false;
    send(h.ws, { t: 'points', ok: false, m: 'store' });
    send(g.ws, { t: 'points', ok: false, m: 'store' });
  }
}

const server = http.createServer((req, res) => {
  if (req.url === '/health' || req.url === '/') {
    res.writeHead(200, { 'content-type': 'text/plain; charset=utf-8' });
    res.end(`power-pitch relay ok · rooms: ${rooms.size} · uptime: ${Math.round(process.uptime())}s\n`);
    return;
  }
  if (req.url === '/league' || req.url.startsWith('/league?')) {
    const q = (req.url.split('?')[1] || '');
    const device = cleanDevice((q.match(/device=([A-Za-z0-9_-]+)/) || [])[1]);
    store.league(device, Date.now()).then((w) => {
      const shape = (p) => ({ rank: p.rank, name: p.name || '', points: p.points, wins: p.wins, played: p.played, tier: p.tier });
      // a phone draws one tier: send that one, and the others as counts. Five hundred rows in each
      // tier used to be sent twice, once inside tiers and once flattened into players.
      const myTier = Math.max(0, Math.min(w.tiers.length - 1, w.me ? w.me.tier : 0));
      res.writeHead(200, { 'content-type': 'application/json; charset=utf-8' });
      res.end(JSON.stringify({
        weekStart: w.weekStart,
        weekEnd: w.weekEnd,
        endsInSeconds: Math.max(0, Math.round((w.weekEnd - Date.now()) / 1000)),
        tiers: w.tiers.map((list) => list.length),
        players: (w.tiers[myTier] || []).map(shape),
        me: w.me ? { ...shape(w.me), inPromotion: !!w.me.inPromotion, inRelegation: !!w.me.inRelegation } : null,
      }));
    }).catch((e) => {
      res.writeHead(500, { 'content-type': 'application/json; charset=utf-8' });
      res.end(JSON.stringify({ error: 'store', m: e.message }));
    });
    return;
  }
  if (req.url === '/leaderboard' || req.url.startsWith('/leaderboard?')) {
    const q = (req.url.split('?')[1] || '');
    const n = Number((q.match(/(^|&)(\d+)/) || [])[2]) || 50;
    const device = cleanDevice((q.match(/device=([A-Za-z0-9_-]+)/) || [])[1]);
    const shape = (p) => ({ name: p.name || '', points: p.points, wins: p.wins, losses: p.losses, draws: p.draws, played: p.played });
    Promise.all([store.top(n), device ? store.rankOf(device) : Promise.resolve(null)]).then(([rows, me]) => {
      res.writeHead(200, { 'content-type': 'application/json; charset=utf-8' });
      res.end(JSON.stringify({
        players: rows.map((p, i) => ({ rank: i + 1, ...shape(p) })),
        me: me ? { rank: Number(me.rank), ...shape(me) } : null,
      }));
    }).catch((e) => {
      res.writeHead(500, { 'content-type': 'application/json; charset=utf-8' });
      res.end(JSON.stringify({ error: 'store', m: e.message }));
    });
    return;
  }
  res.writeHead(404, { 'content-type': 'text/plain' });
  res.end('not found\n');
});

const wss = new WebSocketServer({ server, path: '/ws', maxPayload: MAX_PAYLOAD });

wss.on('connection', (ws) => {
  ws.isAlive = true;
  ws.on('pong', () => { ws.isAlive = true; ws.missedPongs = 0; });
  ws.msgs = 0;
  ws.window = Date.now();

  ws.on('message', (raw, isBinary) => {
    if (isBinary) { ws.close(1003, 'text frames only'); return; }
    const now = Date.now();
    if (now - ws.window > 1000) { ws.window = now; ws.msgs = 0; }
    if (++ws.msgs > MAX_MSGS_PER_SEC) { console.log('[relay] closing a socket that sent too fast'); ws.close(1008, 'too fast'); return; }
    let m;
    try { m = JSON.parse(raw.toString('utf8')); } catch (e) { send(ws, { t: 'err', m: 'bad json' }); return; }
    if (!m || typeof m.t !== 'string') { send(ws, { t: 'err', m: 'bad message' }); return; }

    if (m.t === 'join') {
      const role = m.role === 'host' ? 'host' : m.role === 'guest' ? 'guest' : null;
      if (!role) { send(ws, { t: 'err', m: 'bad role' }); return; }
      if (ws.room) { send(ws, { t: 'err', m: 'already in a room' }); return; }
      const name = typeof m.name === 'string' ? m.name.slice(0, 24) : role;
      const device = cleanDevice(m.device);

      if (role === 'host') {
        // a host with a known code+token is reconnecting; otherwise open a fresh room
        let room = null;
        if (typeof m.room === 'string' && typeof m.token === 'string') {
          const r = rooms.get(m.room.toUpperCase());
          // a phone that lost its network never says goodbye: its socket stays open on this
          // side until TCP gives up, so a seat that still holds a socket is reconnectable too,
          // as long as the phone brings the token it was given
          const held = r && r.host && r.host.token === m.token;
          if (held && (r.host.ws || now - r.host.goneAt < RECONNECT_MS)) {
            if (r.host.ws && r.host.ws !== ws) {
              try { r.host.ws.close(1000, 'superseded'); } catch (e) {}
            }
            room = r;
          }
        }
        if (room) { attach(ws, room, 'host', name, m.token, false, device); return; }
        const code = makeCode();
        const r = new Room(code);
        rooms.set(code, r);
        attach(ws, r, 'host', name, token(), true, device);
        return;
      }

      // guest
      if (typeof m.room !== 'string') { send(ws, { t: 'err', m: 'missing room' }); return; }
      const code = m.room.toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 6);
      const r = rooms.get(code);
      if (!r) { send(ws, { t: 'err', m: 'room not found' }); return; }
      // the same phone coming back with its token takes its seat, even while the socket it lost
      // still looks open here: a phone that drops off the network never says goodbye
      if (r.guest && r.guest.token === m.token && (r.guest.ws || now - r.guest.goneAt < RECONNECT_MS)) {
        if (r.guest.ws && r.guest.ws !== ws) {
          try { r.guest.ws.close(1000, 'superseded'); } catch (e) {}
        }
        attach(ws, r, 'guest', name, m.token, false, device);
        return;
      }
      if (r.guest && r.guest.ws) { send(ws, { t: 'err', m: 'room full' }); return; }
      attach(ws, r, 'guest', name, token(), true, device);
      return;
    }

    if (m.t === 'newmatch') {
      const room = ws.room;
      if (!room) { send(ws, { t: 'err', m: 'join first' }); return; }
      if (!room.host || !room.guest) { send(ws, { t: 'err', m: 'nobody to play' }); return; }
      room.round++;
      room.config = makeConfig();
      room.started = false;
      room.settled = false;
      if (room.abandon) { clearTimeout(room.abandon); room.abandon = null; }
      for (const seat of [room.host, room.guest]) { seat.result = null; seat.paid = false; }
      const cfg = { t: 'config', seed: room.config.seed, len: room.config.len, arena: room.config.arena };
      send(room.host.ws, cfg);
      send(room.guest.ws, cfg);
      console.log(`[${room.code}] rematch ${room.round}: new settings sent`);
      return;
    }

    if (m.t === 'msg') {
      const room = ws.room;
      if (!room) { send(ws, { t: 'err', m: 'join first' }); return; }
      if (typeof m.d !== 'string' || m.d.length > MAX_PAYLOAD) { send(ws, { t: 'err', m: 'bad payload' }); return; }
      if (m.d.startsWith('START ')) { room.started = true; room.settled = false; }
      const peer = room.other(ws.role);
      if (!peer || !peer.ws) { send(ws, { t: 'peer', state: 'left' }); return; }
      room.lastActive = Date.now();
      send(peer.ws, { t: 'msg', d: m.d });
      return;
    }

    if (m.t === 'result') {
      const room = ws.room;
      if (!room) { send(ws, { t: 'err', m: 'join first' }); return; }
      const g0 = Number(m.g0), g1 = Number(m.g1);
      if (!Number.isInteger(g0) || !Number.isInteger(g1) || g0 < 0 || g1 < 0 || g0 > 99 || g1 > 99) {
        send(ws, { t: 'err', m: 'bad result' });
        return;
      }
      const seat = seatOf(room, ws.role);
      if (!seat) return;
      seat.result = { g0, g1 };
      settle(room);
      return;
    }

    if (m.t === 'bye') { ws.close(1000, 'bye'); return; }
    if (m.t === 'ping') { send(ws, { t: 'pong' }); return; }
    send(ws, { t: 'err', m: 'unknown type' });
  });

  ws.on('close', () => {
    const room = ws.room;
    if (!room) return;
    const seat = seatOf(room, ws.role);
    if (seat && seat.ws === ws) dropSeat(room, ws.role, 'socket closed');
  });

  ws.on('error', () => { /* close follows */ });
});

/**
 * The week closes itself: once an hour, and once at start-up in case the server slept through
 * midnight. A week that is already closed is refused by the store, so a restart cannot promote
 * anyone twice.
 */
async function closeFinishedWeek() {
  try {
    // the week that just ended, never the one being played: closing early would promote
    // players on half a week's results and mark a week closed that still has days to run
    const moved = await store.closeWeek(Date.now() - 7 * 24 * 60 * 60 * 1000);
    if (moved) console.log(`[league] closed the week of ${new Date(moved.weekStart).toISOString().slice(0, 10)}: ${moved.moved.length} players moved`);
  } catch (e) {
    console.log('[league] could not close the week:', e.message);
  }
}
closeFinishedWeek();
setInterval(closeFinishedWeek, 60 * 60 * 1000);

// keep-alive: drop sockets that stopped answering, and forget rooms that went quiet
const janitor = setInterval(() => {
  const now = Date.now();
  for (const ws of wss.clients) {
    // A phone that is waiting in a room sends nothing for minutes. Without a ping from this
    // side, the proxy in front of us drops the socket and the room looks abandoned.
    if (ws.isAlive === false) {
      ws.missedPongs = (ws.missedPongs || 0) + 1;
      if (ws.missedPongs >= 2) { ws.terminate(); continue; }
    } else {
      ws.missedPongs = 0;
    }
    ws.isAlive = false;
    try { ws.ping(); } catch (e) { /* ignore */ }
  }
  for (const [code, room] of rooms) {
    const hostGone = !room.host || (!room.host.ws && now - room.host.goneAt > RECONNECT_MS);
    const guestGone = !room.guest || (!room.guest.ws && now - room.guest.goneAt > RECONNECT_MS);
    const idle = now - room.lastActive > ROOM_TTL_MS;
    if ((hostGone && guestGone) || idle) {
      if (room.host && room.host.ws) room.host.ws.close(1000, 'room closed');
      if (room.guest && room.guest.ws) room.guest.ws.close(1000, 'room closed');
      rooms.delete(code);
      console.log(`[${code}] room closed`);
    }
  }
}, 20000);

server.listen(PORT, () => {
  console.log(`power-pitch relay listening on :${PORT} (ws path /ws)`);
});

function shutdown() {
  clearInterval(janitor);
  for (const ws of wss.clients) { try { ws.close(1001, 'server restart'); } catch (e) {} }
  server.close(() => process.exit(0));
  setTimeout(() => process.exit(0), 3000).unref();
}
process.on('SIGTERM', shutdown);
process.on('SIGINT', shutdown);
