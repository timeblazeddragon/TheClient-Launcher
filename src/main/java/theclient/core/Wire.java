package theclient.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** The language of the friends server: one line per message, its parts separated by tabs. */
public final class Wire {
	public static final int VERSION = 1, TEXT = 300;
	/** The longest message with a lobby in it. */
	public static final int LOBBY = 60_000;
	private Wire() {}

	public static String join(String... parts) {
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < parts.length; i++) {
			if (i > 0) b.append('\t');
			String p = parts[i];
			for (int j = 0; j < p.length(); j++) {
				char c = p.charAt(j);
				if (c == '\\') b.append("\\\\"); else if (c == '\t') b.append("\\t"); else if (c == '\n') b.append("\\n"); else if (c == '\r') b.append("\\r"); else b.append(c);
			}
		}
		return b.toString();
	}
	public static String[] split(String line) {
		String[] p = line.split("\t", -1);
		for (int i = 0; i < p.length; i++) {
			if (p[i].indexOf('\\') < 0) continue;
			StringBuilder b = new StringBuilder();
			for (int j = 0; j < p[i].length(); j++) {
				char c = p[i].charAt(j);
				if (c != '\\' || ++j >= p[i].length()) { b.append(c); continue; }
				c = p[i].charAt(j);
				b.append(c == 't' ? '\t' : c == 'n' ? '\n' : c == 'r' ? '\r' : c);
			}
			p[i] = b.toString();
		}
		return p;
	}
	/** What somebody typed, without control characters and color signs, and not too long. */
	public static String clean(String s, int max) {
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < s.length() && b.length() < max; ) {
			int c = s.codePointAt(i);
			i += Character.charCount(c);
			int type = Character.getType(c);
			boolean bad = type == Character.CONTROL || type == Character.FORMAT || type == Character.SURROGATE || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR || c == 0xA7;
			if (bad) b.append(type == Character.FORMAT ? "" : " "); else b.appendCodePoint(c);
		}
		return b.toString().trim();
	}
	/**
	 * What a player proves to Mojang. The address of the friends server is part of it, so another server
	 * can never use the proof, and it can never be one that a Minecraft server asked for.
	 */
	public static String proof(String address, String nonce) {
		try {
			byte[] d = MessageDigest.getInstance("SHA-1").digest(("TheClient friends\n" + address + "\n" + nonce).getBytes(StandardCharsets.UTF_8));
			StringBuilder b = new StringBuilder();
			for (byte x : d) b.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16));
			return b.toString();
		} catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}
	/** The web address for what a player typed, or null. Only a server at home may go without encryption. */
	public static String address(String typed) {
		String s = typed.trim().replaceAll("/+$", "");
		String kind = "";
		int at = s.indexOf("://");
		if (at >= 0) { kind = s.substring(0, at).toLowerCase(java.util.Locale.ROOT); s = s.substring(at + 3); }
		if (!s.matches("[A-Za-z0-9.-]{1,200}(:\\d{1,5})?") || !kind.matches("(wss?|https?)?")) return null;
		s = s.toLowerCase(java.util.Locale.ROOT);
		String host = s.replaceAll(":\\d+$", "");
		boolean home = host.equals("localhost") || host.matches("127\\.\\d+\\.\\d+\\.\\d+|192\\.168\\.\\d+\\.\\d+|10\\.\\d+\\.\\d+\\.\\d+|172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+");
		boolean plain = home && !kind.equals("wss") && !kind.equals("https");
		return (plain ? "ws://" : "wss://") + s.replaceAll(plain ? ":80$" : ":443$", "");
	}
}
