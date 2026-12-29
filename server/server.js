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

const PORT = Number(process.env.PORT || 8080);
const ROOM_TTL_MS = 5 * 60 * 1000;      // an idle room is forgotten after 5 minutes
const RECONNECT_MS = 90 * 1000;         // a dropped seat can be taken back for 90 s
const MAX_PAYLOAD = 16 * 1024;          // one relayed game message, bytes
const MAX_MSGS_PER_SEC = 300;           // per socket: 60 Hz ticks + 20 Hz state + input, with room for a burst
const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; // no O/0/I/1: read over the phone

/** @type {Map<string, Room>} */
const rooms = new Map();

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
    this.lastActive = Date.now();
    this.createdAt = Date.now();
  }
  seat(role) { return role === 'host' ? this.host : this.guest; }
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
}

function attach(ws, room, role, name, tok, isNew) {
  const seat = { ws, role, name: name || role, token: tok, joinedAt: Date.now(), goneAt: 0, count: 0, window: 0, msgs: 0 };
  room.setSeat(role, seat);
  room.lastActive = Date.now();
  ws.room = room;
  ws.role = role;
  send(ws, { t: 'room', code: room.code, token: tok, role });
  send(ws, { t: 'config', seed: room.config.seed, len: room.config.len, arena: room.config.arena });
  const peer = room.other(role);
  if (peer && peer.ws) send(peer.ws, { t: 'peer', state: isNew ? 'joined' : 'back' });
  console.log(`[${room.code}] ${role} ${isNew ? 'joined' : 'rejoined'} as "${seat.name}"`);
}

const server = http.createServer((req, res) => {
  if (req.url === '/health' || req.url === '/') {
    res.writeHead(200, { 'content-type': 'text/plain; charset=utf-8' });
    res.end(`power-pitch relay ok · rooms: ${rooms.size} · uptime: ${Math.round(process.uptime())}s\n`);
    return;
  }
  res.writeHead(404, { 'content-type': 'text/plain' });
  res.end('not found\n');
});

const wss = new WebSocketServer({ server, path: '/ws', maxPayload: MAX_PAYLOAD });

wss.on('connection', (ws) => {
  ws.isAlive = true;
  ws.on('pong', () => { ws.isAlive = true; });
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

      if (role === 'host') {
        // a host with a known code+token is reconnecting; otherwise open a fresh room
        let room = null;
        if (typeof m.room === 'string' && typeof m.token === 'string') {
          const r = rooms.get(m.room.toUpperCase());
          if (r && r.host && r.host.token === m.token && !r.host.ws && now - r.host.goneAt < RECONNECT_MS) room = r;
        }
        if (room) { attach(ws, room, 'host', name, m.token, false); return; }
        const code = makeCode();
        const r = new Room(code);
        rooms.set(code, r);
        attach(ws, r, 'host', name, token(), true);
        return;
      }

      // guest
      if (typeof m.room !== 'string') { send(ws, { t: 'err', m: 'missing room' }); return; }
      const code = m.room.toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 6);
      const r = rooms.get(code);
      if (!r) { send(ws, { t: 'err', m: 'room not found' }); return; }
      if (r.guest && r.guest.token === m.token && !r.guest.ws && now - r.guest.goneAt < RECONNECT_MS) {
        attach(ws, r, 'guest', name, m.token, false);
        return;
      }
      if (r.guest && r.guest.ws) { send(ws, { t: 'err', m: 'room full' }); return; }
      attach(ws, r, 'guest', name, token(), true);
      return;
    }

    if (m.t === 'msg') {
      const room = ws.room;
      if (!room) { send(ws, { t: 'err', m: 'join first' }); return; }
      if (typeof m.d !== 'string' || m.d.length > MAX_PAYLOAD) { send(ws, { t: 'err', m: 'bad payload' }); return; }
      const peer = room.other(ws.role);
      if (!peer || !peer.ws) { send(ws, { t: 'peer', state: 'left' }); return; }
      room.lastActive = Date.now();
      send(peer.ws, { t: 'msg', d: m.d });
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

// keep-alive: drop sockets that stopped answering, and forget rooms that went quiet
const janitor = setInterval(() => {
  const now = Date.now();
  for (const ws of wss.clients) {
    if (ws.isAlive === false) { ws.terminate(); continue; }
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
}, 30000);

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
