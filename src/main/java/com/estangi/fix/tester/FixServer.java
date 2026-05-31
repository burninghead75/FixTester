package com.estangi.fix.tester;

import quickfix.*;
import java.util.function.BiConsumer;
import java.util.logging.Logger;

/**
 * FIX acceptor (server) backed by QuickFIX/J.
 *
 * Session management (Logon, Logout, Heartbeat, TestRequest, ResendRequest,
 * sequence number tracking) is handled entirely by QuickFIX/J.
 *
 * Usage:
 *   SessionSettings settings = new SessionSettings(
 *       getClass().getResourceAsStream("/server.cfg"));
 *   FixServer server = new FixServer(settings);
 *   server.setMessageHandler((sessionID, msg) -> { ... });
 *   server.start();
 */
public class FixServer {

    private static final Logger log = Logger.getLogger(FixServer.class.getName());

    private final FixApplication application;
    private final Acceptor acceptor;

    public FixServer(SessionSettings settings) throws ConfigError {
        application = new FixApplication();
        MessageStoreFactory storeFactory = new MemoryStoreFactory();
        LogFactory           logFactory  = new ScreenLogFactory(settings);
        MessageFactory       msgFactory  = new DefaultMessageFactory();
        acceptor = new SocketAcceptor(application, storeFactory, settings, logFactory, msgFactory);
    }

    /**
     * Called for every message received on any session (admin + application).
     */
    public void setMessageHandler(BiConsumer<SessionID, Message> handler) {
        application.setMessageHandler(handler);
    }

    public void start() throws ConfigError {
        acceptor.start();
        log.info("FIX Server started.");
    }

    public void stop() {
        acceptor.stop();
        log.info("FIX Server stopped.");
    }

    /**
     * Send a raw text message to a specific session.
     * Use '|' as field separator; session header fields (8, 9, 10, 34, 49, 52, 56)
     * are managed by QuickFIX/J — provide them in your string or omit them.
     */
    public void send(SessionID sessionID, String rawMessage) throws SessionNotFound {
        Session.sendToTarget(buildQfjMessage(rawMessage), sessionID);
    }

    public void send(SessionID sessionID, Message msg) throws SessionNotFound {
        Session.sendToTarget(msg, sessionID);
    }

    public FixApplication getApplication() {
        return application;
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    static Message buildQfjMessage(String rawMessage) {
        FixMessage parsed = FixMessage.parse(rawMessage);
        Message msg = new Message();

        String msgType = parsed.get(FixMessage.TAG_MSG_TYPE);
        msg.getHeader().setField(new quickfix.field.MsgType(msgType != null ? msgType : "D"));

        for (java.util.Map.Entry<Integer, String> e : parsed.fields().entrySet()) {
            int tag = e.getKey();
            // Skip fields that QuickFIX/J manages at the session layer
            if (isSessionTag(tag)) continue;
            msg.setField(new quickfix.StringField(tag, e.getValue()));
        }
        return msg;
    }

    static boolean isSessionTag(int tag) {
        switch (tag) {
            case 8:   // BeginString
            case 9:   // BodyLength
            case 10:  // CheckSum
            case 34:  // MsgSeqNum
            case 35:  // MsgType (set separately in header)
            case 43:  // PossDupFlag
            case 49:  // SenderCompID
            case 50:  // SenderSubID
            case 52:  // SendingTime
            case 56:  // TargetCompID
            case 57:  // TargetSubID
            case 97:  // PossResend
            case 122: // OrigSendingTime
                return true;
            default:
                return false;
        }
    }
}
