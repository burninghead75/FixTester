package com.estangi.fix.tester;

import quickfix.Message;
import quickfix.SessionNotFound;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Replays a FIX test scenario from a list of commands or a .fix file.
 *
 * Scenario file format (one command per line, # for comments):
 *
 *   CONNECT                              connect and wait for Logon (QFJ handles the handshake)
 *   DISCONNECT                           send Logout and disconnect
 *
 *   SEND <fix-message>                   send a FIX message
 *                                        use '|' as SOH, tag 35 required
 *                                        ${TIMESTAMP} → current time (yyyyMMdd-HH:mm:ss.SSS)
 *                                        session tags (8,9,10,34,49,52,56) are ignored
 *
 *   SLEEP <millis>                       pause for N milliseconds
 *
 *   EXPECT <tag>=<value>                 wait up to 5 s for a message where tag==value
 *   EXPECT <tag>=<value> TIMEOUT <ms>   same with custom timeout
 *
 * Example (.fix file):
 *   CONNECT
 *   SEND 35=D|11=ORD-001|55=AAPL|54=1|38=100|40=2|44=150.00
 *   SLEEP 500
 *   EXPECT 35=8
 *   DISCONNECT
 */
public class ScenarioPlayer {

    private static final Logger log = Logger.getLogger(ScenarioPlayer.class.getName());
    private static final DateTimeFormatter FIX_TS =
            DateTimeFormatter.ofPattern("yyyyMMdd-HH:mm:ss.SSS");

    private final FixClient client;

    /**
     * All received messages (admin + application) are queued here for EXPECT matching.
     * They are stored as FixMessage for easy tag-based access.
     */
    private final BlockingQueue<FixMessage> inbox = new LinkedBlockingQueue<>();

    public ScenarioPlayer(FixClient client) {
        this.client = client;
        // Convert incoming QuickFIX/J Messages to our FixMessage for tag matching
        client.setMessageHandler(qfjMsg -> {
            FixMessage msg = FixMessage.parse(qfjMsg.toString());
            inbox.offer(msg);
        });
    }

    // -------------------------------------------------------------------------
    // Entry points
    // -------------------------------------------------------------------------

    /** Load and play a scenario from a .fix file. */
    public void playFile(String filePath) throws Exception {
        play(Files.readAllLines(Paths.get(filePath)));
    }

    /** Play a scenario from a list of command strings. */
    public void play(List<String> lines) throws Exception {
        log.info("[" + client.getClientId() + "] Starting scenario (" + lines.size() + " lines)");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            executeLine(line);
        }
        log.info("[" + client.getClientId() + "] Scenario finished.");
    }

    // -------------------------------------------------------------------------
    // Command dispatch
    // -------------------------------------------------------------------------

    private void executeLine(String line) throws Exception {
        if (line.startsWith("SEND ")) {
            String raw = substitute(line.substring(5).trim());
            log.info("[" + client.getClientId() + "] SEND " + raw);
            client.send(raw);

        } else if (line.startsWith("SLEEP ")) {
            int ms = Integer.parseInt(line.substring(6).trim());
            log.info("[" + client.getClientId() + "] SLEEP " + ms + "ms");
            Thread.sleep(ms);

        } else if (line.startsWith("EXPECT ")) {
            parseAndExpect(line.substring(7).trim());

        } else if (line.equals("CONNECT")) {
            inbox.clear(); // fresh inbox for this connection
            client.connect();

        } else if (line.equals("DISCONNECT")) {
            client.disconnect();

        } else {
            log.warning("[" + client.getClientId() + "] Unknown command: " + line);
        }
    }

    // -------------------------------------------------------------------------
    // EXPECT logic
    // -------------------------------------------------------------------------

    private void parseAndExpect(String args) throws InterruptedException {
        // Syntax: <tag>=<value>  [TIMEOUT <ms>]
        long timeoutMs = 5000;
        String condition = args;

        int timeoutIdx = args.toUpperCase().indexOf(" TIMEOUT ");
        if (timeoutIdx >= 0) {
            condition = args.substring(0, timeoutIdx).trim();
            timeoutMs = Long.parseLong(args.substring(timeoutIdx + 9).trim());
        }

        int eq = condition.indexOf('=');
        if (eq < 1) {
            log.warning("[" + client.getClientId() + "] Invalid EXPECT syntax: " + args);
            return;
        }
        int tag         = Integer.parseInt(condition.substring(0, eq).trim());
        String expected = condition.substring(eq + 1).trim();

        log.info("[" + client.getClientId() + "] EXPECT " + tag + "=" + expected
                + " (timeout " + timeoutMs + "ms)");
        expectMessage(tag, expected, timeoutMs);
    }

    private void expectMessage(int tag, String expected, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            long remaining = deadline - System.currentTimeMillis();
            FixMessage msg = inbox.poll(remaining, TimeUnit.MILLISECONDS);
            if (msg == null) break;
            if (expected.equals(msg.get(tag))) {
                log.info("[" + client.getClientId() + "] EXPECT MATCHED: " + tag + "=" + expected);
                return;
            }
            // Wrong message — keep waiting for the right one
        }
        log.warning("[" + client.getClientId() + "] EXPECT TIMEOUT: " + tag + "=" + expected);
    }

    // -------------------------------------------------------------------------
    // Substitution
    // -------------------------------------------------------------------------

    private String substitute(String s) {
        return s.replace("${TIMESTAMP}", LocalDateTime.now().format(FIX_TS));
    }
}
