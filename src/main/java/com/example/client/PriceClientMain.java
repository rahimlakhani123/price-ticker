package com.example.client;

/**
 * Runs two price clients simultaneously — each with different tickers.
 *
 * Each client:
 *   1. POSTs to /api/subscriptions with its tickers → receives token
 *   2. Opens WebSocket ws://localhost:8080/ws/prices/{token}
 *   3. Receives GZIP-compressed XML every 5 seconds
 *   4. Reconnects automatically if disconnected (re-POSTs for a fresh token)
 */
public class PriceClientMain {

    public static void main(String[] args) throws Exception {

        // Client A — AAPL, GOOG, MSFT
        PriceClient clientA = new PriceClient("prices", "AAPL", "GOOG", "MSFT") {
            @Override
            protected void onXmlReceived(String xml) {
                System.out.println("[ClientA] ✓ " + xml.length() + " chars received");
                // TODO: parse with JAXB / DOM / SAX
            }
        };

        // Client B — TSLA, NVDA, AMZN
        PriceClient clientB = new PriceClient("prices", "TSLA", "NVDA", "AMZN") {
            @Override
            protected void onXmlReceived(String xml) {
                System.out.println("[ClientB] ✓ " + xml.length() + " chars received");
            }
        };

        // Both POST first, then open WebSocket
        clientA.start();
        clientB.start();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("Shutting down...");
            clientA.stop();
            clientB.stop();
        }));

        System.out.println("Clients running — press Ctrl+C to stop.");
        Thread.currentThread().join();
    }
}
