package com.example.websocket;

import java.time.Instant;
import java.util.Random;
import java.util.Set;

/**
 * Generates XML market data filtered to a specific set of tickers.
 * Filtering happens here — before compression — so each client only
 * pays the cost for their own tickers.
 */
public class XmlDataGenerator {

    private static final Random RNG = new Random();

    private static final String[] EXCHANGES = {
        "NYSE", "NASDAQ", "LSE", "XETRA", "TSE"
    };

    public static String generate(String topic, Set<String> tickers) {
        StringBuilder sb = new StringBuilder();

        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<feed topic=\"").append(topic).append("\"")
          .append(" timestamp=\"").append(Instant.now()).append("\"")
          .append(" count=\"").append(tickers.size()).append("\">\n");

        for (String symbol : tickers) {
            double price  = 100 + RNG.nextDouble() * 900;
            double change = (RNG.nextDouble() - 0.5) * 10;
            long   volume = RNG.nextLong(1_000_000);

            sb.append("  <instrument>\n");
            sb.append("    <symbol>").append(symbol).append("</symbol>\n");
            sb.append("    <exchange>")
              .append(EXCHANGES[RNG.nextInt(EXCHANGES.length)])
              .append("</exchange>\n");
            sb.append("    <price currency=\"USD\">")
              .append(String.format("%.4f", price)).append("</price>\n");
            sb.append("    <change>")
              .append(String.format("%.4f", change)).append("</change>\n");
            sb.append("    <changePct>")
              .append(String.format("%.2f", (change / price) * 100))
              .append("</changePct>\n");
            sb.append("    <volume>").append(volume).append("</volume>\n");
            sb.append("    <open>")
              .append(String.format("%.4f", price - change)).append("</open>\n");
            sb.append("    <high>")
              .append(String.format("%.4f", price + RNG.nextDouble() * 5))
              .append("</high>\n");
            sb.append("    <low>")
              .append(String.format("%.4f", price - RNG.nextDouble() * 5))
              .append("</low>\n");
            sb.append("    <timestamp>").append(Instant.now()).append("</timestamp>\n");
            sb.append("  </instrument>\n");
        }

        sb.append("</feed>");
        return sb.toString();
    }
}
