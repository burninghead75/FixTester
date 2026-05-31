package com.estangi.fix.tester;

import quickfix.SessionSettings;
import java.util.logging.*;

/**
 * Start a FIX client with a browser-based GUI.
 *
 *   ./gradlew runWebClient1   →  CLIENT1, Web GUI at http://localhost:8080
 *   ./gradlew runWebClient2   →  CLIENT2, Web GUI at http://localhost:8081
 *
 * Custom web port:
 *   ./gradlew runWebClient1 -PwebPort=9090
 */
public class WebClientMain {

    public static void main(String[] args) throws Exception {
        configureLogging();

        if (args.length < 1) {
            System.err.println("Usage: WebClientMain <CLIENT1|CLIENT2> [webPort]");
            System.exit(1);
        }

        String clientId = args[0].toUpperCase();
        int webPort     = args.length > 1
                ? Integer.parseInt(args[1])
                : (clientId.equals("CLIENT1") ? 8080 : 8081);

        SessionSettings settings = new SessionSettings(
                WebClientMain.class.getResourceAsStream("/" + clientId.toLowerCase() + ".cfg"));

        FixClient client = new FixClient(clientId, settings);
        WebGui    gui    = new WebGui(client, clientId, webPort);

        gui.start();   // registers handlers; user connects via the GUI

        System.out.println();
        System.out.println("  GUI  : http://localhost:" + webPort + "  ← open this in your browser");
        System.out.println("  Stop : Ctrl+C");
        System.out.println();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            client.disconnect();
            gui.stop();
            System.out.println(clientId + " stopped.");
        }));

        Thread.currentThread().join();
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
