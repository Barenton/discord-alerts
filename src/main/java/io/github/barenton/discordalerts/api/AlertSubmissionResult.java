package io.github.barenton.discordalerts.api;

/** Queue admission only. ACCEPTED does not guarantee delivery. */
public enum AlertSubmissionResult {
    ACCEPTED,
    DISABLED,
    NO_ROUTE,
    QUEUE_FULL,
    SHUTTING_DOWN,
    /** A legacy service accepted the call but cannot report queue admission. */
    UNCONFIRMED
}
