package com.example.websocket.message;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Sealed hierarchy of every message the server sends to a client.
 *
 * Wire format — JSON text frames with a "type" discriminator:
 *
 *   {"type":"connected",  "topic":"prices","tickerCount":3,"intervalSeconds":5}
 *   {"type":"frameStart", "topic":"prices","chunks":2,"size":98304}
 *   {"type":"frameEnd",   "topic":"prices","chunks":2}
 *   {"type":"error",      "message":"Token not found or expired"}
 *
 * Binary frames (GZIP-compressed XML chunks) are sent between frameStart
 * and frameEnd and bypass this encoder entirely.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = ServerMessage.Connected.class,  name = "connected"),
    @JsonSubTypes.Type(value = ServerMessage.FrameStart.class, name = "frameStart"),
    @JsonSubTypes.Type(value = ServerMessage.FrameEnd.class,   name = "frameEnd"),
    @JsonSubTypes.Type(value = ServerMessage.Error.class,      name = "error"),
})
public sealed interface ServerMessage
    permits ServerMessage.Connected,
            ServerMessage.FrameStart,
            ServerMessage.FrameEnd,
            ServerMessage.Error {

    /** Sent immediately after WebSocket handshake succeeds. */
    record Connected(
        String topic,
        int    tickerCount,
        int    intervalSeconds
    ) implements ServerMessage {}

    /** Sent before the first binary chunk of each push cycle. */
    record FrameStart(
        String topic,
        int    chunks,
        int    size
    ) implements ServerMessage {}

    /** Sent after the last binary chunk of each push cycle. */
    record FrameEnd(
        String topic,
        int    chunks
    ) implements ServerMessage {}

    /** Sent when something goes wrong — connection will close after this. */
    record Error(String message) implements ServerMessage {}
}
