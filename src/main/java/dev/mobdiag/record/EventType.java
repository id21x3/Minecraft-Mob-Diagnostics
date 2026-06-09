package dev.mobdiag.record;

/**
 * Wire identifiers for the records written to {@code events.jsonl}. The lower-case
 * {@link #wire} string is what appears in the JSONL "type" field and what the
 * offline analyzer keys on.
 */
public enum EventType {
    SESSION_START("session_start"),
    SESSION_STOP("session_stop"),
    ARRIVAL("arrival"),
    REMOVAL("removal"),
    REGION_ENTER("region_enter"),
    REGION_EXIT("region_exit"),
    AGGREGATE("aggregate"),
    NOTE("note");

    private final String wire;

    EventType(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }
}
