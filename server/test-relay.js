'use strict';
/*
 * The relay's own checks, with no phone and no game: two sockets, a real server, and the
 * promises the game depends on. Run with `npm test` (it starts its own server on PORT+1).
 */
const { spawn } = require('child_process');
const WebSocket = require('ws');

const PORT = Number(process.env.PORT || 8899);
const URL = `ws://127.0.0.1:${PORT}/ws`;

let passes = 0, fails = 0;
function check(cond, msg) {
  if (cond) { passes++; console.log('ok   ' + msg); }
  else { fails++; console.log('FAIL ' + msg); }
}

function open() {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(URL);
    ws.queue = [];
    ws.on('message', (raw) => {
      let m; try { m = JSON.parse(raw.toString()); } catch (e) { return; }
      ws.queue.push(m);
    });
    ws.on('open', () => resolve(ws));
    ws.on('error', reject);
  });
}

function next(ws, type, ms = 4000) {
  return new Promise((resolve) => {
    const t0 = Date.now();
    const tick = setInterval(() => {
      const i = ws.queue.findIndex((m) => m.t === type);
      if (i >= 0) { const m = ws.queue.splice(i, 1)[0]; clearInterval(tick); resolve(m); }
      else if (Date.now() - t0 > ms) { clearInterval(tick); resolve(null); }
    }, 15);
  });
}

function send(ws, obj) { ws.send(JSON.stringify(obj)); }

async function main() {
  const server = spawn(process.execPath, ['server.js'], { env: { ...process.env, PORT: String(PORT) }, stdio: 'ignore' });
  await new Promise((r) => setTimeout(r, 700));

  try {
    const host = await open();
    send(host, { t: 'join', role: 'host', name: 'المستضيف' });
    const room = await next(host, 'room');
    check(room && room.code && room.code.length === 6, 'host gets a six-character room code');
    check(room && room.token && room.token.length > 10, 'host gets a reconnect token');
    const code = room.code;

    const guest = await open();
    send(guest, { t: 'join', role: 'guest', room: code, name: 'الضيف' });
    const guestRoom = await next(guest, 'room');
    check(guestRoom && guestRoom.role === 'guest', 'guest gets its own seat and token');
    const joined = await next(host, 'peer');
    check(joined && joined.state === 'joined', 'host is told when the guest arrives');

    send(host, { t: 'msg', d: 'FR 100 0 0 0 0 0 0 0 0 -1 -1 0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0' });
    const got = await next(guest, 'msg');
    check(got && got.d.startsWith('FR 100'), 'a state frame crosses from host to guest');

    send(guest, { t: 'msg', d: 'IN 1.00 0.00' });
    const back = await next(host, 'msg');
    check(back && back.d === 'IN 1.00 0.00', 'guest input crosses back to the host');

    const third = await open();
    send(third, { t: 'join', role: 'guest', room: code, name: 'ثالث' });
    const full = await next(third, 'err');
    check(full && /full/.test(full.m), 'a third player is refused: ' + (full && full.m));

    const wrong = await open();
    send(wrong, { t: 'join', role: 'guest', room: 'ZZZZZZ', name: 'x' });
    const nf = await next(wrong, 'err');
    check(nf && /not found/.test(nf.m), 'a wrong code is refused: ' + (nf && nf.m));

    const early = await open();
    send(early, { t: 'msg', d: 'IN 0 0' });
    const earlyErr = await next(early, 'err');
    check(earlyErr && /join first/.test(earlyErr.m), 'a message before joining is refused: ' + (earlyErr && earlyErr.m));
    send(early, { t: 'nonsense' });
    const unknown = await next(early, 'err');
    check(unknown && /unknown/.test(unknown.m), 'an unknown message type is refused');

    guest.close();
    const left = await next(host, 'peer');
    check(left && left.state === 'left', 'host is told when the guest drops');

    // reconnect: the guest takes its seat back with the token
    const guest2 = await open();
    send(guest2, { t: 'join', role: 'guest', room: code, name: 'الضيف', token: guestRoom.token });
    const again = await next(host, 'peer');
    check(again && again.state === 'back', 'a dropped guest can take the same seat back');

    // a phone that lost its network without closing the socket still holds the old seat here;
    // the same phone coming back with its token must get the room back, not a second room
    let hostClosed = null;
    host.on('close', (c, why) => { hostClosed = c; });
    const host2 = await open();
    send(host2, { t: 'join', role: 'host', room: code, name: 'المستضيف', token: room.token });
    const same = await next(host2, 'room');
    check(same && same.code === code, 'a host whose old socket is still open takes its room back (' + (same && same.code) + ')');
    check(same && same.token === room.token, 'and keeps the same token');
    await new Promise((r) => setTimeout(r, 300));
    check(hostClosed === 1000, 'the stale socket is closed, not left to forward the match (' + hostClosed + ')');
    host2.close();

    // and the same for the guest: a phone that dropped off the network keeps its seat
    const guest3 = await open();
    send(guest3, { t: 'join', role: 'guest', room: code, name: 'الضيف', token: guestRoom.token });
    const gseat = await next(guest3, 'room');
    check(gseat && gseat.code === code, 'a guest whose old socket is still open takes its seat back (' + (gseat && gseat.code) + ')');
    guest3.close();

    guest2.close(); third.close(); wrong.close(); early.close();
  } finally {
    server.kill();
  }

  console.log(`relay: ${passes} passed, ${fails} failed`);
  if (fails) process.exit(1);
}

main().catch((e) => { console.error(e); process.exit(1); });
