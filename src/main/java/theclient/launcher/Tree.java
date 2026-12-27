package theclient.launcher;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Reads values out of JSON without a crash when something is missing. */
final class Tree {
	private Tree() {}
	static Map<String, Object> read(String text) throws IOException { try { return map(Json.read(text)); } catch (RuntimeException e) { throw new IOException("A list could not be read", e); } }
	@SuppressWarnings("unchecked") static Map<String, Object> map(Object o) { return o instanceof Map ? (Map<String, Object>) o : Map.of(); }
	@SuppressWarnings("unchecked") static List<Object> list(Object o) { return o instanceof List ? (List<Object>) o : List.of(); }
	static Map<String, Object> map(Map<String, Object> m, String key) { return map(m.get(key)); }
	static List<Object> list(Map<String, Object> m, String key) { return list(m.get(key)); }
	static String text(Map<String, Object> m, String key) { Object o = m.get(key); return o == null ? "" : o instanceof Json.Raw r ? r.text : o.toString(); }
	static long number(Map<String, Object> m, String key) { try { return Long.parseLong(text(m, key)); } catch (NumberFormatException e) { return 0; } }
}