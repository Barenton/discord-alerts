package io.github.barenton.discordalerts.api;

/** Fallback embed color when neither the alert nor its route supplies a color. */
public enum AlertSeverity {
    TRACE(0x95A5A6),
    INFO(0x3498DB),
    WARN(0xF1C40F),
    ERROR(0xE74C3C);

    private final int defaultColor;

    AlertSeverity(int defaultColor) {
        this.defaultColor = defaultColor;
    }

    public int defaultColor() {
        return defaultColor;
    }
}
