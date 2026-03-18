package io.github.barenton.discordalerts.util;

import java.lang.reflect.Array;
import java.util.Iterator;
import java.util.Map;

public final class JsonUtil {
    private JsonUtil() {
    }

    public static String toJson(Object value) {
        StringBuilder builder = new StringBuilder();
        appendValue(builder, value);
        return builder.toString();
    }

    private static void appendValue(StringBuilder builder, Object value) {
        if (value == null) {
            builder.append("null");
            return;
        }

        if (value instanceof String string) {
            appendString(builder, string);
            return;
        }

        if (value instanceof Number || value instanceof Boolean) {
            builder.append(value);
            return;
        }

        if (value instanceof Map<?, ?> map) {
            appendMap(builder, map);
            return;
        }

        if (value instanceof Iterable<?> iterable) {
            appendIterable(builder, iterable.iterator());
            return;
        }

        if (value.getClass().isArray()) {
            builder.append('[');
            int length = Array.getLength(value);
            for (int index = 0; index < length; index++) {
                if (index > 0) {
                    builder.append(',');
                }
                appendValue(builder, Array.get(value, index));
            }
            builder.append(']');
            return;
        }

        throw new IllegalArgumentException("Unsupported JSON value type: " + value.getClass().getName());
    }

    private static void appendMap(StringBuilder builder, Map<?, ?> map) {
        builder.append('{');
        boolean first = true;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!first) {
                builder.append(',');
            }
            first = false;
            appendString(builder, String.valueOf(entry.getKey()));
            builder.append(':');
            appendValue(builder, entry.getValue());
        }
        builder.append('}');
    }

    private static void appendIterable(StringBuilder builder, Iterator<?> iterator) {
        builder.append('[');
        boolean first = true;
        while (iterator.hasNext()) {
            if (!first) {
                builder.append(',');
            }
            first = false;
            appendValue(builder, iterator.next());
        }
        builder.append(']');
    }

    private static void appendString(StringBuilder builder, String value) {
        builder.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '\\' -> builder.append("\\\\");
                case '"' -> builder.append("\\\"");
                case '\b' -> builder.append("\\b");
                case '\f' -> builder.append("\\f");
                case '\n' -> builder.append("\\n");
                case '\r' -> builder.append("\\r");
                case '\t' -> builder.append("\\t");
                default -> {
                    if (character < 0x20) {
                        builder.append(String.format("\\u%04x", (int) character));
                    } else {
                        builder.append(character);
                    }
                }
            }
        }
        builder.append('"');
    }
}
