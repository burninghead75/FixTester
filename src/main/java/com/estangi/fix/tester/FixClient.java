package com.estangi.fix.tester;

import quickfix.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * FIX initiator (client) backed by QuickFIX/J.
 *
 * QuickFIX/J automatically handles:
 *   - Logon / Logout handshake
 *   - Heartbeat / TestRequest / ResendRequest
 *   - MsgSeqNum tracking and gap-fill
 *   - Reconnection (configurable via ReconnectInterval in .cfg)
 *
 * Raw text messages are sent via send(String), where:
 *   - Fields are '|'-delimited (SOH substitute)
 *   - Tag 35 (MsgType) is required in the string
 *   - Session-level tags (8, 9, 10, 34, 49, 52, 56, …) are ignored;
 *     QuickFIX/J fills them in from the session configuration
 *
 * Example:
 *   client.send("35=D|11=ORD-001|55=AAPL|54=1|38=100|40=2|44=150.00");
 *   // or with full header — session tags will be stripped:
 *   client.send("8=FIX.4.2|35=D|49=CLIENT1|56=SERVER|34=2|52=${TIMESTAMP}|11=ORD-001|...");
 */
public class FixClient {

    private static final Logger log = Logger.getLogger(FixClient.class.getName());

    private final String clientId;
    private final FixApplication application;
    private final Initiator initiator;
    private SessionID sessionID;
    private boolean started = false;

    public FixClient(String clientId, SessionSettings settings) throws ConfigError {
        this.clientId   = clientId;
        application     = new FixApplication();
        MessageStoreFactory storeFactory = new MemoryStoreFactory();
        LogFactory           logFactory  = new ScreenLogFactory(settings);
        MessageFactory       msgFactory  = new DefaultMessageFactory();
        initiator = new SocketInitiator(application, storeFactory, settings, logFactory, msgFactory);
    }

    /**
     * Called for every message received from the server (admin + application).
     * Set this before calling connect() so no messages are missed.
     */
    public void setMessageHandler(Consumer<Message> handler) {
        application.setMessageHandler((sid, msg) -> handler.accept(msg));
    }

    /** true = logged on, false = logged out. */
    public void setSessionStateHandler(Consumer<Boolean> handler) {
        application.setSessionStateHandler(handler);
    }

    /** Credentials injected into the Logon message (tags 553/554). */
    public void setCredentials(String username, String password) {
        application.setCredentials(username, password);
    }

    // -------------------------------------------------------------------------
    // Lifecycle
    // -------------------------------------------------------------------------

    /**
     * Start the initiator and block until the FIX session is logged on (max 10 s).
     * QuickFIX/J sends the Logon message automatically.
     */
    /**
     * Connect and wait for the Logon handshake (max 10 s).
     * Safe to call multiple times — restarts the initiator if previously stopped.
     */
    public void connect() throws ConfigError, InterruptedException {
        if (!started) {
            initiator.start();
            started = true;
            for (SessionID sid : initiator.getSessions()) { sessionID = sid; break; }
            if (sessionID == null)
                throw new ConfigError("No sessions found for " + clientId);
        }
        CompletableFuture<Void> logonFuture = application.awaitLogon(sessionID);
        try {
            logonFuture.get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new ConfigError("[" + clientId + "] Logon timeout: " + e.getMessage());
        }
        log.info("[" + clientId + "] Logged on: " + sessionID);
    }

    /**
     * Send Logout and fully stop the initiator.
     * After this, connect() can be called again to reconnect.
     */
    public void disconnect() {
        initiator.stop();
        started = false;
        log.info("[" + clientId + "] Disconnected.");
    }

    /** true if the FIX session is currently logged on. */
    public boolean isLoggedOn() {
        if (sessionID == null) return false;
        Session s = Session.lookupSession(sessionID);
        return s != null && s.isLoggedOn();
    }

    // -------------------------------------------------------------------------
    // Sending
    // -------------------------------------------------------------------------

    /**
     * Send a FIX message from a raw text string.
     *
     * Format: '|'-delimited fields, tag 35 mandatory.
     * Session-level tags are stripped; QuickFIX/J fills them in.
     * ${TIMESTAMP} is NOT substituted here — do it in the caller (ScenarioPlayer does this).
     *
     * @throws SessionNotFound if the session is not active
     */
    public void send(String rawMessage) throws SessionNotFound {
        ensureConnected();
        Message msg = FixServer.buildQfjMessage(rawMessage);
        log.info("[" + clientId + "] SEND >> " + rawMessage);
        Session.sendToTarget(msg, sessionID);
    }

    /** Send a pre-built QuickFIX/J Message. */
    public void send(Message msg) throws SessionNotFound {
        ensureConnected();
        Session.sendToTarget(msg, sessionID);
    }

    // -------------------------------------------------------------------------
    // Accessors
    // -------------------------------------------------------------------------

    public String    getClientId() { return clientId; }
    public SessionID getSessionID() { return sessionID; }
    public boolean   isConnected()  { return sessionID != null && Session.lookupSession(sessionID) != null; }

    private void ensureConnected() throws SessionNotFound {
        if (sessionID == null) {
            throw new SessionNotFound("[" + clientId + "] Not connected. Call connect() first.");
        }
    }
}
