package kiosk;

import java.util.*;
import java.util.stream.Collectors;

/** JSON responses contain only explicit public fields and integer won amounts. */
final class Json {
    static String q(String text) {
        if (text == null) return "null";
        return "\"" + text.replace("\\","\\\\").replace("\"","\\\"")
                .replaceAll("\\p{Cntrl}", " ") + "\"";
    }
    static String strings(Collection<String> values) {
        return values.stream().map(Json::q).collect(Collectors.joining(",", "[", "]"));
    }
    static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException();
    }
}
