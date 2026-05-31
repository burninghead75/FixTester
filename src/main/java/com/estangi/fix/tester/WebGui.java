package com.estangi.fix.tester;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import quickfix.FieldNotFound;

import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.logging.Logger;

/**
 * Embedded HTTP server providing a browser-based GUI for the FIX client.
 *
 * Endpoints:
 *   GET  /        → serves gui.html (${CLIENT_ID} replaced server-side)
 *   POST /send    → body = raw FIX text (pipe-delimited), forwards to FixClient
 *   GET  /events  → Server-Sent Events stream for received / sent messages
 *
 * Browser connects via EventSource('/events') and receives:
 *   event: recv   → application message received from server
 *   event: admin  → admin message received (Logon, Heartbeat, Logout …)
 *   event: sent   → message just sent by this client
 *   event: error-msg → send error
 */
public class WebGui {

    private static final Logger log = Logger.getLogger(WebGui.class.getName());

    private final FixClient fixClient;
    private final String    clientId;
    private final int       port;
    private HttpServer httpServer;

    /** One OutputStream per connected SSE browser tab. */
    private final CopyOnWriteArrayList<OutputStream> sseClients = new CopyOnWriteArrayList<>();

    public WebGui(FixClient fixClient, String clientId, int port) {
        this.fixClient = fixClient;
        this.clientId  = clientId;
        this.port      = port;
    }

    /**
     * Register the FIX message handler (must be called before FixClient.connect())
     * and start the HTTP server.
     */
    public void start() throws IOException {
        fixClient.setMessageHandler(qfjMsg -> {
            // Convert SOH-delimited wire format to pipe-delimited for display
            String display = qfjMsg.toString().replace('\u0001', '|');

            String msgType = "";
            try { msgType = qfjMsg.getHeader().getString(35); }
            catch (FieldNotFound ignored) {}

            pushEvent(isAdminType(msgType) ? "admin" : "recv", display);
        });

        // Push FIX session state to the browser
        fixClient.setSessionStateHandler(loggedOn ->
                pushEvent("session", loggedOn ? "connected" : "disconnected"));

        httpServer = HttpServer.create(new InetSocketAddress(port), 0);
        httpServer.setExecutor(Executors.newCachedThreadPool());
        httpServer.createContext("/",           this::handleIndex);
        httpServer.createContext("/send",        this::handleSend);
        httpServer.createContext("/events",      this::handleEvents);
        httpServer.createContext("/connect",     this::handleConnect);
        httpServer.createContext("/disconnect",  this::handleDisconnect);
        httpServer.start();

        log.info("Web GUI started → http://localhost:" + port + "  (" + clientId + ")");
    }

    // -------------------------------------------------------------------------
    // Handlers
    // -------------------------------------------------------------------------

    private void handleIndex(HttpExchange ex) throws IOException {
        if (!"GET".equals(ex.getRequestMethod())) { ex.sendResponseHeaders(405, -1); return; }

        InputStream is = getClass().getResourceAsStream("/gui.html");
        if (is == null) {
            byte[] msg = "gui.html not found on classpath".getBytes();
            ex.sendResponseHeaders(500, msg.length);
            ex.getResponseBody().write(msg);
            ex.getResponseBody().close();
            return;
        }

        byte[] html = new String(is.readAllBytes(), StandardCharsets.UTF_8)
                .replace("${CLIENT_ID}", clientId)
                .getBytes(StandardCharsets.UTF_8);

        ex.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        ex.sendResponseHeaders(200, html.length);
        try (OutputStream out = ex.getResponseBody()) { out.write(html); }
    }

