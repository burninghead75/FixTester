package com.estangi.fix.tester;

import quickfix.SessionSettings;
import java.util.Arrays;
import java.util.List;
import java.util.logging.*;

/**
 * Demo: start a FIX server then run two clients in parallel.
 *
 * QuickFIX/J manages all session-level mechanics:
 *   - Logon / Logout handshake
 *   - Heartbeat exchange (HeartBtInt=30 in config)
 *   - Sequence number tracking
 *   - Auto-reconnect on disconnect
 *
 * Application messages are sent as raw text strings (see ScenarioPlayer).
 */
public class Main {

    public static void main(String[] args) throws Exception {
        configureLogging();

        // ---------------------------------------------------------------
        // Server
        // ---------------------------------------------------------------
        SessionSettings serverSettings = new SessionSettings(
                Main.class.getResourceAsStream("/server.cfg"));

        FixServer server = new FixServer(serverSettings);
        server.setMessageHandler((sessionID, msg) -> {
            try {
                String msgType = msg.getHeader().getString(35);
                System.out.printf("[SERVER] %s received MsgType=%s from %s%n",
                        sessionID.getTargetCompID(), msgType, sessionID.getSenderCompID());
            } catch (Exception ignored) {}
        });
        server.start();
        Thread.sleep(300); // give acceptor socket a moment to open

        // ---------------------------------------------------------------
        // Clients
        // ---------------------------------------------------------------
        SessionSettings client1Settings = new SessionSettings(
                Main.class.getResourceAsStream("/client1.cfg"));
        SessionSettings client2Settings = new SessionSettings(
                Main.class.getResourceAsStream("/client2.cfg"));

        FixClient client1 = new FixClient("CLIENT1", client1Settings);
        FixClient client2 = new FixClient("CLIENT2", client2Settings);

        // ---------------------------------------------------------------
        // Scenarios
        // Application tags only — session tags (8,9,10,34,49,52,56)
        // are handled by QuickFIX/J automatically.
        // ---------------------------------------------------------------
        List<String> scenario1 = Arrays.asList(
            "# CLIENT1: connect (QFJ sends Logon), place buy order, disconnect",
            "CONNECT",
            "SLEEP 200",
            "SEND 35=D|11=ORD-C1-001|55=AAPL|54=1|38=100|40=2|44=150.00",
            "SLEEP 500",
            "DISCONNECT"
        );

        List<String> scenario2 = Arrays.asList(
            "# CLIENT2: connect (QFJ sends Logon), place sell order, disconnect",
            "SLEEP 100",
            "CONNECT",
            "SLEEP 200",
            "SEND 35=D|11=ORD-C2-001|55=MSFT|54=2|38=200|40=1",
            "SLEEP 500",
            "DISCONNECT"
        );

        // ---------------------------------------------------------------
        // Run in parallel
        // ---------------------------------------------------------------
        ScenarioPlayer player1 = new ScenarioPlayer(client1);
        ScenarioPlayer player2 = new ScenarioPlayer(client2);

        Thread t1 = new Thread(() -> {
            try { player1.play(scenario1); }
            catch (Exception e) { e.printStackTrace(); }
        }, "scenario-1");

        Thread t2 = new Thread(() -> {
            try { player2.play(scenario2); }
            catch (Exception e) { e.printStackTrace(); }
        }, "scenario-2");

        t1.start();
        t2.start();
        t1.join();
        t2.join();

        Thread.sleep(500);
        server.stop();
        System.out.println("All scenarios completed.");
    }

    private static void configureLogging() {
        Logger root = Logger.getLogger("");
        root.setLevel(Level.WARNING); // suppress QFJ's verbose internal logs
        // Re-enable INFO for our own classes only
        Logger.getLogger("com.estangi.fix.tester").setLevel(Level.INFO);
        ConsoleHandler ch = new ConsoleHandler();
        ch.setLevel(Level.INFO);
        ch.setFormatter(new SimpleFormatter() {
            @Override
            public synchronized String format(LogRecord r) {
                return String.format("[%s] %s%n", r.getLevel(), r.getMessage());
            }
        });
        for (Handler h : root.getHandlers()) root.removeHandler(h);
        root.addHandler(ch);
    }
}
