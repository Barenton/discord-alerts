package io.github.barenton.discordalerts.format;

import io.github.barenton.discordalerts.api.Alert;
import io.github.barenton.discordalerts.api.AlertField;
import io.github.barenton.discordalerts.config.DiscordAlertsConfig;
import io.github.barenton.discordalerts.config.RouteConfig;
import io.github.barenton.discordalerts.dispatch.RouteResolution;
import java.util.ArrayList;
import java.util.List;

public final class DiscordEmbedFormatter {
    private static final int MAX_TITLE_LENGTH = 256;
    private static final int MAX_DESCRIPTION_LENGTH = 4_096;
    private static final int MAX_FIELD_NAME_LENGTH = 256;
    private static final int MAX_FIELD_VALUE_LENGTH = 1_024;
    private static final int MAX_FIELD_COUNT = 25;
    private static final int MAX_FOOTER_LENGTH = 2_048;
    private static final int MAX_CONTENT_LENGTH = 2_000;
    private static final int MAX_USERNAME_LENGTH = 80;
    private static final int MAX_EMBED_TOTAL_LENGTH = 6_000;
    private static final String ZERO_WIDTH_SPACE = "\u200B";
    private static final String ACTOR_FIELD_NAME = "Actor";
    private static final String SUBJECT_FIELD_NAME = "Subject";

    public DiscordPayload format(Alert alert, RouteResolution resolution, DiscordAlertsConfig config) {
        RouteConfig route = resolution.route();
        boolean allowedMentions = Boolean.TRUE.equals(route.allowedMentions());
        int remainingEmbedCharacters = MAX_EMBED_TOTAL_LENGTH;

        String title = truncate(
            sanitize(firstNonBlank(alert.title(), route.title(), "Alert: " + alert.namespace()), allowedMentions),
            Math.min(MAX_TITLE_LENGTH, remainingEmbedCharacters)
        );
        remainingEmbedCharacters -= length(title);

        String description = truncate(
            sanitize(firstNonBlank(alert.message(), "Alert namespace: `" + alert.namespace() + "`"), allowedMentions),
            Math.min(MAX_DESCRIPTION_LENGTH, remainingEmbedCharacters)
        );
        remainingEmbedCharacters -= length(description);

        String content = truncate(firstNonBlank(route.mention(), null), MAX_CONTENT_LENGTH);
        String footer = buildFooter(alert, route, config, allowedMentions, remainingEmbedCharacters);
        remainingEmbedCharacters -= length(footer);
        Integer color = alert.colorOverride() != null ? alert.colorOverride() : route.color() != null ? route.color() : alert.severity().defaultColor();

        List<DiscordPayload.DiscordField> fields = buildFields(alert, allowedMentions, remainingEmbedCharacters);
        DiscordPayload.DiscordEmbed embed = new DiscordPayload.DiscordEmbed(title, description, color, fields, footer, alert.timestamp());

        return new DiscordPayload(
            content,
            truncate(firstNonBlank(route.username(), resolution.webhook() == null ? null : resolution.webhook().username()), MAX_USERNAME_LENGTH),
            firstNonBlank(route.avatarUrl(), resolution.webhook() == null ? null : resolution.webhook().avatarUrl()),
            allowedMentions,
            List.of(embed)
        );
    }

    private List<DiscordPayload.DiscordField> buildFields(Alert alert, boolean allowedMentions, int remainingEmbedCharacters) {
        List<DiscordPayload.DiscordField> fields = new ArrayList<>();
        remainingEmbedCharacters = addField(fields, ACTOR_FIELD_NAME, alert.actor(), allowedMentions, true, remainingEmbedCharacters);
        remainingEmbedCharacters = addField(fields, SUBJECT_FIELD_NAME, alert.subject(), allowedMentions, true, remainingEmbedCharacters);

        for (AlertField field : alert.fields()) {
            if (fields.size() >= MAX_FIELD_COUNT || remainingEmbedCharacters <= 0) {
                break;
            }
            remainingEmbedCharacters = addField(fields, field.name(), field.value(), allowedMentions, false, remainingEmbedCharacters);
        }

        return List.copyOf(fields);
    }

    private int addField(
        List<DiscordPayload.DiscordField> fields,
        String name,
        String value,
        boolean allowedMentions,
        boolean inline,
        int remainingEmbedCharacters
    ) {
        if (name == null || name.isBlank() || value == null || value.isBlank() || fields.size() >= MAX_FIELD_COUNT || remainingEmbedCharacters <= 0) {
            return remainingEmbedCharacters;
        }

        String sanitizedName = truncate(sanitize(name, allowedMentions), Math.min(MAX_FIELD_NAME_LENGTH, remainingEmbedCharacters));
        remainingEmbedCharacters -= length(sanitizedName);
        if (remainingEmbedCharacters <= 0) {
            return 0;
        }

        String sanitizedValue = truncate(sanitize(value, allowedMentions), Math.min(MAX_FIELD_VALUE_LENGTH, remainingEmbedCharacters));
        remainingEmbedCharacters -= length(sanitizedValue);
        if (sanitizedName == null || sanitizedName.isBlank() || sanitizedValue == null || sanitizedValue.isBlank()) {
            return remainingEmbedCharacters;
        }

        fields.add(
            new DiscordPayload.DiscordField(
                sanitizedName,
                sanitizedValue,
                inline
            )
        );
        return remainingEmbedCharacters;
    }

    private String buildFooter(Alert alert, RouteConfig route, DiscordAlertsConfig config, boolean allowedMentions, int remainingEmbedCharacters) {
        String footer = firstNonBlank(alert.footer(), route.footer(), DiscordAlertsConfig.DEFAULT_FOOTER);
        if (!config.serverName().isBlank()) {
            footer = config.serverName() + " | " + footer;
        }
        return truncate(sanitize(footer, allowedMentions), Math.min(MAX_FOOTER_LENGTH, remainingEmbedCharacters));
    }

    private String sanitize(String value, boolean allowedMentions) {
        if (value == null || allowedMentions) {
            return value;
        }
        return value.replace("@", "@" + ZERO_WIDTH_SPACE);
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        if (maxLength <= 0) {
            return null;
        }
        int end = maxLength <= 3 ? maxLength : maxLength - 3;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + (maxLength <= 3 ? "" : "...");
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }
}
