package theclient.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Closes notes between two friends, so that only these two can read them and nobody else can write one.
 * Everybody has a key of their own, kept on their computer. The friend code is the fingerprint of it, so whoever has the right code can never be fooled.
 */
public final class Seal {
	private static final SecureRandom RANDOM = new SecureRandom();
	private static final int NONCE = 12;
	/** How long a public key is when it is written down. */
	static final int KEY = 44;
	private Seal() {}

	/** Without the letters that look like others. */
	private static final String LETTERS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
	/** The friend code of a key: 16 letters and numbers. */
	public static String code(byte[] open) {
		byte[] h = sha("TheClient code 1", open);
		StringBuilder s = new StringBuilder();
		for (int i = 0; i < 80; i += 5) { int n = 0; for (int j = i; j < i + 5; j++) n = n << 1 | h[j / 8] >> 7 - j % 8 & 1; s.append(LETTERS.charAt(n)); }
		return s.toString();
	}
	/** The code in what somebody typed, or null. */
	public static String typed(String s) {
		StringBuilder b = new StringBuilder();
		for (char c : s.toUpperCase(java.util.Locale.ROOT).toCharArray()) {
			if (c == ' ' || c == '-' || c == '\n' || c == '\r' || c == '\t') continue;
			c = c == 'O' ? '0' : c == 'I' || c == 'L' ? '1' : c;
			if (LETTERS.indexOf(c) < 0) return null;
			b.append(c);
		}
		return b.length() == 16 ? b.toString() : null;
	}
	public static String nice(String code) { return code.replaceAll("(.{4})(?!$)", "$1-"); }
	/** Who this is inside of Minecraft: always the same for the same code, whatever they call themselves. */
	public static String player(String code) { return UUID.nameUUIDFromBytes(("TheClient friend " + code).getBytes(StandardCharsets.UTF_8)).toString(); }
	/** What two friends share without ever sending it. */
	public static final class Pair {
		final SecretKeySpec key;
		/** Where the notes to me lie, and the ones to the friend. Nobody else can work these names out. */
		public final String mine, theirs;
		private final byte[] in, out;
		public Pair(PrivateKey box, byte[] myBox, byte[] theirBox) throws GeneralSecurityException {
			String me = code(myBox), friend = code(theirBox);
			KeyAgreement a = KeyAgreement.getInstance("X25519");
			a.init(box);
			a.doPhase(KeyFactory.getInstance("X25519").generatePublic(new X509EncodedKeySpec(theirBox)), true);
			String both = me.compareTo(friend) < 0 ? me + friend : friend + me;
			byte[] root = mac(both.getBytes(StandardCharsets.UTF_8), a.generateSecret());
			key = new SecretKeySpec(mac(root, "note".getBytes(StandardCharsets.UTF_8)), "AES");
			mine = "tc" + text(Arrays.copyOf(mac(root, ("to " + me).getBytes(StandardCharsets.UTF_8)), 18));
			theirs = "tc" + text(Arrays.copyOf(mac(root, ("to " + friend).getBytes(StandardCharsets.UTF_8)), 18));
			in = (friend + ">" + me).getBytes(StandardCharsets.UTF_8); out = (me + ">" + friend).getBytes(StandardCharsets.UTF_8);
		}
		public byte[] close(byte[] plain) {
			try {
				byte[] n = random(NONCE);
				Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
				c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, n)); c.updateAAD(out);
				byte[] b = c.doFinal(plain);
				return ByteBuffer.allocate(NONCE + b.length).put(n).put(b).array();
			} catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
		}
		/** Null when it is not from this friend. */
		public byte[] open(byte[] closed) {
			if (closed.length < NONCE + 16) return null;
			try {
				Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
				c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, closed, 0, NONCE)); c.updateAAD(in);
				return c.doFinal(closed, NONCE, closed.length - NONCE);
			} catch (GeneralSecurityException e) { return null; }
		}
	}
	public static KeyPair box() throws GeneralSecurityException { return KeyPairGenerator.getInstance("X25519").generateKeyPair(); }
	static PrivateKey box(byte[] saved) throws GeneralSecurityException { return KeyFactory.getInstance("X25519").generatePrivate(new PKCS8EncodedKeySpec(saved)); }
	/** Where the key of the player with this code lies, and where strangers may ask a player to become friends. */
	public static String shelf(String code) { return "tc" + text(Arrays.copyOf(sha("TheClient card", code.getBytes(StandardCharsets.UTF_8)), 18)); }
	public static String letterbox(byte[] open) { return "tc" + text(Arrays.copyOf(sha("TheClient letterbox", open), 18)); }
	/** A letter to somebody who does not know me yet. Only they can read who wrote it, and nobody can write one in my name. */
	static byte[] letter(PrivateKey box, byte[] mine, byte[] theirs, byte[] plain) throws GeneralSecurityException {
		KeyPair once = box();
		byte[] from = once.getPublic().getEncoded(), in = new Pair(box, mine, theirs).close(plain);
		byte[] out = new Pair(once.getPrivate(), from, theirs).close(ByteBuffer.allocate(KEY + in.length).put(mine).put(in).array());
		return ByteBuffer.allocate(KEY + out.length).put(from).put(out).array();
	}
	/** The key of the writer, and what they wrote. Null when it is not genuine. */
	static byte[][] letter(PrivateKey box, byte[] mine, byte[] closed) {
		if (closed.length < 2 * KEY) return null;
		try {
			byte[] in = new Pair(box, mine, Arrays.copyOf(closed, KEY)).open(Arrays.copyOfRange(closed, KEY, closed.length));
			if (in == null || in.length < KEY) return null;
			byte[] from = Arrays.copyOf(in, KEY), plain = new Pair(box, mine, from).open(Arrays.copyOfRange(in, KEY, in.length));
			return plain == null ? null : new byte[][] {from, plain};
		} catch (GeneralSecurityException e) { return null; }
	}
	/** Where the owner of a username says so. */
	static String name(String name) { return "tc" + text(Arrays.copyOf(sha("TheClient name", name.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.UTF_8)), 18)); }
	/** A place, and a key, that only somebody with this secret can work out. */
	static String place(byte[] secret, String what) { return "tc" + text(Arrays.copyOf(sub(secret, what), 18)); }
	static byte[] sub(byte[] secret, String what) { try { return mac(secret, ("TheClient " + what).getBytes(StandardCharsets.UTF_8)); } catch (GeneralSecurityException e) { throw new IllegalStateException(e); } }
	static byte[] lock(byte[] key, byte[] plain) {
		try {
			byte[] n = random(NONCE);
			Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, n));
			byte[] b = c.doFinal(plain);
			return ByteBuffer.allocate(NONCE + b.length).put(n).put(b).array();
		} catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
	}
	/** Null when the key is wrong. */
	static byte[] unlock(byte[] key, byte[] closed) {
		if (closed.length < NONCE + 16) return null;
		try { Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, closed, 0, NONCE)); return c.doFinal(closed, NONCE, closed.length - NONCE); }
		catch (GeneralSecurityException e) { return null; }
	}
	private static byte[] sha(String what, byte[] b) {
		try { MessageDigest m = MessageDigest.getInstance("SHA-256"); m.update((what + "\n").getBytes(StandardCharsets.UTF_8)); return m.digest(b); }
		catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
	}
	/** A word nobody can guess. */
	public static String secret() { return text(random(24)); }
	static byte[] random(int n) { byte[] b = new byte[n]; RANDOM.nextBytes(b); return b; }
	private static byte[] mac(byte[] key, byte[] what) throws GeneralSecurityException { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(key, "HmacSHA256")); return m.doFinal(what); }
	static String text(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
	static byte[] bytes(String s) { return Base64.getUrlDecoder().decode(s); }
	static byte[] small(String s) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (GZIPOutputStream z = new GZIPOutputStream(out)) { z.write(s.getBytes(StandardCharsets.UTF_8)); } catch (IOException e) { throw new IllegalStateException(e); }
		return out.toByteArray();
	}
	/** Null when it is broken or far too long. */
	static String large(byte[] b, int max) {
		try (GZIPInputStream z = new GZIPInputStream(new ByteArrayInputStream(b))) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] part = new byte[8192];
			for (int n; (n = z.read(part)) > 0; ) { out.write(part, 0, n); if (out.size() > max) return null; }
			return new String(out.toByteArray(), StandardCharsets.UTF_8);
		} catch (IOException e) { return null; }
	}
}
