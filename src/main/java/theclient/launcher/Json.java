package theclient.launcher;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads and writes JSON without losing anything. Numbers, true, false and null stay exactly as they were. */
final class Json {
	/** A value that is written back without quotes. */
	static final class Raw {
		final String text;
		Raw(String text) { this.text = text; }
	}
	private final String s;
	private int at;
	private Json(String s) { this.s = s; }

	static Object read(String text) {
		Json j = new Json(text.startsWith("\ufeff") ? text.substring(1) : text);
		Object o = j.value();
		j.space();
		if (j.at < j.s.length()) throw j.wrong();
		return o;
	}
	private IllegalArgumentException wrong() { return new IllegalArgumentException("The file is not valid JSON at letter " + at); }
	private void space() { while (at < s.length() && Character.isWhitespace(s.charAt(at))) at++; }
	private char next() { space(); if (at >= s.length()) throw wrong(); return s.charAt(at); }
	private void take(char c) { if (next() != c) throw wrong(); at++; }

	private Object value() {
		char c = next();
		if (c == '{') {
			Map<String, Object> out = new LinkedHashMap<>();
			at++;
			if (next() == '}') { at++; return out; }
			while (true) {
				if (next() != '"') throw wrong();
				String key = string();
				take(':');
				out.put(key, value());
				if (next() == ',') { at++; continue; }
				take('}');
				return out;
			}
		}
		if (c == '[') {
			List<Object> out = new ArrayList<>();
			at++;
			if (next() == ']') { at++; return out; }
			while (true) {
				out.add(value());
				if (next() == ',') { at++; continue; }
				take(']');
				return out;
			}
		}
		if (c == '"') return string();
		int from = at;
		while (at < s.length() && "+-.0123456789abcdefghijklmnopqrstuvwxyzE".indexOf(s.charAt(at)) >= 0) at++;
		String raw = s.substring(from, at);
		if (!raw.matches("true|false|null|-?\\d+(\\.\\d+)?([eE][+-]?\\d+)?")) throw wrong();
		return new Raw(raw);
	}
	private String string() {
		StringBuilder b = new StringBuilder();
		at++;
		while (at < s.length()) {
			char c = s.charAt(at++);
			if (c == '"') return b.toString();
			if (c != '\\') { b.append(c); continue; }
			if (at >= s.length()) break;
			c = s.charAt(at++);
			switch (c) {
				case 'n': b.append('\n'); break;
				case 't': b.append('\t'); break;
				case 'r': b.append('\r'); break;
				case 'b': b.append('\b'); break;
				case 'f': b.append('\f'); break;
				case 'u':
					if (at + 4 > s.length()) throw wrong();
					try { b.append((char) Integer.parseInt(s.substring(at, at + 4), 16)); } catch (NumberFormatException e) { throw wrong(); }
					at += 4;
					break;
				default: b.append(c);
			}
		}
		throw wrong();
	}

	static String write(Object o) { StringBuilder b = new StringBuilder(); write(b, o, ""); return b.append("\n").toString(); }
	private static void write(StringBuilder b, Object o, String in) {
		if (o instanceof Map) {
			Map<?, ?> m = (Map<?, ?>) o;
			if (m.isEmpty()) { b.append("{}"); return; }
			String sep = "{\n";
			for (Map.Entry<?, ?> e : m.entrySet()) {
				b.append(sep).append(in).append("  ");
				quote(b, (String) e.getKey());
				b.append(" : ");
				write(b, e.getValue(), in + "  ");
				sep = ",\n";
			}
			b.append("\n").append(in).append("}");
		} else if (o instanceof List) {
			String sep = "[";
			for (Object v : (List<?>) o) { b.append(sep).append(" "); write(b, v, in + "  "); sep = ","; }
			b.append(((List<?>) o).isEmpty() ? "[]" : " ]");
		} else if (o instanceof Raw) b.append(((Raw) o).text);
		else quote(b, (String) o);
	}
	private static void quote(StringBuilder b, String s) {
		b.append('"');
		for (char c : s.toCharArray()) {
			if (c == '"' || c == '\\') b.append('\\').append(c);
			else if (c == '\n') b.append("\\n");
			else if (c < 32) b.append(String.format("\\u%04x", (int) c));
			else b.append(c);
		}
		b.append('"');
	}
}
