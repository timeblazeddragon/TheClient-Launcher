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
	record Row(String id, String name, Mail.Is is, String state, String world, int unread, int waiting, boolean sure) { boolean here() { return !state.isEmpty(); } }
	record Line(boolean mine, boolean waits, long time, String text) {}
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
	/** Whose messages are in sight, or empty. */
	void chat(String id) { looking = !id.isEmpty(); lines = List.of(); try { own.execute(() -> { chat = id; if (mail != null && !id.isEmpty()) mail.read(id); show(); }); } catch (java.util.concurrent.RejectedExecutionException e) { /* the window is closing */ } }
	/** Lets go of the account, and waits until everything is written. Never on the thread of the window. */
	void pause() {
		try { own.submit(() -> { paused = true; close(); show(); }).get(5, TimeUnit.SECONDS); }
		catch (ExecutionException | TimeoutException | java.util.concurrent.RejectedExecutionException e) { System.err.println("The friends did not end in time"); }
		catch (InterruptedException e) { Thread.currentThread().interrupt(); }
	}
	void resume() { own.execute(() -> { paused = false; back = 0; look(); }); }

	// ---------- the own thread ----------

	private void close() {
		if (mail != null) { mail.close(); mail = null; board = null; }
		here.clear(); turn.release();
	}
	private long touched() { try { return Files.getLastModifiedTime(file).toMillis(); } catch (IOException e) { return 0; } }
	private void tick() {
		if (paused) return;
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
	private void show() {
		List<Row> out = new ArrayList<>(); long now = System.currentTimeMillis(); Mail m = mail;
		connected = m != null && board != null && board.ready();
		if (m != null) for (Mail.Is is : new Mail.Is[] {Mail.Is.ASKS, Mail.Is.FRIEND, Mail.Is.ASKED}) for (String id : m.people(is)) {
			if (is == Mail.Is.ASKS && !m.known(id)) continue;
			Here h = here.get(id); if (h != null && now - h.time > GONE) h = null;
			out.add(new Row(id, Wire.clean(m.name(id), 40), is, h == null ? "" : h.state, h == null ? "" : h.world, m.unread(id), m.waiting(id), m.sure(id)));
		}
		out.sort((a, b) -> a.here() != b.here() ? a.here() ? -1 : 1 : a.name.compareToIgnoreCase(b.name));
		List<Line> said = new ArrayList<>();
		if (m != null && !chat.isEmpty()) { var all = m.lines(chat); int open = m.waiting(chat); for (int i = all.size() - 1; i >= 0; i--) { var l = all.get(i); said.add(0, new Line(l.mine, l.mine && open-- > 0, l.time, l.text)); } }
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
			case "msg" -> { if (looking && chat.equals(id)) mail.read(id); else tell.accept("message", "New message from " + name); }
			case "ask" -> tell.accept("message", name + " wants to be your friend");
			case "yes" -> tell.accept("message", "You and " + name + " are friends now");
			case "invite" -> tell.accept("message", name + " invites you to play. Press Play to join them.");
			default -> { }
		}
	}
}
