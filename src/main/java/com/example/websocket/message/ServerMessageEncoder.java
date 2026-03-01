package com.example.websocket.message;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.websocket.EncodeException;
import jakarta.websocket.Encoder;
import jakarta.websocket.EndpointConfig;

/**
 * Encoder.Text — Jakarta calls this when sendObject(ServerMessage) is called.
 * Converts a typed ServerMessage into a JSON string text frame.
 *
 * Flow:
 *   sendObject(new ServerMessage.Connected(...))
 *       ↓
 *   ServerMessageEncoder.encode()
 *       ↓
 *   {"type":"connected","topic":"prices","tickerCount":3,"intervalSeconds":5}
 *       ↓
 *   text frame sent to client
 */
public class ServerMessageEncoder implements Encoder.Text<ServerMessage> {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public String encode(ServerMessage message) throws EncodeException {
        try {
            return MAPPER.writeValueAsString(message);
        } catch (Exception e) {
            throw new EncodeException(message,
                "Failed to encode ServerMessage: " + e.getMessage(), e);
        }
    }

    @Override public void init(EndpointConfig config) {}
    @Override public void destroy() {}
}
