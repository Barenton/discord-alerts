package io.github.barenton.discordalerts.api;

/** Thread-safe submission interface. Delivery can fail after admission. */
public interface DiscordAlertsService {
    /** Submits without waiting for delivery. Rejected alerts are ignored. */
    void send(Alert alert);

    /** Reports immediate admission. Legacy implementations return UNCONFIRMED. */
    default AlertSubmissionResult trySend(Alert alert) {
        send(alert);
        return AlertSubmissionResult.UNCONFIRMED;
    }

    /** Whether at least one destination is enabled. Individual routes may still be absent. */
    boolean isEnabled();
}
