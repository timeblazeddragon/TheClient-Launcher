package theclient.core;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The language of the public Nostr relays: small signed events that anybody may leave and pick up again.
 * The signature here only satisfies the relays. What makes a note genuine is in {@link Seal}.
 */
public final class Nostr {
	/** Notes, and the cards of players. The second kind replaces the older one of the same writer. */
	public static final int NOTE = 7368, CARD = 30078;
	/** What belongs to an account. It stays for two years after the player was last seen. */
	public static final int ACCOUNT = 30079;
	/** Something that only matters to those who listen right now. The relays pass it on and forget it. */
	public static final int WORD = 27368;
	private static final BigInteger P = new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16), N = new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16);
	private static final BigInteger[] G = {new BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16), new BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16)};
	private final BigInteger secret;
	private final byte[] open;

	public Nostr(byte[] seed) {
		secret = new BigInteger(1, sha(seed)).mod(N.subtract(BigInteger.ONE)).add(BigInteger.ONE);
		open = bytes(times(G, secret)[0]);
	}
	Nostr(BigInteger secret) { this.secret = secret; open = bytes(times(G, secret)[0]); }
	public static Nostr any() { return new Nostr(Seal.random(32)); }
	String open() { return hex(open); }

	/** An event, ready to be sent, and its name. The text must not need any escaping. */
	public String[] event(int kind, String topic, String text, long now, long until) {
		String tags = "[" + (kind == CARD || kind == ACCOUNT ? "[\"d\",\"theclient\"]," : "") + "[\"t\",\"" + topic + "\"],[\"expiration\",\"" + until / 1000 + "\"]]";
		byte[] id = sha(("[0,\"" + hex(open) + "\"," + now / 1000 + "," + kind + "," + tags + ",\"" + text + "\"]").getBytes(StandardCharsets.UTF_8));
		return new String[] {hex(id), "[\"EVENT\",{\"id\":\"" + hex(id) + "\",\"pubkey\":\"" + hex(open) + "\",\"created_at\":" + now / 1000 + ",\"kind\":" + kind + ",\"tags\":" + tags + ",\"content\":\"" + text + "\",\"sig\":\"" + hex(sign(id, Seal.random(32))) + "\"}]"};
	}
	/** Asks for everything in these places, and for what comes later. */
	public static String ask(Collection<String> topics, long since) { return "[\"REQ\",\"tc\",{\"kinds\":[" + NOTE + "," + CARD + "," + WORD + "],\"#t\":[\"" + String.join("\",\"", topics) + "\"],\"since\":" + since / 1000 + "},{\"kinds\":[" + ACCOUNT + "],\"#t\":[\"" + String.join("\",\"", topics) + "\"]}]"; }
	private static final Pattern TOPIC = Pattern.compile("\\[\\s*\"t\"\\s*,\\s*\"([-_A-Za-z0-9]{1,64})\""), TEXT = Pattern.compile("\"content\"\\s*:\\s*\"([-_.A-Za-z0-9]+)\""), OK = Pattern.compile("^\\s*\\[\\s*\"OK\"\\s*,\\s*\"([0-9a-f]{64})\"\\s*,\\s*(true|false)\\s*(?:,\\s*\"([^\"]*)\")?");
	/** The place and the text of an event, or null when the relay says something else. */
	public static String[] event(String said) {
		if (!said.trim().matches("(?s)^\\[\\s*\"EVENT\".*")) return null;
		Matcher t = TOPIC.matcher(said), c = TEXT.matcher(said);
		return t.find() && c.find() ? new String[] {t.group(1), c.group(1)} : null;
	}
	/** The name of an event, whether the relay took it, and why not. */
	public static String[] answer(String said) { Matcher m = OK.matcher(said); return m.find() ? new String[] {m.group(1), m.group(2), m.group(3) == null ? "" : m.group(3)} : null; }

	// ---------- signing, as in BIP 340 ----------

	byte[] sign(byte[] what, byte[] random) {
		BigInteger[] p = times(G, secret);
		BigInteger d = p[1].testBit(0) ? N.subtract(secret) : secret;
		byte[] t = bytes(d), a = tagged("BIP0340/aux", random);
		for (int i = 0; i < 32; i++) t[i] ^= a[i];
		BigInteger k = new BigInteger(1, tagged("BIP0340/nonce", t, open, what)).mod(N);
		BigInteger[] r = times(G, k);
		if (r[1].testBit(0)) k = N.subtract(k);
		byte[] x = bytes(r[0]);
		BigInteger e = new BigInteger(1, tagged("BIP0340/challenge", x, open, what)).mod(N);
		byte[] out = new byte[64];
		System.arraycopy(x, 0, out, 0, 32);
		System.arraycopy(bytes(k.add(e.multiply(d)).mod(N)), 0, out, 32, 32);
		return out;
	}
	private static BigInteger[] times(BigInteger[] p, BigInteger n) {
		BigInteger[] sum = null;
		for (int i = n.bitLength() - 1; i >= 0; i--) { if (sum != null) sum = plus(sum, sum); if (n.testBit(i)) sum = sum == null ? p : plus(sum, p); }
		return sum;
	}
	private static BigInteger[] plus(BigInteger[] a, BigInteger[] b) {
		if (a == null) return b;
		if (b == null) return a;
		BigInteger s;
		if (a[0].equals(b[0])) {
			if (!a[1].equals(b[1])) return null;
			s = a[0].multiply(a[0]).multiply(BigInteger.valueOf(3)).multiply(a[1].shiftLeft(1).modInverse(P)).mod(P);
		} else s = b[1].subtract(a[1]).multiply(b[0].subtract(a[0]).mod(P).modInverse(P)).mod(P);
		BigInteger x = s.multiply(s).subtract(a[0]).subtract(b[0]).mod(P);
		return new BigInteger[] {x, s.multiply(a[0].subtract(x)).subtract(a[1]).mod(P)};
	}
	private static byte[] tagged(String tag, byte[]... parts) {
		try {
			MessageDigest m = MessageDigest.getInstance("SHA-256");
			byte[] t = sha(tag.getBytes(StandardCharsets.US_ASCII));
			m.update(t); m.update(t);
			for (byte[] p : parts) m.update(p);
			return m.digest();
		} catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
	}
	private static byte[] sha(byte[] b) { try { return MessageDigest.getInstance("SHA-256").digest(b); } catch (GeneralSecurityException e) { throw new IllegalStateException(e); } }
	private static byte[] bytes(BigInteger n) {
		byte[] b = n.toByteArray(), out = new byte[32];
		int l = Math.min(32, b.length);
		System.arraycopy(b, b.length - l, out, 32 - l, l);
		return out;
	}
	static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16)); return s.toString(); }
}
