package io.github.barenton.discordalerts.config;

public record RouteConfig(
    String webhook,
    String username,
    String avatarUrl,
    Integer color,
    String footer,
    Boolean allowedMentions,
    String mention,
    String title
) {
    private static final RouteConfig EMPTY = new RouteConfig(null, null, null, null, null, null, null, null);

    public static RouteConfig empty() {
        return EMPTY;
    }

    public RouteConfig merge(RouteConfig defaults) {
        RouteConfig base = defaults == null ? EMPTY : defaults;
        return new RouteConfig(
            firstNonBlank(webhook, base.webhook),
            firstNonBlank(username, base.username),
            firstNonBlank(avatarUrl, base.avatarUrl),
            color != null ? color : base.color,
            firstNonBlank(footer, base.footer),
            allowedMentions != null ? allowedMentions : base.allowedMentions,
            firstNonBlank(mention, base.mention),
            firstNonBlank(title, base.title)
        );
    }

    private static String firstNonBlank(String primary, String fallback) {
        return primary != null && !primary.isBlank() ? primary : fallback;
    }
}
