package com.estangi.fix.tester;

import quickfix.Session;
import quickfix.SessionID;
import quickfix.SessionSettings;
import java.util.logging.*;

/**
 * Start the FIX server standalone.
 *
 *   ./gradlew runServer
 *
 * Listens on port 9878 (configured in server.cfg).
 * Accepts connections from CLIENT1 and CLIENT2.
 * QuickFIX/J handles Logon, Logout, Heartbeat, TestRequest automatically.
 * Press Ctrl+C to stop.
 */
public class ServerMain {

    public static void main(String[] args) throws Exception {
        configureLogging();

        SessionSettings settings = new SessionSettings(
                ServerMain.class.getResourceAsStream("/server.cfg"));

        FixServer server = new FixServer(settings);
        server.setMessageHandler((sessionID, msg) -> {
            try {
                String msgType = msg.getHeader().getString(35);
                // sessionID is SERVER->CLIENTx, so getTargetCompID() = the client that sent it
                String sender = sessionID.getTargetCompID();

                System.out.printf("[SERVER] from=%-8s  MsgType=%s%n", sender, msgType);

                // Forward application messages to the other client
                if (!isAdminType(msgType)) {
                    String target   = sender.equals("CLIENT1") ? "CLIENT2" : "CLIENT1";
                    SessionID toSID = new SessionID(sessionID.getBeginString(), "SERVER", target);
                    Session   toSes = Session.lookupSession(toSID);

                    if (toSes != null && toSes.isLoggedOn()) {
                        Session.sendToTarget(msg, toSID);
                        System.out.printf("[ROUTE]  %s → %s  MsgType=%s%n", sender, target, msgType);
                    } else {
                        System.out.printf("[ROUTE]  %s → %s  skipped (%s not connected)%n",
                                sender, target, target);
                    }
                }
            } catch (Exception e) {
                System.err.println("[SERVER ERROR] " + e.getMessage());
            }
        });

        server.start();
        System.out.println("FIX Server running on port 9878 — Ctrl+C to stop.");

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop();
            System.out.println("Server stopped.");
        }));

        Thread.currentThread().join(); // block until killed
    }

    private static boolean isAdminType(String t) {
        return switch (t) {
            case "0", "1", "2", "3", "4", "5", "A" -> true;
            default -> false;
        };
    }

    private static void configureLogging() {
        Logger root = Logger.getLogger("");
        root.setLevel(Level.WARNING);
        Logger.getLogger("com.estangi.fix.tester").setLevel(Level.INFO);
        ConsoleHandler ch = new ConsoleHandler();
        ch.setLevel(Level.INFO);
        ch.setFormatter(new SimpleFormatter() {
            @Override public synchronized String format(LogRecord r) {
                return String.format("[%s] %s%n", r.getLevel(), r.getMessage());
            }
        });
        for (Handler h : root.getHandlers()) root.removeHandler(h);
        root.addHandler(ch);
    }
}
