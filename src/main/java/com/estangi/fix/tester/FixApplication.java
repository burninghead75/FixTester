package com.estangi.fix.tester;

import quickfix.*;
import quickfix.field.Password;
import quickfix.field.Username;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * QuickFIX/J Application implementation shared by server and clients.
 *
 * Callbacks:
 *   onLogon    - session established (both sides)
 *   onLogout   - session terminated
 *   fromAdmin  - admin messages received (Logon, Heartbeat, TestRequest, Logout)
 *   fromApp    - application messages received (orders, executions, etc.)
 *
 * All received messages (admin + app) are forwarded to the user-supplied messageHandler
 * so that ScenarioPlayer's EXPECT command can match on any incoming message.
 */
public class FixApplication implements Application {

    private static final Logger log = Logger.getLogger(FixApplication.class.getName());

    /** Called for every received message (admin or app), keyed by SessionID. */
    private BiConsumer<SessionID, Message> messageHandler;

    /** Called with true on logon, false on logout. */
    private Consumer<Boolean> sessionStateHandler;

    /** Credentials injected into the next Logon message (tags 553/554). */
    private volatile String credUsername;
    private volatile String credPassword;

    /**
     * Futures that complete when a session logs on.
     * Both onLogon() and awaitLogon() use computeIfAbsent so they are
     * race-condition safe regardless of which is called first.
     */
    private final ConcurrentHashMap<SessionID, CompletableFuture<Void>> logonFutures =
            new ConcurrentHashMap<>();

    public void setMessageHandler(BiConsumer<SessionID, Message> handler) {
        this.messageHandler = handler;
    }

    public void setSessionStateHandler(Consumer<Boolean> handler) {
        this.sessionStateHandler = handler;
    }

    public void setCredentials(String username, String password) {
        this.credUsername = username;
        this.credPassword = password;
    }

    /**
     * Returns a future that completes when the given session becomes logged on.
     * Safe to call before or after the logon event fires.
     */
    public CompletableFuture<Void> awaitLogon(SessionID sessionID) {
        return logonFutures.computeIfAbsent(sessionID, k -> new CompletableFuture<>());
    }

    // -------------------------------------------------------------------------
    // Application callbacks
    // -------------------------------------------------------------------------

    @Override
    public void onCreate(SessionID sessionID) {
        log.info("Session created: " + sessionID);
    }

    @Override
    public void onLogon(SessionID sessionID) {
        log.info("Logon: " + sessionID);
        logonFutures.computeIfAbsent(sessionID, k -> new CompletableFuture<>()).complete(null);
        if (sessionStateHandler != null) sessionStateHandler.accept(true);
    }

    @Override
    public void onLogout(SessionID sessionID) {
        log.info("Logout: " + sessionID);
        logonFutures.remove(sessionID);
        if (sessionStateHandler != null) sessionStateHandler.accept(false);
    }

    @Override
    public void toAdmin(Message message, SessionID sessionID) {
        logAdminMessage("SEND", message, sessionID);
        // Inject credentials into every outgoing Logon
        try {
            if ("A".equals(message.getHeader().getString(35))) {
                if (credUsername != null && !credUsername.isBlank())
                    message.setField(new Username(credUsername));
                if (credPassword != null && !credPassword.isBlank())
                    message.setField(new Password(credPassword));
            }
        } catch (FieldNotFound ignored) {}
    }

    @Override
    public void fromAdmin(Message message, SessionID sessionID)
            throws FieldNotFound, IncorrectDataFormat, IncorrectTagValue, RejectLogon {
        logAdminMessage("RECV", message, sessionID);
        dispatch(message, sessionID);
    }

    private void logAdminMessage(String direction, Message message, SessionID sessionID) {
        try {
            String msgType = message.getHeader().getString(35);
            String label = switch (msgType) {
                case "0" -> "HEARTBEAT";
                case "1" -> "TEST-REQUEST";
                case "2" -> "RESEND-REQUEST";
                case "3" -> "REJECT";
                case "4" -> "SEQUENCE-RESET";
                case "5" -> "LOGOUT";
                case "A" -> "LOGON";
                default  -> "ADMIN(" + msgType + ")";
            };
            log.info(direction + " [" + sessionID.getSenderCompID()
                    + " -> " + sessionID.getTargetCompID() + "]  " + label);
        } catch (FieldNotFound ignored) {}
    }

    @Override
    public void toApp(Message message, SessionID sessionID) throws DoNotSend {
        // Called before QFJ sends an application message — can inspect here if needed
    }

    @Override
    public void fromApp(Message message, SessionID sessionID)
            throws FieldNotFound, IncorrectDataFormat, IncorrectTagValue, UnsupportedMessageType {
        // Application messages: orders, executions, quotes, etc.
        dispatch(message, sessionID);
    }

    private void dispatch(Message message, SessionID sessionID) {
        if (messageHandler != null) {
            messageHandler.accept(sessionID, message);
        }
    }
}
