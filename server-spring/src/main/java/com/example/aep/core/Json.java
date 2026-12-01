package com.example.aep.core;

import java.util.*;

/** Canonical JSON (sorted keys, no whitespace, integers only) plus small map helpers. */
public final class Json {
    private Json() {}

    /** Null-tolerant, insertion-ordered map builder: m("k1", v1, "k2", v2). */
    public static Map<String, Object> m(Object... kv) {
        var out = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) out.put((String) kv[i], kv[i + 1]);
        return out;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object o) { return (Map<String, Object>) o; }

    public static long n(Map<String, Object> p, String k) { return ((Number) p.get(k)).longValue(); }

    public static String canon(Object o) {
        return switch (o) {
            case null -> "null";
            case String s -> quote(s);
            case Number n -> n.toString();
            case Boolean b -> b.toString();
            case Map<?, ?> mp -> {
                var sorted = new TreeMap<String, Object>();
                mp.forEach((k, v) -> sorted.put(String.valueOf(k), v));
                var sb = new StringBuilder("{");
                sorted.forEach((k, v) -> {
                    if (sb.length() > 1) sb.append(',');
                    sb.append(quote(k)).append(':').append(canon(v));
                });
                yield sb.append('}').toString();
            }
            case List<?> l -> {
                var sb = new StringBuilder("[");
                for (int i = 0; i < l.size(); i++) { if (i > 0) sb.append(','); sb.append(canon(l.get(i))); }
                yield sb.append(']').toString();
            }
            default -> throw new IllegalArgumentException("unsupported type " + o.getClass());
        };
    }

    /** Minimal JSON parser for the ledger. Objects become LinkedHashMap, arrays ArrayList, integers Long. No floats. */
    public static Object parse(String text) {
        var p = new Parser(text);
        Object v = p.value();
        p.ws();
        if (p.i != text.length()) throw new IllegalArgumentException("trailing characters at " + p.i);
        return v;
    }

    private static final class Parser {
        final String s; int i;
        Parser(String s) { this.s = s; }

        void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }

        char peek() { if (i >= s.length()) throw new IllegalArgumentException("unexpected end"); return s.charAt(i); }

        void expect(char c) { if (peek() != c) throw new IllegalArgumentException("expected '" + c + "' at " + i); i++; }

        Object value() {
            ws();
            char c = peek();
            if (c == '{') return object();
            if (c == '[') return array();
            if (c == '"') return string();
            if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
            if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
            if (s.startsWith("null", i)) { i += 4; return null; }
            return number();
        }

        Map<String, Object> object() {
            var out = new LinkedHashMap<String, Object>();
            expect('{'); ws();
            if (peek() == '}') { i++; return out; }
            while (true) {
                ws(); String k = string(); ws(); expect(':');
                out.put(k, value()); ws();
                if (peek() == ',') { i++; continue; }
                expect('}'); return out;
            }
        }

        List<Object> array() {
            var out = new ArrayList<Object>();
            expect('['); ws();
            if (peek() == ']') { i++; return out; }
            while (true) {
                out.add(value()); ws();
                if (peek() == ',') { i++; continue; }
                expect(']'); return out;
            }
        }

        String string() {
            expect('"');
            var sb = new StringBuilder();
            while (true) {
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c != '\\') { sb.append(c); continue; }
                char e = s.charAt(i++);
                switch (e) {
                    case '"', '\\', '/' -> sb.append(e);
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> { sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; }
                    default -> throw new IllegalArgumentException("bad escape \\" + e);
                }
            }
        }

        Long number() {
            int start = i;
            if (peek() == '-') i++;
            while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
            if (i < s.length() && ".eE".indexOf(s.charAt(i)) >= 0) throw new IllegalArgumentException("non-integer numbers are not supported");
            if (start == i) throw new IllegalArgumentException("unexpected character at " + i);
            return Long.parseLong(s.substring(start, i));
        }
    }

    static String quote(String s) {
        var sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                default -> sb.append(c < 0x20 ? String.format("\\u%04x", (int) c) : String.valueOf(c));
            }
        }
        return sb.append('"').toString();
    }
}
