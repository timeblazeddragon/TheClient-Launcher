package theclient.core;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Notes between friends without a server of our own. Public boards on the internet (Nostr relays) keep them for some days.
 * They only see sealed letters in places with random names. While two friends are connected directly, everything goes that way instead.
 * All methods belong to one thread, the one that {@link Home#run} uses.
 */
public final class Mail {
	/** Who uses the notes. */
	public interface Home {
		void run(Runnable r);
		/** Words of a friend. Nobody else can have sent them. */
		void said(String friend, String[] words);
		/** Something the player should know. */
		void trouble(String what);
		/** Somebody was added, removed or has a new name. */
		void changed();
	}
	/** How far a friendship is. */
	public enum Is { ASKS, ASKED, FRIEND, OVER }
	/** One message, sent or received. */
	public static final class Line {
		public final String id, text; public final long time; public final boolean mine;
		Line(String id, long time, boolean mine, String text) { this.id = id; this.time = time; this.mine = mine; this.text = text; }
	}
	/** A public place where sealed notes can lie for some days. */
	public interface Board {
		boolean ready();
		/** Leaves something of one of the kinds of {@link Nostr}, and says afterwards what went wrong, or nothing. */
		void post(int kind, String topic, String text, java.util.function.Consumer<String> done);
		/** From now on only these places matter. What already lies there is told too. */
		void listen(Set<String> topics, java.util.function.BiConsumer<String, String> heard);
		void close();
	}
	private static final long HOUR = 3_600_000, FRESH = 60_000;
	/** How long a note should lie on the board, and when it is put there again. */
	public static final long STAY = 7 * 24 * HOUR;
	private static final long KEPT = 6 * 24 * HOUR;
	/** Nobody writes this much. It only keeps a mistake from filling a place that belongs to everybody. */
	private static final int DAY = 5000;
	private static final int PIECE = 20_000, PIECES = 4, MOST = 80_000, KEEP = 60, WAITING = 100, MANY = 200;

	private final Home home;
	private final Board board;
	private final Path file;
	private PrivateKey box;
	private byte[] open;
	private String name = "", face = "";
	private long told;
	private boolean dirty, over;

	private static final class Friend {
		final String id, code;
		/** When the friendship began, and when the question of a stranger arrived. */
		long since, came = System.currentTimeMillis();
		String name = "", face = ""; Is is; byte[] key; Seal.Pair pair;
		/** When this player was asked to become a friend. */
		long asked;
		Friend(String code) { this.code = code; id = Seal.player(code); }
		final List<Line> lines = new ArrayList<>();
		/** Messages that the friend has not confirmed yet, and when each was sent last. */
		final Map<String, Long> waiting = new LinkedHashMap<>();
		/** Words for the next note, and until when each is good. */
		final List<String> next = new ArrayList<>(); final List<Long> until = new ArrayList<>();
		final Set<String> got = new TreeSet<>();
		long gotAt, last; int unread; Wire2 wire;
	}
	private final Map<String, Friend> all = new LinkedHashMap<>();
	private final Map<String, Long> seen = new HashMap<>();
	private final Map<String, byte[][]> parts = new LinkedHashMap<>();
	private long day; private int count;

	public Mail(Home home, Board board, Path file) throws IOException, GeneralSecurityException {
		this.home = home; this.board = board; this.file = file;
		if (Files.exists(file)) load();
		if (box == null) { KeyPair k = Seal.box(); box = k.getPrivate(); open = k.getPublic().getEncoded(); dirty = true; write(); }
	}
	private long now() { return System.currentTimeMillis(); }

	// ---------- the account ----------

	/** The account of the player on this computer, or null. */
	private Account account;
	/** When the account was last shown on the boards, and which list of friends is known. */
	private long shown, roster, rosterHold;
	private boolean rosterNew;
	public String account() { return account == null ? "" : account.name; }
	/** Whether this file belongs to an account. */
	public static boolean has(Path file) { try { return Files.exists(file) && Files.readAllLines(file, StandardCharsets.UTF_8).stream().anyMatch(s -> s.startsWith("account\t")); } catch (IOException | java.io.UncheckedIOException e) { return false; } }
	/** Begins a new file for this account. */
	public static void start(Path file, Account a) throws IOException {
		Files.createDirectories(file.toAbsolutePath().getParent());
		Files.write(file, Arrays.asList(Wire.join("key", Seal.text(a.box), Seal.text(a.open)), Wire.join("account", a.name, Seal.text(a.root), "" + System.currentTimeMillis())), StandardCharsets.UTF_8);
		own(file);
	}
	/** On a computer with several people, only the owner may read the key. Windows does this by itself. */
	private static void own(Path file) throws IOException { try { Files.setPosixFilePermissions(file, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")); } catch (UnsupportedOperationException e) { /* Windows */ } }
	/** Sets another password. Being logged in here is enough for that. Says what went wrong, or nothing. */
	public void password(String pass, java.util.function.Consumer<String> done) {
		Account old = account;
		if (old == null) { done.accept("You are not logged in."); return; }
		String no = Account.wrong(old.name, pass);
		if (!no.isEmpty()) { done.accept(no); return; }
		Thread t = new Thread(() -> {
			Account a = new Account(old.name, old.box, old.open, Account.root(old.name, pass));
			if (Arrays.equals(a.root, old.root)) { home.run(() -> done.accept("That is the password you have already.")); return; }
			// the old one only stops working when the new one is safe
			board.post(Nostr.ACCOUNT, a.place(), a.vault(now()), why -> home.run(() -> {
				if (over) return;
				if (!why.isEmpty()) { done.accept("That did not work. Your old password is still the right one."); return; }
				account = a; dirty = true; write();
				gone.add(old); done.accept(""); tick();
			}));
		}, "TheClient password");
		t.setDaemon(true); t.start();
	}
	/** Old passwords that the boards still have to hear about. */
	private final List<Account> gone = new ArrayList<>();
	private void account(long now) {
		if (account == null || !board.ready()) return;
		for (Iterator<Account> i = gone.iterator(); i.hasNext(); ) { Account a = i.next(); i.remove(); board.post(Nostr.ACCOUNT, a.place(), a.moved(now), why -> home.run(() -> { if (!why.isEmpty()) { gone.add(a); dirty = true; } })); dirty = true; }
		if (now > shown + 30 * 24 * HOUR) {
			shown = now; dirty = true;
			java.util.function.Consumer<String> done = why -> home.run(() -> { if (!why.isEmpty()) shown = now() - 30 * 24 * HOUR + 60_000; });
			board.post(Nostr.ACCOUNT, account.place(), account.vault(now), done);
			board.post(Nostr.ACCOUNT, Seal.name(account.name), account.claim(), done);
		}
		if (rosterNew && now > rosterHold) {
			rosterNew = false; roster = now; rosterHold = now + 5000; dirty = true;
			StringBuilder s = new StringBuilder("" + now);
			for (Friend f : all.values()) if (f.is == Is.FRIEND && f.key != null) s.append("\n").append(Wire.join(f.code, f.name, f.face, "" + f.since, Seal.text(f.key)));
			board.post(Nostr.ACCOUNT, Seal.place(account.box, "friends"), "list1." + Seal.text(Seal.lock(Seal.sub(account.box, "friends key"), Seal.small(s.toString()))), why -> home.run(() -> { if (!why.isEmpty()) { rosterNew = true; rosterHold = now() + 30_000; } }));
		}
	}
	/** The list of friends as another computer of this player has left it. */
	private void roster(String text) {
		byte[] b = Seal.unlock(Seal.sub(account.box, "friends key"), Seal.bytes(text));
		String s = b == null ? null : Seal.large(b, MOST);
		if (s == null) return;
		String[] rows = s.split("\n");
		long time = Long.parseLong(rows[0]);
		if (time <= roster) return;
		boolean first = roster == 0, more = false;
		Set<String> there = new HashSet<>();
		for (int i = 1; i < rows.length; i++) {
			String[] w = Wire.split(rows[i]);
			if (w.length != 5) continue;
			byte[] key = Seal.bytes(w[4]);
			if (key.length != Seal.KEY || !Seal.code(key).equals(w[0])) continue;
			Friend f = all.get(Seal.player(w[0]));
			there.add(Seal.player(w[0]));
			if (f != null && f.is == Is.FRIEND) continue;
			f = new Friend(w[0]); f.name = proper(w[1]); f.face = w[2]; f.since = Long.parseLong(w[3]); f.key = key; f.is = Is.FRIEND; pair(f);
			all.put(f.id, f);
		}
		// the first time nobody is taken away, because the list here may only be younger
		for (Friend f : new ArrayList<>(all.values())) if (f.is == Is.FRIEND && !there.contains(f.id)) { if (first) more = true; else if (f.since < time) { if (f.wire != null) f.wire.close(); all.remove(f.id); } }
		roster = time; if (more) rosterNew = true;
		now(true);
	}

	// ---------- usernames ----------

	/** Who says that a name is theirs, by place: the key, and the name as they write it. */
	private final Map<String, Map<String, String>> claims = new HashMap<>();
	/** Names the player has typed, and since when they are looked for. */
	private final Map<String, Long> looking = new LinkedHashMap<>();
	/** Whether the name of this player really belongs to them, and to nobody else. */
	public boolean sure(String id) {
		Friend f = all.get(id);
		if (f == null || f.name.isEmpty() || f.key == null) return false;
		Map<String, String> c = claims.get(Seal.name(f.name));
		return c != null && c.size() == 1 && c.containsKey(Seal.text(f.key));
	}
	/** Whether there was time enough to find out about the name. */
	public boolean known(String id) { Friend f = all.get(id); return f == null || sure(id) || now() - f.came > 6000; }
	private void names(long now) {
		for (Map.Entry<String, Long> e : new ArrayList<>(looking.entrySet())) {
			if (!board.ready()) { e.setValue(now); looking.put(e.getKey(), now); continue; }
			Map<String, String> c = claims.getOrDefault(Seal.name(e.getKey()), new HashMap<>());
			long age = now - e.getValue();
			if (age < 3000 || c.isEmpty() && age < 9000) continue;
			looking.remove(e.getKey());
			// a friend code that was typed without its dashes
			if (c.isEmpty() && Seal.typed(e.getKey()) != null) { String no = add(Seal.nice(Seal.typed(e.getKey()))); home.trouble(no.isEmpty() ? "Asked. You are friends as soon as they say yes." : no); continue; }
			if (c.isEmpty()) { home.trouble("There is no player called " + e.getKey() + "."); continue; }
			if (c.size() > 1) { home.trouble("More than one player calls themselves " + e.getKey() + ". Use the friend code."); continue; }
			String key = c.keySet().iterator().next(), no = add(Seal.nice(Seal.code(Seal.bytes(key))));
			Friend f = all.get(Seal.player(Seal.code(Seal.bytes(key))));
			if (no.isEmpty() && f != null && f.name.isEmpty()) { f.name = c.get(key); home.changed(); }
			home.trouble(no.isEmpty() ? "Asked. You are friends as soon as they say yes." : no);
		}
	}

	// ---------- who is there ----------

	public String code() { return Seal.code(open); }
	/** The name of the player, and the account whose face others see, or nothing. */
	public void me(String name, String face) { this.name = name; this.face = face; }
	public List<String> people(Is is) { List<String> out = new ArrayList<>(); for (Friend f : all.values()) if (f.is == is) out.add(f.id); return out; }
	public boolean friend(String id) { Friend f = all.get(id); return f != null && f.is == Is.FRIEND; }
	public String name(String id) { Friend f = all.get(id); return f == null ? "" : f.name.isEmpty() ? Seal.nice(f.code) : f.name; }
	public String face(String id) { Friend f = all.get(id); return f == null || f.face.isEmpty() ? id : f.face; }
	/** Whether this friend is connected directly right now. */
	public boolean wired(String id) { Friend f = all.get(id); return f != null && f.wire != null; }
	/** Whether this is looked up as a username. Names can be as long as a friend code, but codes are written with dashes. */
	public static boolean named(String typed) { return Account.wrong(typed.trim()).isEmpty(); }
	/** Asks the player with this code to become a friend. Returns what is wrong, or nothing. */
	public String add(String typed) {
		String code = Seal.typed(typed);
		if (account != null && named(typed)) {
			if (typed.trim().equalsIgnoreCase(account.name)) return "That is you.";
			looking.put(typed.trim(), now()); tick();
			return "";
		}
		if (code == null && account != null) return "That is not a username or a friend code.";
		if (code == null) return "That is not a friend code. It looks like " + Seal.nice("7K3M9QTX2BWA4RCN") + ".";
		if (code.equals(code())) return "That is your own code. Send it to a friend.";
		Friend f = all.get(Seal.player(code));
		if (f != null && f.is == Is.FRIEND) return "You are friends already.";
		if (f != null && f.is == Is.ASKS) { answer(f.id, true); return ""; }
		if (all.size() >= MANY) return "Your friends list is full.";
		if (f == null || f.is == Is.OVER) all.put(Seal.player(code), f = new Friend(code));
		f.is = Is.ASKED; f.asked = 0;
		now(true);
		return "";
	}
	public void answer(String id, boolean yes) {
		Friend f = all.get(id);
		if (f == null || f.is != Is.ASKS) return;
		if (yes) { begin(f); put(f, Wire.join("yes", name, face), Long.MAX_VALUE); } else end(f, "no");
		now(true);
	}
	/** Ends a friendship, or takes back the question. */
	public void remove(String id) { Friend f = all.get(id); if (f == null || f.is == Is.OVER) return; end(f, "gone"); now(true); }
	private void begin(Friend f) { f.is = Is.FRIEND; f.since = now(); rosterNew = true; }
	private void end(Friend f, String word) {
		if (f.is == Is.FRIEND) rosterNew = true;
		f.is = Is.OVER; f.lines.clear(); f.waiting.clear(); f.next.clear(); f.until.clear(); f.got.clear(); f.unread = 0;
		if (f.pair == null) all.remove(f.id); else put(f, word, Long.MAX_VALUE);
	}
	private void now(boolean roster) { dirty = true; if (roster) home.changed(); tick(); }
	private void pair(Friend f) {
		f.pair = null;
		if (f.key != null) try { f.pair = new Seal.Pair(box, open, f.key); } catch (GeneralSecurityException e) { f.key = null; }
	}
	// ---------- messages ----------

	public List<Line> lines(String id) { Friend f = all.get(id); return f == null ? new ArrayList<>() : f.lines; }
	/** How many messages this friend has not confirmed yet. */
	public int waiting(String id) { Friend f = all.get(id); return f == null ? 0 : f.waiting.size(); }
	public int unread(String id) { Friend f = all.get(id); return f == null ? 0 : f.unread; }
	public void read(String id) { Friend f = all.get(id); if (f != null && f.unread != 0) { f.unread = 0; dirty = true; } }
	/** Writes to a friend. The message is kept until they have confirmed it. Null when too many are waiting. */
	public Line write(String id, String text) {
		Friend f = all.get(id);
		if (f == null || f.is != Is.FRIEND || f.waiting.size() >= WAITING) return null;
		Line l = new Line(Seal.text(Seal.random(9)), now(), true, text);
		keep(f, l);
		f.waiting.put(l.id, 0L);
		tick();
		return l;
	}
	private void keep(Friend f, Line l) { f.lines.add(l); if (f.lines.size() > KEEP + WAITING) f.lines.remove(0); dirty = true; }
	/** Says something that only matters now. */
	public void say(String id, String... words) { Friend f = all.get(id); if (f == null || f.is != Is.FRIEND) return; put(f, Wire.join(words), now() + FRESH / 3); tick(); }
	/** Says the same to all friends. */
	public void tell(String... words) { for (Friend f : all.values()) if (f.is == Is.FRIEND) put(f, Wire.join(words), now() + FRESH / 3); tick(); }
	private static void put(Friend f, String line, long until) { f.next.add(line); f.until.add(until); }

	/** Once a second, and whenever there is something new to say. */
	public void tick() {
		if (over) return;
		long now = now();
		card(now); account(now); names(now);
		for (Friend f : new ArrayList<>(all.values())) {
			for (Iterator<Long> u = f.until.iterator(); u.hasNext(); ) if (u.next() < now) { u.remove(); f.next.remove(0); }
			if (f.pair == null) continue;
			if (f.is == Is.ASKED && now - f.asked > KEPT && board.ready()) ask(f, now);
			for (Line l : f.lines) {
				Long sent = l.mine ? f.waiting.get(l.id) : null;
				// a note goes out again before the board forgets it
				if (sent == null || sent != 0 && now - sent < KEPT) continue;
				f.waiting.put(l.id, now); dirty = true;
				put(f, Wire.join("msg", l.id, "" + l.time, l.text), Long.MAX_VALUE);
			}
			boolean ack = !f.got.isEmpty() && (!f.next.isEmpty() || f.wire != null || now - f.gotAt > 3000);
			// quick words are collected into one note
			if (f.next.isEmpty() && !ack || f.wire == null && now - f.last < 400) continue;
			if (f.wire == null && !board.ready()) continue;
			if (ack) { put(f, Wire.join("ack", String.join(" ", f.got)), Long.MAX_VALUE); f.got.clear(); }
			flush(f, now);
			if (f.is == Is.OVER) { if (f.wire != null) f.wire.close(); all.remove(f.id); dirty = true; }
		}
		seen.values().removeIf(t -> t < now - 8 * 24 * HOUR);
		while (parts.size() > 40) parts.remove(parts.keySet().iterator().next());
		listen();
		save();
	}
	private void ask(Friend f, long now) {
		if (!enough(1, now)) return;
		f.asked = now; dirty = true;
		byte[] b = Seal.small(Wire.join("ask", name, face));
		try { post(Nostr.NOTE, Seal.letterbox(f.key), "2." + Seal.text(Seal.letter(box, open, f.key, piece(Seal.random(8), now, 0, 1, b, 0, b.length))), f, new ArrayList<>()); }
		catch (GeneralSecurityException e) { f.key = null; f.pair = null; }
	}
	private void flush(Friend f, long now) {
		int kind = f.until.contains(Long.MAX_VALUE) ? Nostr.NOTE : Nostr.WORD;
		String text = String.join("\n", f.next);
		List<String> words = new ArrayList<>(f.next);
		f.next.clear(); f.until.clear(); f.last = now;
		byte[] small = Seal.small(text), id = Seal.random(8);
		if (f.wire != null) { f.wire.out.add(f.pair.close(piece(id, now, 0, 1, small, 0, small.length))); return; }
		int n = (small.length + PIECE - 1) / PIECE;
		if (n > PIECES) { home.trouble("That is too much for a note."); return; }
		if (!enough(n, now)) { home.trouble("Too many notes today. They go out tomorrow."); again(f, words); f.last = now + HOUR; return; }
		for (int i = 0; i < n; i++) {
			byte[] b = f.pair.close(piece(id, now, i, n, small, i * PIECE, Math.min(PIECE, small.length - i * PIECE)));
			post(kind, f.pair.theirs, "1." + Seal.text(b), f, words);
		}
	}
	private boolean enough(int n, long now) {
		if (now / (24 * HOUR) != day) { day = now / (24 * HOUR); count = 0; }
		if (count + n > DAY) return false;
		count += n; dirty = true;
		return true;
	}
	/** Words that did not get out are said again later. */
	private void again(Friend f, List<String> words) {
		if (words.isEmpty()) f.asked = 0;
		for (String s : words) {
			String[] w = Wire.split(s);
			if (w[0].equals("msg") && f.waiting.containsKey(w[1])) f.waiting.put(w[1], 0L);
			if (w[0].equals("yes")) put(f, s, Long.MAX_VALUE);
			if (w[0].equals("ack")) { f.got.addAll(Arrays.asList(w[1].split(" "))); f.gotAt = now(); }
		}
		dirty = true;
	}
	private static byte[] piece(byte[] id, long now, int i, int n, byte[] all, int from, int length) { return ByteBuffer.allocate(18 + length).put(id).putLong(now).put((byte) i).put((byte) n).put(all, from, length).array(); }

	/** Shows the own key again before the board forgets it. */
	private void card(long now) {
		if (!board.ready() || now < told + 72 * HOUR || !enough(1, now)) return;
		told = now; dirty = true;
		post(Nostr.CARD, Seal.shelf(code()), "card2." + Seal.text(open), null, null);
	}
	// ---------- the board ----------

	/** Everything there may be read about the places that matter. */
	private void listen() {
		Set<String> at = new TreeSet<>();
		at.add(Seal.letterbox(open));
		for (Friend f : all.values()) { at.add(f.pair == null ? Seal.shelf(f.code) : f.pair.mine); if (f.is == Is.ASKS && !f.name.isEmpty() && account != null) at.add(Seal.name(f.name)); }
		for (String s : looking.keySet()) at.add(Seal.name(s));
		if (account != null) at.add(Seal.place(account.box, "friends"));
		if (!at.equals(heard)) board.listen(heard = at, (topic, text) -> home.run(() -> note(topic, text)));
	}
	private Set<String> heard = new HashSet<>();
	private void post(int kind, String to, String text, Friend f, List<String> words) {
		board.post(kind, to, text, why -> home.run(() -> {
			if (over || why.isEmpty()) return;
			if (f != null) { again(f, words); f.last = now() + 10_000; } else told = 0;
			home.trouble(why);
		}));
	}
	private void note(String at, String text) {
		if (over) return;
		try {
			if (text.startsWith("list1.")) { if (account != null && at.equals(Seal.place(account.box, "friends"))) roster(text.substring(6)); return; }
			if (text.startsWith("name1.")) {
				String[] w = text.split("\\.");
				if (w.length != 3 || !at.equals(Seal.name(w[2])) || Account.claimed(text, w[2]) == null) return;
				if (claims.size() > 500) claims.clear();
				Map<String, String> c = claims.computeIfAbsent(at, x -> new LinkedHashMap<>());
				if (c.size() < 5 && c.put(w[1], w[2]) == null) home.changed();
				return;
			}
			if (at.equals(Seal.letterbox(open)) && text.startsWith("2.")) {
				byte[][] l = Seal.letter(box, open, Seal.bytes(text.substring(2)));
				if (l == null || Arrays.equals(l[0], open)) return;
				String code = Seal.code(l[0]), id = Seal.player(code);
				Friend f = all.get(id);
				if (f == null) f = new Friend(code);
				if (f.key == null) { f.key = l[0]; pair(f); }
				if (f.pair != null) piece(f, l[1]);
				return;
			}
			for (Friend f : new ArrayList<>(all.values())) {
				if (f.pair == null && at.equals(Seal.shelf(f.code)) && text.startsWith("card2.")) {
					byte[] key = Seal.bytes(text.substring(6));
					// anybody can leave something there, but only the right key has this fingerprint
					if (key.length == Seal.KEY && Seal.code(key).equals(f.code)) { f.key = key; pair(f); now(false); }
				} else if (f.pair != null && at.equals(f.pair.mine) && text.startsWith("1.")) { byte[] plain = f.pair.open(Seal.bytes(text.substring(2))); if (plain != null) piece(f, plain); }
			}
		} catch (IllegalArgumentException e) { /* not one of ours */ }
	}	/** Puts the parts of a note together. Every note counts once, however often it arrives. */
	private void piece(Friend f, byte[] plain) {
		if (plain.length < 18) return;
		ByteBuffer b = ByteBuffer.wrap(plain);
		byte[] name = new byte[8]; b.get(name);
		long time = b.getLong(), now = now();
		int i = b.get(), n = b.get();
		String key = f.id.substring(0, 8) + Seal.text(name);
		if (n < 1 || n > PIECES || i < 0 || i >= n || time < now - 7 * 24 * HOUR || time > now + HOUR || seen.containsKey(key)) return;
		byte[][] got = parts.computeIfAbsent(key, x -> new byte[n][]);
		if (got.length != n) return;
		got[i] = new byte[b.remaining()]; b.get(got[i]);
		int size = 0;
		for (byte[] p : got) { if (p == null) return; size += p.length; }
		parts.remove(key); seen.put(key, now); dirty = true;
		ByteBuffer whole = ByteBuffer.allocate(size);
		for (byte[] p : got) whole.put(p);
		String text = Seal.large(whole.array(), MOST);
		if (text != null) for (String s : text.split("\n")) words(f, Wire.split(s), now - time);
	}
	private static String proper(String name) { String s = name.replaceAll("[^A-Za-z0-9_]", ""); return s.substring(0, Math.min(16, s.length())); }
	private void who(Friend f, String[] w) {
		String n = proper(w[1]), face = w[2].matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}") ? w[2] : "";
		if (n.length() < 1 || n.equals(f.name) && face.equals(f.face)) return;
		// a friend cannot turn into somebody else
		if (f.is == Is.FRIEND && !f.name.isEmpty()) n = f.name;
		f.name = n; f.face = face; dirty = true; home.changed();
	}
	private void words(Friend f, String[] w, long age) {
		String id = f.id;
		if (w[0].equals("ask") && w.length == 3) {
			if (all.get(id) == f && f.is != Is.OVER) { who(f, w); if (f.is != Is.ASKS) { if (f.is != Is.FRIEND) begin(f); put(f, Wire.join("yes", name, face), Long.MAX_VALUE); now(true); } return; }
			if (people(Is.ASKS).size() >= 50 || all.size() >= MANY || proper(w[1]).isEmpty()) return;
			f.is = Is.ASKS; all.put(id, f); who(f, w); now(true);
			home.said(id, new String[] {"ask", f.name});
			return;
		}
		if (all.get(id) != f || f.is == Is.OVER) return;
		if (w[0].equals("gone") || w[0].equals("no")) {
			// from an earlier friendship
			if (f.is == Is.FRIEND && now() - age < f.since - FRESH) return;
			if (f.is == Is.FRIEND) rosterNew = true;
			if (f.is == Is.FRIEND == w[0].equals("gone") || f.is == Is.ASKS) { if (f.wire != null) f.wire.close(); all.remove(id); now(true); home.said(id, w); }
			return;
		}
		if (f.is == Is.ASKS) return;
		// whoever writes to me has said yes
		if (f.is == Is.ASKED) { begin(f); now(true); home.said(id, new String[] {"yes"}); }
		if ((w[0].equals("yes") || w[0].equals("here")) && w.length >= 3) { who(f, w); if (w[0].equals("yes")) return; }
		if (w[0].equals("msg") && w.length == 4 && w[1].length() <= 20 && !w[1].contains(" ")) {
			if (f.got.isEmpty()) f.gotAt = now();
			f.got.add(w[1]); dirty = true;
			for (Line l : f.lines) if (!l.mine && l.id.equals(w[1])) return;
			long time;
			try { time = Long.parseLong(w[2]); } catch (NumberFormatException e) { return; }
			Line l = new Line(w[1], Math.min(time, now()), false, Wire.clean(w[3], Wire.TEXT));
			keep(f, l);
			f.unread++;
			home.said(id, new String[] {"msg", "" + l.time, l.text});
		} else if (w[0].equals("ack") && w.length == 2) { for (String s : w[1].split(" ")) f.waiting.remove(s); dirty = true; }
		// everything else only counts while it is new
		else if (!w[0].equals("msg") && !w[0].equals("ack") && age < (w[0].equals("invite") ? 15 * FRESH : 5 * FRESH)) home.said(id, w);
	}

	// ---------- the straight way ----------

	/** A direct connection to a friend who has already proved who they are. */
	private final class Wire2 {
		final Socket s; final LinkedBlockingQueue<byte[]> out = new LinkedBlockingQueue<>();
		Wire2(Friend f, Socket s) {
			this.s = s;
			Thread w = new Thread(() -> {
				try { DataOutputStream o = new DataOutputStream(s.getOutputStream()); for (byte[] b; (b = out.take()).length > 0; ) { o.writeInt(b.length); o.write(b); o.flush(); } }
				catch (IOException | InterruptedException e) { /* the reader notices */ }
				Direct.shut(s);
			}, "TheClient wire");
			Thread r = new Thread(() -> {
				try { DataInputStream i = new DataInputStream(s.getInputStream()); for (;;) { int n = i.readInt(); if (n < 1 || n > 2 * MOST) break; byte[] b = new byte[n]; i.readFully(b); home.run(() -> { byte[] p = f.wire == this && f.pair != null ? f.pair.open(b) : null; if (p != null) { piece(f, p); tick(); } }); } }
				catch (IOException e) { /* they went away */ }
				Direct.shut(s); out.add(new byte[0]);
				home.run(() -> { if (f.wire != this) return; f.wire = null; for (Map.Entry<String, Long> e : f.waiting.entrySet()) if (now() - e.getValue() < 2 * FRESH) e.setValue(0L); dirty = true; });
			}, "TheClient wire");
			w.setDaemon(true); r.setDaemon(true); w.start(); r.start();
		}
		void close() { out.add(new byte[0]); }
	}
	/** From now on everything for this friend goes over this connection, until it ends. */
	public void wire(String id, Socket s) {
		Friend f = all.get(id);
		if (over || f == null || f.pair == null || f.is != Is.FRIEND) { Direct.shut(s); return; }
		if (f.wire != null) f.wire.close();
		try { s.setKeepAlive(true); s.setTcpNoDelay(true); } catch (IOException e) { /* then without */ }
		f.wire = new Wire2(f, s);
	}

	// ---------- what is kept on this computer ----------

	private void load() throws IOException {
		for (String s : Files.readAllLines(file, StandardCharsets.UTF_8)) try {
			String[] w = Wire.split(s);
			switch (w[0]) {
				case "key": box = Seal.box(Seal.bytes(w[1])); open = Seal.bytes(w[2]); break;
				case "account": account = new Account(w[1], box.getEncoded(), open, Seal.bytes(w[2])); shown = Long.parseLong(w[3]); if (w.length > 5) { roster = Long.parseLong(w[4]); rosterNew = w[5].equals("1"); } break;
				case "gone": gone.add(new Account(w[1], new byte[0], new byte[0], Seal.bytes(w[2]))); break;
				case "told": told = Long.parseLong(w[1]); break;
				case "day": day = Long.parseLong(w[1]); count = Integer.parseInt(w[2]); break;
				case "seen": seen.put(w[1], Long.parseLong(w[2])); break;
				case "friend": {
					Friend f = new Friend(w[1]);
					f.is = Is.valueOf(w[2]); f.name = w[3]; f.face = w[4]; f.unread = Integer.parseInt(w[5]); f.asked = Long.parseLong(w[6]); if (!w[7].isEmpty()) f.key = Seal.bytes(w[7]); if (w.length > 8) f.since = Long.parseLong(w[8]);
					all.put(f.id, f);
					break;
				}
				case "line": all.get(w[1]).lines.add(new Line(w[2], Long.parseLong(w[3]), w[4].equals("1"), w[5])); break;
				case "wait": all.get(w[1]).waiting.put(w[2], Long.parseLong(w[3])); break;
				default:
			}
		} catch (GeneralSecurityException | RuntimeException e) { /* one broken line is not worth the others */ }
		for (Friend f : all.values()) pair(f);
	}
	private long saved;
	private void save() { if (dirty && System.currentTimeMillis() - saved > 3000) write(); }
	private void write() {
		List<String> out = new ArrayList<>();
		out.add(Wire.join("key", Seal.text(box.getEncoded()), Seal.text(open)));
		if (account != null) out.add(Wire.join("account", account.name, Seal.text(account.root), "" + shown, "" + roster, rosterNew ? "1" : ""));
		for (Account a : gone) out.add(Wire.join("gone", a.name, Seal.text(a.root)));
		out.add(Wire.join("told", "" + told));
		out.add(Wire.join("day", "" + day, "" + count));
		for (Map.Entry<String, Long> e : seen.entrySet()) out.add(Wire.join("seen", e.getKey(), "" + e.getValue()));
		for (Map.Entry<String, Friend> e : all.entrySet()) {
			String id = e.getKey(); Friend f = e.getValue();
			if (f.is == Is.OVER) continue;
			out.add(Wire.join("friend", f.code, f.is.name(), f.name, f.face, "" + f.unread, "" + f.asked, f.key == null ? "" : Seal.text(f.key), "" + f.since));
			for (Line l : f.lines) out.add(Wire.join("line", id, l.id, "" + l.time, l.mine ? "1" : "", l.text));
			for (Map.Entry<String, Long> w : f.waiting.entrySet()) out.add(Wire.join("wait", id, w.getKey(), "" + w.getValue()));
		}
		try {
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.createDirectories(file.toAbsolutePath().getParent());
			Files.write(tmp, out, StandardCharsets.UTF_8);
			own(tmp);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
			dirty = false;
		} catch (IOException e) { /* tried again */ }
		saved = System.currentTimeMillis();
	}
	/** When this wrote the file last. */
	public long saved() { return saved; }
	/** Ends without writing, because somebody else has written the file meanwhile. */
	public void drop() { if (over) return; over = true; board.close(); for (Friend f : all.values()) if (f.wire != null) f.wire.close(); }
	public void close() {
		if (over) return;
		// the last words do not wait for their turn
		for (Friend f : new ArrayList<>(all.values())) if (!f.next.isEmpty() && f.pair != null && (f.wire != null || board.ready())) flush(f, now());
		dirty = true; write();
		over = true;
		board.close();
		for (Friend f : all.values()) if (f.wire != null) f.wire.close();
	}
}
