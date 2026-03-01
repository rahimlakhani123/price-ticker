# Price Ticker — HTTP POST → WebSocket Push

Clients register their tickers via HTTP POST, receive a session token,
then open a WebSocket using that token. The server pushes GZIP-compressed
XML market data every 5 seconds — personalised per client.

## Architecture

```
┌─────────────────────────────────────────────────────────────────┐
│                           SERVER                                 │
│                                                                  │
│  POST /api/subscriptions  →  SubscriptionResource               │
│    validates tickers          stores token → ticker list         │
│    returns token + wsUrl      (5 min TTL, single-use)           │
│                                                                  │
│  ws://host/ws/prices/{token}  →  PriceSocket                    │
│    claims token               looks up ticker list               │
│    registers session          starts DataPushScheduler           │
│    sends Connected            pushes XML every 5s               │
└─────────────────────────────────────────────────────────────────┘

┌─────────────────────────────────────────────────────────────────┐
│                           CLIENT                                 │
│                                                                  │
│  1. POST /api/subscriptions   {"topic":"prices","tickers":[...]}│
│  2. Receive token + wsUrl                                        │
│  3. WebSocket connect to wsUrl                                   │
│  4. Receive Connected                                            │
│  5. Every 5s:                                                    │
│       ← FrameStart (JSON text)                                  │
│       ← [binary chunk 1 — GZIP bytes]                           │
│       ← [binary chunk N — GZIP bytes]                           │
│       ← FrameEnd (JSON text)                                    │
│     Reassemble → decompress → XML                               │
└─────────────────────────────────────────────────────────────────┘
```

## Structure

```
src/main/java/com/example/
├── Main.java                              ← Jetty server (port 8080)
├── AppConfig.java                         ← Jersey scanner
├── resource/
│   └── SubscriptionResource.java         ← POST /api/subscriptions
│                                            GET  /api/subscriptions/tickers
├── store/
│   └── SubscriptionStore.java            ← token store with TTL + single-use claim
├── websocket/
│   ├── message/
│   │   ├── ServerMessage.java            ← sealed: Connected|FrameStart|FrameEnd|Error
│   │   └── ServerMessageEncoder.java     ← Encoder.Text: ServerMessage → JSON
│   ├── PriceSocket.java                  ← ws://.../ws/prices/{token}
│   ├── DataPushScheduler.java            ← generates + sends XML every 5s
│   ├── TopicRegistry.java                ← active session → ticker list
│   ├── XmlDataGenerator.java             ← filtered XML generator
│   └── CompressionUtil.java              ← GZIP compress / decompress
└── client/
    ├── PriceClient.java                  ← POST then WebSocket, auto-reconnect
    ├── PriceClientMain.java              ← runs two clients simultaneously
    ├── ChunkAssembler.java               ← reassembles chunks + decompresses
    └── ReconnectManager.java             ← exponential backoff
```

## Build & Run

```bash
# Build
./gradlew shadowJar

# Run server
java -jar build/libs/price-ticker-1.0-SNAPSHOT.jar

# Run clients (separate terminal)
./gradlew run --main-class com.example.client.PriceClientMain
```

## REST API

### POST /api/subscriptions

Request:
```json
{
  "topic":   "prices",
  "tickers": ["AAPL", "GOOG", "MSFT"]
}
```

Response 201:
```json
{
  "token":     "550e8400-e29b-41d4-a716-446655440000",
  "wsUrl":     "ws://localhost:8080/ws/prices/550e8400-e29b-41d4-a716-446655440000",
  "topic":     "prices",
  "tickers":   ["AAPL", "GOOG", "MSFT"],
  "expiresIn": 300
}
```

Response 400:
```json
{
  "error":  "Bad Request",
  "detail": "Unknown tickers: [XXXX]. Known: [AAPL, GOOG, ...]"
}
```

### GET /api/subscriptions/tickers
Returns all known tickers and allowed topics.

## WebSocket Protocol

### Server → Client (text frames, JSON)

```json
{"type":"connected",  "topic":"prices","tickerCount":3,"intervalSeconds":5}
{"type":"frameStart", "topic":"prices","chunks":1,"size":3842}
{"type":"frameEnd",   "topic":"prices","chunks":1}
{"type":"error",      "message":"Token not found or expired"}
```

### Server → Client (binary frames)
Between `frameStart` and `frameEnd`: GZIP-compressed XML bytes in 64KB chunks.

### Client → Server
Nothing — connection is receive-only.

## Manual Test with curl + wscat

```bash
# Step 1 — register tickers via HTTP POST
curl -s -X POST http://localhost:8080/api/subscriptions \
  -H "Content-Type: application/json" \
  -d '{"topic":"prices","tickers":["AAPL","GOOG","MSFT"]}' | jq .

# Response includes token and wsUrl
# {
#   "token": "abc-123",
#   "wsUrl": "ws://localhost:8080/ws/prices/abc-123",
#   ...
# }

# Step 2 — connect WebSocket with token
wscat -c ws://localhost:8080/ws/prices/abc-123

# Immediately receive:
# {"type":"connected","topic":"prices","tickerCount":3,"intervalSeconds":5}
# (binary frames arrive every 5 seconds)

# Invalid token
wscat -c ws://localhost:8080/ws/prices/bad-token
# {"type":"error","message":"Token not found or expired. POST /api/subscriptions first."}
# (connection closes)
```

## Valid Topics and Tickers

Topics:  `prices`, `orders`, `news`

Tickers: `AAPL` `GOOG` `MSFT` `AMZN` `META` `TSLA` `NVDA` `JPM` `BAC` `GS`

## Key Design Decisions

| Decision | Reason |
|---|---|
| Token is single-use | Prevents token sharing / replay |
| Token TTL = 5 min | Client must connect promptly after POST |
| Tickers validated at POST | Fail fast before WebSocket is opened |
| No commands over WebSocket | Simpler — server pushes, client listens |
| Reconnect re-POSTs | Token consumed on first connect — fresh token needed |
| GZIP before chunking | Compress small, chunk smaller — less data on the wire |
| 64KB chunk size | Safe across all proxies, well under frame limits |
