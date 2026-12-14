package io.github.barenton.discordalerts.format;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public record DiscordPayload(
    String content,
    String username,
    String avatarUrl,
    boolean allowedMentions,
    List<DiscordEmbed> embeds
) {
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();

    public DiscordPayload {
        embeds = embeds == null ? List.of() : List.copyOf(embeds);
    }

    public boolean isValid() {
        if (content != null && !content.isBlank()) {
            return true;
        }
        return embeds.stream().anyMatch(DiscordEmbed::hasVisibleContent);
    }

    public String toJson() {
        Map<String, Object> root = new LinkedHashMap<>();
        if (content != null && !content.isBlank()) {
            root.put("content", content);
        }
        if (username != null && !username.isBlank()) {
            root.put("username", username);
        }
        if (avatarUrl != null && !avatarUrl.isBlank()) {
            root.put("avatar_url", avatarUrl);
        }

        root.put("allowed_mentions", allowedMentions ? Map.of("parse", List.of("users", "roles", "everyone")) : Map.of("parse", List.of()));
        root.put("embeds", embeds.stream().map(DiscordEmbed::toMap).toList());
        return JSON.toJson(root);
    }

    public record DiscordEmbed(
        String title,
        String description,
        Integer color,
        List<DiscordField> fields,
        String footer,
        Instant timestamp
    ) {
        public DiscordEmbed {
            fields = fields == null ? List.of() : List.copyOf(fields);
            fields.forEach(field -> Objects.requireNonNull(field, "Discord embed fields cannot contain null entries."));
        }

        boolean hasVisibleContent() {
            return hasText(title) || hasText(description) || hasText(footer) || !fields.isEmpty();
        }

        private Map<String, Object> toMap() {
            Map<String, Object> embed = new LinkedHashMap<>();
            if (title != null && !title.isBlank()) {
                embed.put("title", title);
            }
            if (description != null && !description.isBlank()) {
                embed.put("description", description);
            }
            if (color != null) {
                embed.put("color", color);
            }
            if (!fields.isEmpty()) {
                embed.put("fields", fields.stream().map(DiscordField::toMap).toList());
            }
            if (footer != null && !footer.isBlank()) {
                embed.put("footer", Map.of("text", footer));
            }
            if (timestamp != null) {
                embed.put("timestamp", timestamp.toString());
            }
            return embed;
        }
    }

    public record DiscordField(String name, String value, boolean inline) {
        private Map<String, Object> toMap() {
            return Map.of(
                "name", name,
                "value", value,
                "inline", inline
            );
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
