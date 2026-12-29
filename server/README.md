# Power Pitch relay

A tiny Node service that lets two phones play each other from anywhere. It pairs the two
sockets of a room and forwards their messages. It never simulates the match, never stores a
score and keeps nothing on disk: a room lives in memory and is forgotten five minutes after
the last message.

- One WebSocket endpoint: `/ws`
- `GET /health` for uptime checks and to keep the free tier awake
- No database, no accounts, no keys

## Run it locally

```bash
npm install
PORT=8787 node server.js
```

Then point the game at it. In `src/ppitch/NetConfig.java`:

```java
public static final String SERVER_URL = "ws://10.0.2.2:8787/ws"; // Android emulator -> this machine
```

## Deploy on Render (free)

1. Push this repository to GitHub (it already is).
2. Render → **New → Web Service** → pick this repo.
3. Root directory `server`, runtime **Node**, build `npm install`, start `npm start`.
4. Plan **Free**. No environment variables are needed; Render injects `PORT`.
5. Copy the service URL into `NetConfig.SERVER_URL`, with `wss://` and the `/ws` path:

```java
public static final String SERVER_URL = "wss://<service>.onrender.com/ws";
```

`render.yaml` in this folder does the same thing as a Blueprint if you prefer that route.

The free plan sleeps after ~15 minutes without traffic. The first player to open the online
screen wakes it; that first connection can take 20–40 seconds, then the room opens normally.
The health endpoint is what a free uptime pinger would hit if you ever want it warm.

## Protocol

Client → server (JSON, one object per text frame):

```json
{"t":"join","role":"host","name":"Ahmad"}
{"t":"join","room":"K7M2QX","role":"guest","name":"Sami","token":"...reconnect only..."}
{"t":"msg","d":"FR 120 ..."}
{"t":"bye"}
```

Server → client:

```json
{"t":"room","code":"K7M2QX","token":"...","role":"host"}
{"t":"peer","state":"joined|left|back"}
{"t":"msg","d":"..."}
{"t":"err","m":"room not found"}
```

Rules the server enforces: two seats per room, 16 KB per relayed message, ~150 messages per
second per socket, text frames only, and a seat can be taken back with its token for 90
seconds after a drop.

## Test

`node test-relay.js` starts the server, opens a host and a guest, and checks that a message
crosses, that a third player is refused, that a wrong code is refused, and that the host is
told when the guest leaves.
