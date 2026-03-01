package com.example;

import com.example.websocket.PriceSocket;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.eclipse.jetty.servlet.ServletHolder;
import org.eclipse.jetty.websocket.jakarta.server.config.JakartaWebSocketServletContainerInitializer;
import org.glassfish.jersey.servlet.ServletContainer;

public class Main {

    public static void main(String[] args) throws Exception {

        Server server = new Server();

        ServerConnector connector = new ServerConnector(server);
        connector.setPort(8080);
        server.addConnector(connector);

        // SESSIONS required for Jakarta WebSocket
        ServletContextHandler context = new ServletContextHandler(
            ServletContextHandler.SESSIONS
        );
        context.setContextPath("/");

        // ── Jersey — handles POST /api/subscriptions ──────────────────────────
        ServletHolder jerseyServlet = new ServletHolder(
            new ServletContainer(new AppConfig())
        );
        context.addServlet(jerseyServlet, "/api/*");

        // ── Jakarta WebSocket — handles ws://host/ws/prices/{token} ──────────
        JakartaWebSocketServletContainerInitializer.configure(context, (servletContext, wsContainer) -> {
            wsContainer.setDefaultMaxTextMessageBufferSize(64  * 1024);   // 64 KB
            wsContainer.setDefaultMaxBinaryMessageBufferSize(512 * 1024); // 512 KB
            wsContainer.setDefaultMaxSessionIdleTimeout(120_000);         // 2 min

            wsContainer.addEndpoint(PriceSocket.class);
        });

        server.setHandler(context);
        server.start();

        System.out.println("──────────────────────────────────────────────────────");
        System.out.println("  POST  → http://localhost:8080/api/subscriptions");
        System.out.println("  WS   → ws://localhost:8080/ws/prices/{token}");
        System.out.println("──────────────────────────────────────────────────────");

        server.join();
    }
}
