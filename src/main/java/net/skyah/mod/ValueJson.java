package net.skyah.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.regex.Pattern;

final class ValueJson {
    private static final Pattern INT = Pattern.compile("[+-]?[0-9]+");
    private static final Pattern FLOAT = Pattern.compile(
            "[+-]?(?:[0-9]+\\.?[0-9]*(?:[eE][+-]?[0-9]+)?|\\.[0-9]+(?:[eE][+-]?[0-9]+)?)");

    private ValueJson() {
    }

    static boolean isNull(JsonElement e) {
        return e == null || e.isJsonNull();
    }

    static JsonElement get(JsonObject o, String key) {
        if (o == null) {
            return null;
        }
        JsonElement e = o.get(key);
        return isNull(e) ? null : e;
    }

    static boolean isString(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString();
    }

    static boolean isBool(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean();
    }

    static boolean isNumber(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber();
    }

    static boolean isIntegral(JsonElement e) {
        if (!isNumber(e)) {
            return false;
        }
        Number n = e.getAsJsonPrimitive().getAsNumber();
        if (n instanceof Long || n instanceof Integer || n instanceof Short || n instanceof Byte
                || n instanceof BigInteger) {
            return true;
        }
        if (n instanceof Double || n instanceof Float || n instanceof BigDecimal) {
            return false;
        }
        String s = n.toString();
        return s.indexOf('.') < 0 && s.indexOf('e') < 0 && s.indexOf('E') < 0;
    }

    static Long asInt(JsonElement e) {
        if (isNull(e) || !e.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (p.isBoolean()) {
            return null;
        }
        if (p.isNumber()) {
            if (isIntegral(p)) {
                try {
                    return p.getAsBigInteger().longValueExact();
                } catch (ArithmeticException | NumberFormatException ex) {
                }
            }
            double d = p.getAsDouble();
            return Double.isFinite(d) ? (long) d : null;
        }
        return parseIntText(p.getAsString());
    }

    static Long parseIntText(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return null;
        }
        Long plain = strictLong(text);
        if (plain != null) {
            return plain;
        }
        String cleaned = text.replace("_", "");
        plain = strictLong(cleaned);
        if (plain != null) {
            return plain;
        }
        Double d = strictDouble(cleaned);
        return d != null && Double.isFinite(d) ? (long) (double) d : null;
    }

