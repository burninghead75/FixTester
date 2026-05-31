package com.estangi.fix.tester;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Represents a FIX protocol message.
 *
 * Human-readable format uses '|' as field separator (SOH substitute).
 * Example: "8=FIX.4.2|35=A|49=CLIENT1|56=SERVER|34=1|52=20240101-10:00:00.000|98=0|108=30"
 *
 * Tags 8, 9, 10 are handled specially:
 *   - Tag 8 defaults to "FIX.4.2" if not provided
 *   - Tag 9 (BodyLength) is always recalculated on toWire()
 *   - Tag 10 (CheckSum) is always recalculated on toWire()
 */
public class FixMessage {

    public static final char SOH = '\u0001';

    public static final int TAG_BEGIN_STRING = 8;
    public static final int TAG_BODY_LENGTH  = 9;
    public static final int TAG_CHECKSUM     = 10;
    public static final int TAG_MSG_TYPE     = 35;

    // Preserves insertion order for correct wire encoding
    private final LinkedHashMap<Integer, String> fields = new LinkedHashMap<>();

    public FixMessage() {}

    // -------------------------------------------------------------------------
    // Parsing
    // -------------------------------------------------------------------------

    /**
     * Parse from human-readable string.
     * Accepts '|' or actual SOH (0x01) as field delimiter.
     * Tag 9 and 10 values from the input are ignored; they are always recomputed on toWire().
     */
    public static FixMessage parse(String raw) {
        FixMessage msg = new FixMessage();
        // Normalize: replace '|' with SOH only when not already SOH
        String s = raw.indexOf(SOH) >= 0 ? raw : raw.replace('|', SOH);
        for (String part : s.split(String.valueOf(SOH), -1)) {
            if (part.isEmpty()) continue;
            int eq = part.indexOf('=');
            if (eq < 1) continue;
            try {
                int tag = Integer.parseInt(part.substring(0, eq).trim());
                String value = part.substring(eq + 1);
                msg.fields.put(tag, value);
            } catch (NumberFormatException ignored) {}
        }
        return msg;
    }

    /**
     * Parse from raw wire bytes (SOH-delimited).
     */
    public static FixMessage parseWire(byte[] data, int offset, int length) {
        return parse(new String(data, offset, length, StandardCharsets.US_ASCII));
    }

    // -------------------------------------------------------------------------
    // Field access
    // -------------------------------------------------------------------------

    public String get(int tag) {
        return fields.get(tag);
    }

    public void set(int tag, String value) {
        fields.put(tag, value);
    }

    public boolean has(int tag) {
        return fields.containsKey(tag);
    }

    public Map<Integer, String> fields() {
        return Collections.unmodifiableMap(fields);
    }

    // -------------------------------------------------------------------------
    // Wire encoding
    // -------------------------------------------------------------------------

    /**
     * Serialize to wire bytes.
     * Always recalculates BodyLength (tag 9) and CheckSum (tag 10).
     * Tag 8 is placed first regardless of insertion order.
     */
    public byte[] toWire() {
        String beginString = fields.getOrDefault(TAG_BEGIN_STRING, "FIX.4.2");

        // Build body: all tags except 8, 9, 10
        StringBuilder body = new StringBuilder();
        for (Map.Entry<Integer, String> e : fields.entrySet()) {
            int tag = e.getKey();
            if (tag == TAG_BEGIN_STRING || tag == TAG_BODY_LENGTH || tag == TAG_CHECKSUM) continue;
            body.append(tag).append('=').append(e.getValue()).append(SOH);
        }

        String header = TAG_BEGIN_STRING + "=" + beginString + SOH
                      + TAG_BODY_LENGTH  + "=" + body.length()  + SOH;

        String full = header + body;

        // Checksum over all bytes so far
        int sum = 0;
        for (byte b : full.getBytes(StandardCharsets.US_ASCII)) {
            sum += (b & 0xFF);
        }
        String checksum = TAG_CHECKSUM + "=" + String.format("%03d", sum % 256) + SOH;

        return (full + checksum).getBytes(StandardCharsets.US_ASCII);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /** Human-readable representation with '|' as separator. */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, String> e : fields.entrySet()) {
            if (sb.length() > 0) sb.append('|');
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }
}
