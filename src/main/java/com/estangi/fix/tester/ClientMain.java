package com.estangi.fix.tester;

import quickfix.SessionSettings;
import java.util.Arrays;
import java.util.logging.*;

/**
 * Start a FIX client standalone and replay a scenario.
 *
 * Usage via Gradle:
 *   ./gradlew runClient1                                         (built-in demo scenario)
 *   ./gradlew runClient2                                         (built-in demo scenario)
 *   ./gradlew runClient1 -Pscenario=src/main/resources/scenarios/logon_and_order.fix
 *   ./gradlew runClient2 -Pscenario=path/to/my_scenario.fix
 *
 * Or directly:
 *   java -cp <classpath> com.estangi.fix.tester.ClientMain CLIENT1 [scenario.fix]
 *   java -cp <classpath> com.estangi.fix.tester.ClientMain CLIENT2 [scenario.fix]
 */
public class ClientMain {

    public static void main(String[] args) throws Exception {
        configureLogging();

        if (args.length < 1) {
            System.err.println("Usage: ClientMain <CLIENT1|CLIENT2> [scenario.fix]");
            System.exit(1);
        }

        String clientId    = args[0].toUpperCase();   // CLIENT1 or CLIENT2
        String scenarioFile = args.length > 1 ? args[1] : null;

        String cfgResource = "/" + clientId.toLowerCase() + ".cfg";
        SessionSettings settings = new SessionSettings(
                ClientMain.class.getResourceAsStream(cfgResource));

        FixClient client = new FixClient(clientId, settings);
        ScenarioPlayer player = new ScenarioPlayer(client);

        if (scenarioFile != null) {
            System.out.println("[" + clientId + "] Playing scenario: " + scenarioFile);
            player.playFile(scenarioFile);
        } else {
            // Built-in demo: connect and send one order — then stay connected
            player.play(Arrays.asList(
                "CONNECT",
                "SLEEP 300",
                "SEND 35=D|11=ORD-" + clientId + "-001|55=AAPL|54=1|38=100|40=2|44=150.00"
            ));
        }

        // Keep the session alive so heartbeats are visible. Ctrl+C to stop.
        System.out.println("[" + clientId + "] Session active — listening. Ctrl+C to disconnect.");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            client.disconnect();
            System.out.println("[" + clientId + "] Disconnected.");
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
