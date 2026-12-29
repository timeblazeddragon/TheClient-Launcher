package theclient.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import theclient.core.Mail;
import theclient.core.Turn;
import theclient.core.Wire;

/**
 * The friends in the launcher, with the same account and the same notes as in the game. Only one of the two uses them at a time, see {@link Turn}.
 * Friends do not see that the launcher is open. Everything about the notes happens on one thread, and the window only gets finished lists.
 */
final class Friends implements Mail.Home {
	/** No account on this computer, on the way, there, or the game has it. */
	enum State { NONE, OPENING, ON, GAME }
	/** A friend, or a group with so many people in it. Known is what the profile of a friend says. */
	record Row(String id, String name, Mail.Is is, String state, String world, int unread, int waiting, boolean sure, int people, String known) {
		boolean group() { return people > 0; } boolean here() { return !state.isEmpty(); } }
	/** From is only there in a group, and picture only when it is one. */
	record Line(boolean mine, boolean waits, long time, String text, String from, Path picture) {}
	private record Here(long time, String state, String world) {}
	private static final Set<String> STATES = Set.of("menu", "world", "server", "host");
	/** Friends tell every five minutes that they are still there. */
	private static final long GONE = 780_000, QUIET = 900_000;

	private final Path file;
	private final Supplier<Mail.Board> boards;
	private final Turn turn;
	private final Runnable changed;
	/** Something to show: the kind (note, message, bad) and the words. */
	private final java.util.function.BiConsumer<String, String> tell;
	private final ScheduledExecutorService own = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "TheClient friends"); t.setDaemon(true); return t; });
	private final Map<String, Here> here = new HashMap<>();
	private Mail mail; private Mail.Board board;
	private boolean paused, started;
	/** Until then a game without this rule may be writing the file. */
	private long back;
	private String chat = "";
	private volatile boolean looking;
	private volatile State state = State.OPENING;
	private volatile String me = "";
	private volatile boolean connected;
	private volatile List<Row> rows = List.of();
	private volatile List<Line> lines = List.of();

	Friends(Path file, Supplier<Mail.Board> boards, Runnable changed, java.util.function.BiConsumer<String, String> tell) { this.file = file; this.boards = boards; this.changed = changed; this.tell = tell; turn = new Turn(file); look(); }
	/** The name is there at once, before anything is connected. */
	private void look() {
		String n = "";
		if (Files.exists(file)) try { for (String s : Files.readAllLines(file)) if (s.startsWith("account\t")) n = Wire.split(s)[1]; } catch (IOException | RuntimeException e) { /* then without */ }
		me = n; if (n.isEmpty()) state = State.NONE; else if (state == State.NONE) state = State.OPENING;
	}
	void start() {
		if (started) return;
		started = true;
		own.scheduleWithFixedDelay(() -> { try { tick(); } catch (RuntimeException e) { System.err.println("The friends made trouble: " + e); } }, 0, 1, TimeUnit.SECONDS);
		// the last confirmations still go out when the window is closed
		Runtime.getRuntime().addShutdownHook(new Thread(this::pause, "TheClient goodbye"));
	}

	// ---------- what the window reads ----------

	State state() { return state; }
	String me() { return me; }
	boolean connected() { return connected; }
	List<Row> rows() { return rows; }
	List<Line> lines() { return lines; }
	int count() { int n = 0; for (Row r : rows) if (r.here()) n++; return n; }
	/** Messages that were not read, and people who ask. */
	int news() { int n = 0; for (Row r : rows) n += r.is == Mail.Is.ASKS ? 1 : r.unread; return n; }
	Row row(String id) { for (Row r : rows) if (r.id.equals(id)) return r; return null; }

	// ---------- what the window wants ----------

	private void act(java.util.function.Consumer<Mail> a) { try { own.execute(() -> { if (mail == null) { tell.accept("bad", state == State.GAME ? "The game is taking care of your friends right now." : "There is no connection yet."); return; } a.accept(mail); show(); }); } catch (java.util.concurrent.RejectedExecutionException e) { /* the window is closing */ } }
	void add(String typed) { act(m -> { String no = m.add(typed); tell.accept(no.isEmpty() ? "note" : "bad", !no.isEmpty() ? no : Mail.named(typed) ? "Looking for " + typed.trim() + "..." : "Asked. You are friends as soon as they say yes."); }); }
	void answer(String id, boolean yes) { act(m -> m.answer(id, yes)); }
	void remove(String id) { act(m -> m.remove(id)); }
	void write(String id, String text) { String s = Wire.clean(text, Wire.TEXT).strip(); if (!s.isEmpty()) act(m -> { if (m.write(id, s) == null) tell.accept("bad", "Too many messages wait for this friend already."); }); }
	/** Sends a screenshot, made small first. */
	void share(String id, Path shot) {
		new Thread(() -> {
			try { var full = javax.imageio.ImageIO.read(shot.toFile()); if (full == null) throw new IOException("no picture"); byte[] b = theclient.core.Postcard.pack(full); act(m -> { if (m.send(id, b) == null) tell.accept("bad", "The picture could not be sent."); }); }
			catch (IOException | RuntimeException e) { tell.accept("bad", "This picture could not be read."); }
		}, "TheClient share").start();
	}
	/** What a profile says, in one line. */
	private static String known(String[] p) {
		if (p == null || p.length < 9) return "";
		try { String about = Wire.clean(p[0], 120); return (about.isEmpty() ? "" : about + "  ·  ") + Long.parseLong(p[1]) / 3600 + " hours played, " + Long.parseLong(p[2]) + " players beaten, " + Long.parseLong(p[7]) + " great lights"; } catch (NumberFormatException e) { return ""; }
	}
	/** Whose messages are in sight, or empty. */
	void leave(String id) { act(m -> m.leave(id)); }
	void chat(String id) { looking = !id.isEmpty(); lines = List.of(); try { own.execute(() -> { chat = id; if (mail != null && !id.isEmpty()) mail.read(id); show(); }); } catch (java.util.concurrent.RejectedExecutionException e) { /* the window is closing */ } }
	/** Lets go of the account, and waits until everything is written. Never on the thread of the window. */
	void pause() {
		try { own.submit(() -> { paused = true; close(); if (state == State.ON) state = State.GAME; show(); }).get(5, TimeUnit.SECONDS); }
		catch (ExecutionException | TimeoutException | java.util.concurrent.RejectedExecutionException e) { System.err.println("The friends did not end in time"); }
		catch (InterruptedException e) { Thread.currentThread().interrupt(); }
	}
	void resume() { own.execute(() -> { paused = false; back = 0; look(); }); }

	// ---------- the own thread ----------

	private void close() {
		if (mail != null) { mail.close(); mail = null; board = null; }
		here.clear(); turn.release();
	}
	private Path groups() { return file.resolveSibling(file.getFileName() + ".groups"); }
	/** The same name as in {@link Mail#picture}. */
	private Path picture(String who, String line) { return file.resolveSibling(file.getFileName() + ".pictures").resolve(java.util.UUID.nameUUIDFromBytes((who + "/" + line).getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".jpg"); }
	private long touched() { try { return Files.getLastModifiedTime(file).toMillis(); } catch (IOException e) { return 0; } }
	private void tick() {
		if (paused) { if (state == State.GAME) show(); return; }
		long now = System.currentTimeMillis();
		if (mail == null) {
			look();
			if (state == State.NONE || now < back) { show(); return; }
			if (turn.wanted() || !turn.take()) { state = State.GAME; show(); return; }
			try { board = boards.get(); mail = new Mail(this, board, file); mail.me(mail.account(), ""); state = State.ON; }
			catch (IOException | GeneralSecurityException | RuntimeException e) { if (board != null) board.close(); board = null; mail = null; turn.release(); state = State.OPENING; back = now + 60_000; System.err.println("The friends could not be read: " + e); }
		} else if (turn.wanted()) { close(); state = State.GAME; show(); return; }
		// an older game does not know the rule. When somebody else writes the file, this one keeps its hands off
		else if (mail.saved() > 0 && touched() > mail.saved() + 2500) { mail.drop(); mail = null; board = null; here.clear(); turn.release(); state = State.GAME; back = now + QUIET; show(); return; }
		if (mail != null) mail.tick();
		show();
	}
	/** What the game has written, only to look at. Nothing here ever changes the file. */
	private Map<String, List<Line>> kept = Map.of(); private List<Row> known = List.of(); private long read = -1;
	private void peek() {
		long t = touched(); try { t = t * 31 + Files.getLastModifiedTime(groups()).toMillis(); } catch (IOException e) { /* no groups */ }
		if (t == read) return;
		Map<String, String[]> who = new java.util.LinkedHashMap<>(); Map<String, List<String[]>> said = new HashMap<>(); Map<String, Integer> open = new HashMap<>();
		try {
			for (String s : Files.readAllLines(file)) try {
				String[] w = Wire.split(s);
				switch (w[0]) { case "friend" -> who.put(theclient.core.Seal.player(w[1]), w); case "line" -> said.computeIfAbsent(w[1], x -> new ArrayList<>()).add(w); case "wait" -> open.merge(w[1], 1, Integer::sum); default -> { } }
			} catch (RuntimeException e) { /* one broken line is not worth the others */ }
		} catch (IOException e) { return; }
		List<Row> people = new ArrayList<>(); Map<String, List<Line>> all = new HashMap<>();
		for (var e : who.entrySet()) try {
			String id = e.getKey(); String[] w = e.getValue(); int waits = open.getOrDefault(id, 0), left = waits; Mail.Is is = Mail.Is.valueOf(w[2]); List<Line> l = new ArrayList<>(); var some = said.getOrDefault(id, List.of());
			for (int i = some.size() - 1; i >= 0; i--) { String[] n = some.get(i); boolean mine = n[4].equals("1"); l.add(0, new Line(mine, mine && left-- > 0, Long.parseLong(n[3]), n[5], "", n.length > 6 ? picture(mine ? "me" : id, n[2]) : null)); }
			all.put(id, List.copyOf(l)); if (is == Mail.Is.FRIEND) people.add(new Row(id, Wire.clean(w[3], 40), is, "", "", Integer.parseInt(w[5]), waits, true, 0, ""));
		} catch (RuntimeException x) { /* then without this one */ }
		people.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
		Map<String, String[]> crowd = new java.util.LinkedHashMap<>(); Map<String, Map<String, String>> in = new HashMap<>(); Map<String, List<Line>> talk = new HashMap<>();
		if (Files.exists(groups())) try {
			for (String s : Files.readAllLines(groups())) try {
				String[] w = Wire.split(s);
				switch (w[0]) {
					case "group" -> { crowd.put(w[1], w); in.put(w[1], new HashMap<>()); talk.put(w[1], new ArrayList<>()); }
					case "in" -> in.get(w[1]).put(w[2], Wire.clean(w[3], 16));
					case "line" -> { boolean mine = w[4].equals("1"); talk.get(w[1]).add(new Line(mine, false, Long.parseLong(w[3]), w[5], mine ? "" : in.get(w[1]).getOrDefault(w[6], "Somebody"), w[7].equals("1") ? picture(mine ? "me" : w[6], w[2]) : null)); }
					default -> { }
				}
			} catch (RuntimeException e) { /* one broken line is not worth the others */ }
			for (String[] w : crowd.values()) { people.add(0, new Row(w[1], Wire.clean(w[3], 30), Mail.Is.FRIEND, "", "", Integer.parseInt(w[5]), 0, true, in.get(w[1]).size() + 1, "")); all.put(w[1], List.copyOf(talk.get(w[1]))); }
		} catch (IOException | RuntimeException e) { /* then without groups */ }
		known = people; kept = all; read = t;
	}
	private void show() {
		if (mail == null && state == State.GAME) {
			peek(); List<Line> l = kept.getOrDefault(chat, List.of()); connected = false;
			if (known.equals(rows) && l.equals(lines) && shown == state) return;
			rows = List.copyOf(known); lines = l; shown = state; was = false; changed.run(); return;
		}
		List<Row> out = new ArrayList<>(); long now = System.currentTimeMillis(); Mail m = mail;
		connected = m != null && board != null && board.ready();
		if (m != null) for (Mail.Is is : new Mail.Is[] {Mail.Is.ASKS, Mail.Is.FRIEND, Mail.Is.ASKED}) for (String id : m.people(is)) {
			if (is == Mail.Is.ASKS && !m.known(id)) continue;
			Here h = here.get(id); if (h != null && now - h.time > GONE) h = null;
			out.add(new Row(id, Wire.clean(m.name(id), 40), is, h == null ? "" : h.state, h == null ? "" : h.world, m.unread(id), m.waiting(id), m.sure(id), 0, is == Mail.Is.FRIEND ? known(m.profile(id)) : ""));
		}
		out.sort((a, b) -> a.here() != b.here() ? a.here() ? -1 : 1 : a.name.compareToIgnoreCase(b.name));
		if (m != null) for (Mail.Group g : m.groups()) out.add(0, new Row(g.id, Wire.clean(g.title, 30), Mail.Is.FRIEND, "", "", m.unread(g.id), m.waiting(g.id), true, g.members().size() + 1, ""));
		List<Line> said = new ArrayList<>(); Mail.Group in = m == null || chat.isEmpty() ? null : m.group(chat);
		if (m != null && !chat.isEmpty()) { var all = m.lines(chat); int open = m.waiting(chat); for (int i = all.size() - 1; i >= 0; i--) { var l = all.get(i); said.add(0, new Line(l.mine, l.mine && open-- > 0, l.time, l.text, in == null || l.mine ? "" : in.members().getOrDefault(l.from, "Somebody"), l.picture ? m.picture(chat, l) : null)); } }
		if (out.equals(rows) && said.equals(lines) && shown == state && was == connected) return;
		rows = List.copyOf(out); lines = List.copyOf(said); shown = state; was = connected; changed.run();
	}
	private State shown; private boolean was;

	// ---------- what the notes say ----------

	@Override public void run(Runnable r) { try { own.execute(() -> { try { r.run(); } catch (RuntimeException e) { System.err.println("A note made trouble: " + e); } show(); }); } catch (java.util.concurrent.RejectedExecutionException e) { /* the window is closing */ } }
	@Override public void trouble(String what) { tell.accept("bad", what); }
	@Override public void changed() { /* the list is made again after every step */ }
	@Override public void said(String id, String[] w) {
		if (mail == null) return;
		String name = Wire.clean(mail.name(id), 40);
		switch (w[0]) {
			case "here" -> { if (w.length == 7 && STATES.contains(w[3])) here.put(id, new Here(System.currentTimeMillis(), w[3], Wire.clean(w[4], 60))); }
			case "bye" -> here.remove(id);
			case "pic" -> { if (looking && chat.equals(id)) mail.read(id); else tell.accept("message", name + " sent a picture"); }
			case "gm" -> { if (looking && chat.equals(w[1])) mail.read(w[1]); else { Mail.Group g = mail.group(w[1]); tell.accept("message", "New message in " + (g == null ? "a group" : Wire.clean(g.title, 30))); } }
			case "group" -> tell.accept("message", name + " added you to " + Wire.clean(w[2], 30));
			case "msg" -> { if (looking && chat.equals(id)) mail.read(id); else tell.accept("message", "New message from " + name); }
			case "ask" -> tell.accept("message", name + " wants to be your friend");
			case "yes" -> tell.accept("message", "You and " + name + " are friends now");
			case "invite" -> tell.accept("message", name + " invites you to play. Press Play to join them.");
			default -> { }
		}
	}
}