    private static Long strictLong(String text) {
        if (!INT.matcher(text).matches()) {
            return null;
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Double strictDouble(String text) {
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        String body = lower.startsWith("+") || lower.startsWith("-") ? lower.substring(1) : lower;
        if (body.equals("inf") || body.equals("infinity")) {
            return lower.startsWith("-") ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
        }
        if (body.equals("nan")) {
            return Double.NaN;
        }
        if (!FLOAT.matcher(text).matches()) {
            return null;
        }
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static Long strictInt(JsonElement e) {
        if (isNull(e) || !e.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (p.isBoolean()) {
            return p.getAsBoolean() ? 1L : 0L;
        }
        if (p.isNumber()) {
            if (isIntegral(p)) {
                try {
                    return p.getAsBigInteger().longValueExact();
                } catch (ArithmeticException | NumberFormatException ex) {
                    return null;
                }
            }
            double d = p.getAsDouble();
            return Double.isFinite(d) && d >= -9.223372036854775808E18 && d < 9.223372036854775808E18
                    ? (long) d : null;
        }
        return strictIntText(p.getAsString());
    }

    private static Long strictIntText(String raw) {
        String text = raw.trim();
        if (text.isEmpty()) {
            return null;
        }
        int at = text.charAt(0) == '+' || text.charAt(0) == '-' ? 1 : 0;
        StringBuilder digits = new StringBuilder();
        boolean afterDigit = false;
        for (int i = at; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                digits.append(c);
                afterDigit = true;
            } else if (c == '_' && afterDigit) {
                afterDigit = false;
            } else {
                return null;
            }
        }
        if (!afterDigit) {
            return null;
        }
        try {
            BigInteger value = new BigInteger(digits.toString());
            return (text.charAt(0) == '-' ? value.negate() : value).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            return null;
        }
    }

    static String asText(JsonElement e) {
        if (isNull(e) || !e.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (p.isBoolean()) {
            return null;
        }
        if (p.isString()) {
            String text = p.getAsString().trim();
            return text.isEmpty() ? null : text;
        }
        return numberText(p);
    }

    private static String numberText(JsonPrimitive p) {
        if (isIntegral(p)) {
            return p.getAsBigInteger().toString();
        }
        double d = p.getAsDouble();
        if (!Double.isFinite(d)) {
            return null;
        }
        String text = new BigDecimal(Double.toString(d)).toPlainString();
        return text.indexOf('.') < 0 ? text + ".0" : text;
    }

    static String plainText(JsonElement e) {
        if (isNull(e)) {
            return "None";
        }
        if (e.isJsonPrimitive()) {
            JsonPrimitive p = e.getAsJsonPrimitive();
            if (p.isBoolean()) {
                return p.getAsBoolean() ? "True" : "False";
            }
            if (p.isString()) {
                return p.getAsString();
            }
            String text = numberText(p);
            return text == null ? "nan" : text;
        }
        return e.toString();
    }

    static boolean truthy(JsonElement e) {
        if (isNull(e)) {
            return false;
        }
        if (e.isJsonPrimitive()) {
            JsonPrimitive p = e.getAsJsonPrimitive();
            if (p.isBoolean()) {
                return p.getAsBoolean();
            }
            if (p.isNumber()) {
                return p.getAsDouble() != 0.0;
            }
            String text = p.getAsString().trim().toLowerCase(java.util.Locale.ROOT);
            return !(text.isEmpty() || text.equals("0") || text.equals("false") || text.equals("no")
                    || text.equals("none"));
        }
        return e.isJsonArray() ? !e.getAsJsonArray().isEmpty() : !e.getAsJsonObject().isEmpty();
    }

    static boolean present(JsonElement e) {
        if (isNull(e)) {
            return false;
        }
        if (e.isJsonPrimitive()) {
            JsonPrimitive p = e.getAsJsonPrimitive();
            if (p.isBoolean()) {
                return p.getAsBoolean();
            }
            if (p.isNumber()) {
                return p.getAsDouble() != 0.0;
            }
            return !p.getAsString().isEmpty();
        }
        return e.isJsonArray() ? !e.getAsJsonArray().isEmpty() : !e.getAsJsonObject().isEmpty();
    }

    static JsonObject asMapping(JsonElement e) {
        if (isNull(e)) {
            return null;
        }
        if (e.isJsonObject()) {
            return e.getAsJsonObject();
        }
        if (isString(e)) {
            try {
                JsonElement parsed = JsonParser.parseString(e.getAsString());
                return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
            } catch (RuntimeException ex) {
                return null;
            }
        }
        return null;
    }

    static JsonArray asList(JsonElement e) {
        if (isNull(e)) {
            return null;
        }
        if (e.isJsonArray()) {
            return e.getAsJsonArray();
        }
        if (isString(e)) {
            try {
                JsonElement parsed = JsonParser.parseString(e.getAsString());
                return parsed.isJsonArray() ? parsed.getAsJsonArray() : null;
            } catch (RuntimeException ex) {
                return null;
            }
        }
        return null;
    }

    static String stripped(JsonElement e) {
        if (!isString(e)) {
            return null;
        }
        String text = e.getAsString().trim();
        return text.isEmpty() ? null : text;
    }

    static long round(double x) {
        if (Double.isNaN(x)) {
            return 0;
        }
        double whole = x < 0 ? Math.ceil(x) : Math.floor(x);
        double rest = Math.abs(x - whole);
        long out = (long) whole;
        if (rest >= 0.5) {
            out += x < 0 ? -1 : 1;
        }
        return out;
    }
}
