# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

```bash
# Build
./gradlew build

# Run tests
./gradlew test

# Run a single test class
./gradlew test --tests "com.estangi.fix.tester.SomeTest"

# Run the full demo (server + two clients in one JVM)
./gradlew run

# Run server standalone
./gradlew runServer

# Run client (scenario-based)
./gradlew runClient1
./gradlew runClient1 -Pscenario=src/main/resources/scenarios/logon_and_order.fix

# Run client with browser GUI
./gradlew runWebClient1    # http://localhost:8080
./gradlew runWebClient2    # http://localhost:8081
```

All Gradle tasks are in the `fix` group (`./gradlew tasks --group fix`).

## Architecture

### Core pattern

Every component wraps QuickFIX/J, which owns the entire FIX session layer (Logon/Logout handshake, Heartbeat, TestRequest, ResendRequest, MsgSeqNum tracking, auto-reconnect). Application code never constructs session-level tags (8, 9, 10, 34, 49, 52, 56) manually; QFJ fills them in automatically.

```
FixApplication (implements quickfix.Application)
    ↑ shared by both server and client sides
    ↓
FixServer (SocketAcceptor)       FixClient (SocketInitiator)
    ↓                                ↓
ServerMain / Main           ClientMain / WebClientMain
```

### Message flow — inbound

`FixApplication.fromAdmin` / `fromApp` → `dispatch()` → `messageHandler`.

`setMessageHandler` replaces any previous handler. `ScenarioPlayer` calls it in its constructor to feed its `EXPECT` inbox, so any handler registered on `FixClient` before constructing `ScenarioPlayer` will be overwritten.

### Message flow — outbound

`FixClient.send(String)` parses the pipe-delimited string with `FixServer.buildQfjMessage()`, which strips session tags and delegates to `Session.sendToTarget()`. `FixMessage.parse()` accepts either `|` or real SOH as delimiter.

### Client entry points (all under `src/main/java/.../tester/`)

| Class | Mode |
|---|---|
| `ClientMain` | Runs a scenario file, then stays connected (Ctrl+C to stop) |
| `WebClientMain` | Starts HTTP server + SSE stream for browser GUI (`gui.html` served with `${CLIENT_ID}` substituted) |

### Scenario file format (`.fix`)

One command per line; `#` comments ignored.

```
CONNECT
SEND 35=D|11=ORD-001|55=AAPL|54=1|38=100|40=2|44=150.00
SLEEP 500
EXPECT 35=8
EXPECT 35=8 TIMEOUT 10000
DISCONNECT
```

`${TIMESTAMP}` in `SEND` is replaced with `yyyyMMdd-HH:mm:ss.SSS`. Session tags are silently dropped.

### Config files (`src/main/resources/`)

- `server.cfg` — acceptor on port 9878, accepts CLIENT1 and CLIENT2
- `client1.cfg` / `client2.cfg` — initiators pointing to `localhost:9878`
- `UseDataDictionary=N` everywhere — intentional, allows sending raw/partial test messages without FIX spec validation

### Web GUI

Single-file (`gui.html`). Communicates with `WebGui` via:
- `POST /connect?username=&password=` — starts async Logon
- `POST /disconnect`
- `POST /send` — body is pipe-delimited FIX
- `GET /events` — SSE stream; event types: `recv`, `sent`, `admin`, `error-msg`, `session`
