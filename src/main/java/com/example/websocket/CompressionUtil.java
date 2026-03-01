package com.example.websocket;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * GZIP compress / decompress utility.
 *
 * Server: DataPushScheduler calls compress() before chunking.
 * Client: ChunkAssembler calls decompress() after reassembly.
 */
public class CompressionUtil {

    public static byte[] compress(String data) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(data.getBytes("UTF-8"));
        }
        return out.toByteArray();
    }

    public static String decompress(byte[] compressed) throws Exception {
        ByteArrayInputStream in = new ByteArrayInputStream(compressed);
        try (GZIPInputStream gzip = new GZIPInputStream(in)) {
            return new String(gzip.readAllBytes(), "UTF-8");
        }
    }
}
