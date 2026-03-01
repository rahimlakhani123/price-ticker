package com.example.client;

import com.example.websocket.CompressionUtil;

import java.io.ByteArrayOutputStream;

/**
 * Accumulates binary chunks received between FrameStart and FrameEnd,
 * then GZIP decompresses the reassembled bytes into the original XML string.
 *
 * Lifecycle per push cycle:
 *   start()     ← called when FrameStart arrives
 *   addChunk()  ← called for each binary frame received
 *   finish()    ← called when FrameEnd arrives → returns decompressed XML
 */
public class ChunkAssembler {

    private ByteArrayOutputStream buffer;
    private String  topic;
    private int     expectedChunks;
    private int     receivedChunks;
    private int     expectedSize;
    private boolean active;

    public void start(String topic, int expectedChunks, int expectedSize) {
        this.topic          = topic;
        this.expectedChunks = expectedChunks;
        this.expectedSize   = expectedSize;
        this.receivedChunks = 0;
        this.buffer         = new ByteArrayOutputStream(expectedSize);
        this.active         = true;
        System.out.printf("[Assembler] Started: topic=%s expecting %d chunks (%,d bytes compressed)%n",
            topic, expectedChunks, expectedSize);
    }

    public void addChunk(byte[] chunk) {
        if (!active) {
            System.err.println("[Assembler] Chunk received but no active assembly — ignoring");
            return;
        }
        try {
            buffer.write(chunk);
            receivedChunks++;
            System.out.printf("[Assembler] Chunk %d/%d (%,d bytes)%n",
                receivedChunks, expectedChunks, chunk.length);
        } catch (Exception e) {
            System.err.println("[Assembler] Failed to write chunk: " + e.getMessage());
        }
    }

    /**
     * Called on FrameEnd — reassembles all chunks and GZIP decompresses.
     * @return decompressed XML string, or null on failure
     */
    public String finish() {
        if (!active) return null;
        active = false;

        if (receivedChunks != expectedChunks) {
            System.err.printf("[Assembler] WARNING: expected %d chunks but got %d%n",
                expectedChunks, receivedChunks);
        }

        try {
            byte[] compressed = buffer.toByteArray();
            String xml        = CompressionUtil.decompress(compressed);
            System.out.printf("[Assembler] Finished: decompressed to %,d bytes of XML%n",
                xml.length());
            return xml;
        } catch (Exception e) {
            System.err.println("[Assembler] Decompression failed: " + e.getMessage());
            return null;
        }
    }

    public boolean isActive() { return active; }
    public String  getTopic() { return topic;  }
}
