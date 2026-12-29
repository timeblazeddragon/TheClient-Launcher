package theclient.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * A TheClient account: a username and a password, without a server that knows either.
 * The username is claimed on the public boards by the key of the player. The key itself lies there too, locked with the password and in a place
 * that only somebody who knows the password can work out. The password never leaves this computer.
 * Nobody watches over the boards, so a changed client could claim a name twice. Then nobody is found by that name, only by the friend code.
 */
public final class Account {
	/** So that guessing a password takes long, even for somebody with a copy of everything on the boards. */
	private static final int ROUNDS = 600_000;
	public static final int SHORT = 8, LONG = 16;
	public final String name;
	final byte[] box, open, root;
	Account(String name, byte[] box, byte[] open, byte[] root) { this.name = name; this.box = box; this.open = open; this.root = root; }

	/** What is wrong with a username, or nothing. */
	public static String wrong(String name) { return name.matches("[A-Za-z0-9_]{3," + LONG + "}") ? "" : "A username has 3 to " + LONG + " letters, numbers or _."; }
	/** What is wrong with a new password, or nothing. */
	public static String wrong(String name, String pass) {
		String p = pass.toLowerCase(Locale.ROOT), n = name.toLowerCase(Locale.ROOT);
		if (pass.length() < SHORT) return "A password has at least " + SHORT + " letters.";
		if (p.contains(n) || p.chars().distinct().count() < 4 || p.matches("(password|passwort|minecraft|theclient|12345678|qwerty|qwertz)[0-9!.]*")) return "That password is too easy to guess.";
		return "";
	}

	/** Makes a new account. This takes some seconds, and must not happen on the game thread. The message of the error is for the player. */
	public static Account create(Mail.Board b, String name, String pass, int wait) throws IOException {
		String no = wrong(name);
		if (no.isEmpty()) no = wrong(name, pass);
		if (!no.isEmpty()) throw new IOException(no);
		String at = Seal.name(name);
		for (String s : look(b, at, wait, false)) if (claimed(s, name) != null) throw new IOException("This username is taken.");
		try {
			KeyPair k = Seal.box();
			Account a = new Account(name, k.getPrivate().getEncoded(), k.getPublic().getEncoded(), root(name, pass));
			post(b, a.place(), a.vault(System.currentTimeMillis()));
			post(b, at, a.claim());
			return a;
		} catch (GeneralSecurityException e) { throw new IOException("This computer cannot make a key.", e); }
	}
	/** Fetches the key of an account that was made on any computer. */
	public static Account login(Mail.Board b, String name, String pass, int wait) throws IOException {
		String no = wrong(name);
		if (!no.isEmpty()) throw new IOException(no);
		byte[] root = root(name, pass);
		Account best = null;
		long newest = -1;
		for (String s : look(b, place(root), wait, true)) {
			String[] w = open(root, s);
			if (w == null || w.length != 4 || !w[0].equalsIgnoreCase(name)) continue;
			long time = Long.parseLong(w[3]);
			if (time <= newest) continue;
			newest = time;
			best = new Account(w[0], Seal.bytes(w[1]), Seal.bytes(w[2]), root);
		}
		if (best == null) throw new IOException("Wrong username or password.");
		if (best.box.length == 0) throw new IOException("This password was changed. Use the new one.");
		return best;
	}

	// ---------- what lies on the boards ----------

	static byte[] root(String name, String pass) {
		try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(Normalizer.normalize(pass, Normalizer.Form.NFKC).toCharArray(), ("TheClient account " + name.toLowerCase(Locale.ROOT)).getBytes(StandardCharsets.UTF_8), ROUNDS, 256)).getEncoded(); }
		catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
	}
	private static String place(byte[] root) { return Seal.place(root, "place"); }
	String place() { return place(root); }
	String claim() { return "name1." + Seal.text(open) + "." + name; }
	/** The key, locked with the password. */
	String vault(long now) { return shut(root, Wire.join(name, Seal.text(box), Seal.text(open), "" + now)); }
	/** Lies where the key was, once there is a new password. */
	String moved(long now) { return shut(root, Wire.join(name, "", "", "" + now)); }
	private static String shut(byte[] root, String s) { return "vault1." + Seal.text(Seal.lock(Seal.sub(root, "key"), s.getBytes(StandardCharsets.UTF_8))); }
	private static String[] open(byte[] root, String s) {
		if (!s.startsWith("vault1.")) return null;
		try { byte[] b = Seal.unlock(Seal.sub(root, "key"), Seal.bytes(s.substring(7))); return b == null ? null : Wire.split(new String(b, StandardCharsets.UTF_8)); }
		catch (IllegalArgumentException e) { return null; }
	}
	/** The name as its owner writes it and the key of the owner, or null when this is no claim of this name. */
	static String[] claimed(String s, String name) {
		String[] w = s.split("\\.");
		try { return w.length == 3 && w[0].equals("name1") && w[2].equalsIgnoreCase(name) && Seal.bytes(w[1]).length == Seal.KEY ? new String[] {w[2], w[1]} : null; }
		catch (IllegalArgumentException e) { return null; }
	}
	/** Everything that lies in one place. */
	private static List<String> look(Mail.Board b, String at, int wait, boolean first) throws IOException {
		Set<String> places = new LinkedHashSet<>();
		places.add(at);
		List<String> got = new CopyOnWriteArrayList<>();
		b.listen(places, (t, s) -> { if (t.equals(at) && got.size() < 200) got.add(s); });
		try {
			for (long end = System.currentTimeMillis() + 15_000; !b.ready(); Thread.sleep(50)) if (System.currentTimeMillis() > end) throw new IOException("There is no connection right now. Try again later.");
			// not every board answers equally fast
			for (long end = System.currentTimeMillis() + wait; System.currentTimeMillis() < end; Thread.sleep(50)) if (first && !got.isEmpty()) { Thread.sleep(wait / 4); break; }
		} catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Stopped."); }
		return got;
	}
	private static void post(Mail.Board b, String at, String text) throws IOException {
		BlockingQueue<String> done = new LinkedBlockingQueue<>();
		b.post(Nostr.ACCOUNT, at, text, done::add);
		try { String s = done.poll(20, TimeUnit.SECONDS); if (s == null || !s.isEmpty()) throw new IOException("The account could not be saved. Try again later."); }
		catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Stopped."); }
	}
}
