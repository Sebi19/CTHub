package org.cthub.backend.notification.params;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/**
 * Small shared helpers for turning the typed {@code *Params} records in this package into and out of
 * the {@code Map<String,String>} stored on {@link org.cthub.backend.notification.model.Notification}.
 */
final class ParamsCodec {

    /** Lists are newline-joined, at most this many entries; the full size travels in a separate count param. */
    static final int MAX_NAMES = 5;

    private ParamsCodec() {
    }

    static List<String> capNames(List<String> names) {
        if (names == null || names.isEmpty()) {
            return List.of();
        }
        return names.size() <= MAX_NAMES ? List.copyOf(names) : List.copyOf(names.subList(0, MAX_NAMES));
    }

    static String joinNames(List<String> names) {
        return String.join("\n", names);
    }

    static List<String> splitNames(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split("\n")).toList();
    }

    static int intOrZero(String value) {
        return value == null ? 0 : Integer.parseInt(value);
    }

    static LocalDate dateOrNull(String value) {
        return value == null ? null : LocalDate.parse(value);
    }

    static <E extends Enum<E>> E enumOrNull(String value, Function<String, E> parse) {
        return value == null ? null : parse.apply(value);
    }
}