    private void handleSend(HttpExchange ex) throws IOException {
        if ("OPTIONS".equals(ex.getRequestMethod())) {
            ex.getResponseHeaders().set("Access-Control-Allow-Origin",  "*");
            ex.getResponseHeaders().set("Access-Control-Allow-Methods", "POST");
            ex.sendResponseHeaders(204, -1);
            return;
        }
        if (!"POST".equals(ex.getRequestMethod())) { ex.sendResponseHeaders(405, -1); return; }

        String rawMsg = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).trim();
        try {
            fixClient.send(rawMsg);
            pushEvent("sent", rawMsg);
            ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
            ex.sendResponseHeaders(200, 0);
            ex.getResponseBody().close();
        } catch (Exception e) {
            String err = e.getClass().getSimpleName() + ": " + e.getMessage();
            pushEvent("error-msg", err);
            byte[] errBytes = err.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
            ex.sendResponseHeaders(500, errBytes.length);
            try (OutputStream out = ex.getResponseBody()) { out.write(errBytes); }
        }
    }

    private void handleEvents(HttpExchange ex) throws IOException {
        if (!"GET".equals(ex.getRequestMethod())) { ex.sendResponseHeaders(405, -1); return; }

        ex.getResponseHeaders().set("Content-Type",               "text/event-stream; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control",              "no-cache");
        ex.getResponseHeaders().set("Access-Control-Allow-Origin","*");
        ex.getResponseHeaders().set("X-Accel-Buffering",         "no");  // disable nginx buffering
        ex.sendResponseHeaders(200, 0);

        OutputStream out = ex.getResponseBody();
        sseClients.add(out);
        log.info("SSE client connected (total: " + sseClients.size() + ")");

        // Flush headers immediately with an SSE comment
        try {
            out.write(": connected\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (IOException ignored) {}

        // Keep thread alive — ping every 20 s to detect disconnects
        try {
            while (true) {
                Thread.sleep(20_000);
                out.write(": ping\n\n".getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (Exception ignored) {
            // client disconnected or server stopping
        } finally {
            sseClients.remove(out);
            log.info("SSE client disconnected (total: " + sseClients.size() + ")");
            try { ex.close(); } catch (Exception ignored2) {}
        }
    }

    /**
     * POST /connect?username=X&password=Y
     * Sets credentials and starts the FIX logon in a background thread.
     * Returns 200 immediately; the browser learns the result via SSE "session" event.
     */
    private void handleConnect(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) { ex.sendResponseHeaders(405, -1); return; }

        String query    = ex.getRequestURI().getQuery();
        String username = queryParam(query, "username");
        String password = queryParam(query, "password");

        fixClient.setCredentials(username, password);

        Thread t = new Thread(() -> {
            try {
                fixClient.connect();
            } catch (Exception e) {
                pushEvent("error-msg", "Connect failed: " + e.getMessage());
            }
        }, "fix-connect");
        t.setDaemon(true);
        t.start();

        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.sendResponseHeaders(200, 0);
        ex.getResponseBody().close();
    }

    /** POST /disconnect — graceful Logout + stops the initiator. */
    private void handleDisconnect(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) { ex.sendResponseHeaders(405, -1); return; }
        fixClient.disconnect();
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.sendResponseHeaders(200, 0);
        ex.getResponseBody().close();
    }

    /** Extract a named parameter from a URL query string. */
    private static String queryParam(String query, String name) {
        if (query == null) return "";
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(name))
                return java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
        }
        return "";
    }

    // -------------------------------------------------------------------------
    // SSE broadcast
    // -------------------------------------------------------------------------

    /** Push an SSE event to all connected browser tabs. */
    public void pushEvent(String type, String data) {
        // SSE data lines must not contain raw newline characters
        String safe    = data.replace("\r", "").replace("\n", "\\n");
        byte[] payload = ("event: " + type + "\ndata: " + safe + "\n\n")
                .getBytes(StandardCharsets.UTF_8);

        sseClients.removeIf(out -> {
            try {
                out.write(payload);
                out.flush();
                return false;
            } catch (IOException e) {
                return true; // disconnected — remove
            }
        });
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static boolean isAdminType(String t) {
        return switch (t) {
            case "0", "1", "2", "3", "4", "5", "A" -> true;
            default -> false;
        };
    }

    public void stop() {
        if (httpServer != null) httpServer.stop(0);
    }
}
