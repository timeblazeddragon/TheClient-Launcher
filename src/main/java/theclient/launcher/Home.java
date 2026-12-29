package theclient.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** What the launcher remembers, and the versions it has. */
final class Home {
	final Path root;
	List<Pack> packs = List.of();
	/** What is new, newest first. */
	volatile List<Note> news;
	/** The picked version, or empty for always the newest. */
	String pick = "";
	/** Megabytes for the game. */
	int memory;
	/** The color of the client's menus, and what it was there when it was last looked at. */
	int color = GOLD, seen = GOLD;
	static final int GOLD = 0xFFD65C, PLAIN = 0x5DDCFF;
	boolean sounds = true;
	/** The settings for this computer wait for the next start of the game. */
	boolean tune;
	/** Seconds in the game: altogether, and on each of the last days. */
	long played;
	final Map<String, Long> days = new java.util.TreeMap<>();
	boolean update = true, hide = true;
	final String feed;
	/** A newer launcher that was loaded and checked, or null. */
	volatile Path next;
	/** Our own version. The tests change it. */
	static String mine = Main.VERSION;
	/** Where the launcher looks, for the tests. */
	static String other;

	Home(Path root) throws IOException {
		this.root = root;
		Files.createDirectories(packs());
		Properties p = new Properties();
		try (InputStream in = Home.class.getResourceAsStream("/launcher.properties")) { if (in != null) p.load(in); }
		feed = other == null ? p.getProperty("feed", "").trim() : other;
		var m = Files.exists(file()) ? read() : Map.<String, Object>of();
		pick = Tree.text(m, "pick"); update = !Tree.text(m, "update").equals("false"); hide = !Tree.text(m, "hide").equals("false");
		memory = (int) Tree.number(m, "megabytes");
		// older launchers gave a third of the computer without asking. Only a number that the player picked is kept
		long old = Tree.number(m, "memory") * 1024;
		if (memory < 1024 || memory > 32768) memory = old >= 1024 && old <= 32768 && old != before() ? (int) old : usual();
		if (!Tree.text(m, "color").isEmpty()) color = seen = (int) Tree.number(m, "color") & 0xFFFFFF;
		if (!Tree.text(m, "seen").isEmpty()) seen = (int) Tree.number(m, "seen") & 0xFFFFFF;
		sounds = !Tree.text(m, "sounds").equals("false"); tune = Tree.text(m, "tune").equals("true"); played = Tree.number(m, "played");
		for (String k : Tree.map(m, "days").keySet()) if (k.matches("\\d{4}-\\d{2}-\\d{2}")) days.put(k, Tree.number(Tree.map(m, "days"), k));
		// the versions that came with the launcher
		try (InputStream in = Home.class.getResourceAsStream("/packs/list.txt")) {
			if (in != null) for (String s : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) if (s.matches("[\\w.+-]+\\.mrpack") && !Files.exists(packs().resolve(s))) try (InputStream one = Home.class.getResourceAsStream("/packs/" + s)) { if (one != null) { Path half = packs().resolve(s + ".part"); Files.copy(one, half, StandardCopyOption.REPLACE_EXISTING); Files.move(half, packs().resolve(s)); } }
		}
		news = Note.saved(notes());
		look(); hue();
	}
	private Path notes() { return root.resolve("news.json"); }
	/** A broken file only means that the settings start anew. */
	private Map<String, Object> read() { try { return Tree.read(Files.readString(file())); } catch (IOException e) { return Map.of(); } }
	static Path usualFolder() {
		String home = System.getProperty("user.home"), data = System.getenv("APPDATA"), linux = System.getenv("XDG_DATA_HOME");
		return switch (Game.system()) { case "windows" -> Path.of(data == null ? home + "/AppData/Roaming" : data, "TheClient"); case "osx" -> Path.of(home, "Library/Application Support/TheClient"); default -> linux == null || linux.isEmpty() ? Path.of(home, ".local/share/TheClient") : Path.of(linux, "TheClient"); };
	}
	/** What older launchers gave: a third of the computer's memory, from 2 to 6 GB. */
	private static long before() { try { return 1024 * Math.max(2, Math.min(6, Math.round(((com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean()).getTotalMemorySize() / 3.0 / (1L << 30)))); } catch (Throwable e) { return 2048; } }
	/** The game itself needs about 500 MB. The rest is room for mods. */
	private static int usual() { return Specs.memory() < 6 ? 1536 : 2048; }
	/** The game folder of the picked version. */
	Path game() { return packs.isEmpty() ? root.resolve("games") : root.resolve("games").resolve(packs.get(picked()).game()); }

	// ---------- one color in the client and the launcher ----------

	private static final String KEY = "theme.accentColor=";
	private Path client() { return game().resolve("config/theclient.properties"); }
	/** Takes the color of the client when it was changed there. */
	void hue() {
		try {
			if (!Files.exists(client())) return;
			for (String l : Files.readAllLines(client())) if (l.startsWith(KEY)) { int c = Integer.parseInt(l.substring(KEY.length()).trim()) & 0xFFFFFF; if (c != seen && !(seen == GOLD && c == PLAIN)) color = c; seen = c; }
		} catch (IOException | java.io.UncheckedIOException | NumberFormatException e) { /* then ours stays */ }
	}
	/** Gives the client the same color. Only while the game is closed, because it writes this file too. */
	void hue(int c) {
		color = c & 0xFFFFFF; save();
		try {
			if (!Files.exists(client())) return;
			String t = Files.readString(client()), n = t.replaceFirst("(?m)^" + java.util.regex.Pattern.quote(KEY) + "-?\\d+", KEY + color);
			if (n.equals(t)) return;
			Path half = client().resolveSibling("theclient.properties.launcher"); Files.writeString(half, n); Files.move(half, client(), StandardCopyOption.REPLACE_EXISTING); seen = color; save();
		} catch (IOException e) { System.err.println("The client keeps its color: " + e); }
	}

	// ---------- time in the game ----------

	void played(long seconds) { var now = java.time.LocalDate.now(); played += seconds; days.merge(now.toString(), seconds, Long::sum); days.keySet().removeIf(d -> d.compareTo(now.minusDays(6).toString()) < 0); save(); }
	static String time(long s) { return s < 3600 ? s / 60 + (s / 60 == 1 ? " minute" : " minutes") : s / 3600 + (s / 3600 == 1 ? " hour" : " hours"); }
	String time() {
		if (played < 60) return "";
		String from = java.time.LocalDate.now().minusDays(6).toString(); long week = 0;
		for (var e : days.entrySet()) if (e.getKey().compareTo(from) >= 0) week += e.getValue();
		return time(played) + " played" + (week < 60 ? "" : week == played ? " this week" : ", " + time(week) + " this week");
	}
	Path packs() { return root.resolve("packs"); }
	private Path file() { return root.resolve("launcher.json"); }
	void look() throws IOException { packs = Pack.all(packs()); }
	void save() {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("pick", pick); m.put("update", "" + update); m.put("hide", "" + hide); m.put("megabytes", "" + memory); m.put("color", "" + color); m.put("seen", "" + seen); m.put("sounds", "" + sounds); m.put("tune", "" + tune); m.put("played", "" + played);
		Map<String, Object> d = new LinkedHashMap<>(); days.forEach((k, v) -> d.put(k, "" + v)); m.put("days", d);
		try { Path half = root.resolve("launcher.json.part"); Files.writeString(half, Json.write(m)); Files.move(half, file(), StandardCopyOption.REPLACE_EXISTING); } catch (IOException e) { System.err.println("The settings were not saved: " + e); }
	}
	int picked() { for (int i = 0; i < packs.size(); i++) if (packs.get(i).version().equals(pick)) return i; return 0; }
	/** Takes a version from a file of the player. */
	Pack add(Path from) throws IOException {
		Pack p = Pack.read(from);
		Files.copy(from, packs().resolve("TheClient-" + p.version() + ".mrpack"), StandardCopyOption.REPLACE_EXISTING);
		look();
		return p;
	}
	/** Loads a newer launcher too. The window changes to it when nothing else is going on. */
	private void self(Map<String, Object> v) throws IOException {
		String name = Tree.text(v, "version"), sum = Tree.text(v, "sha256");
		if (mine.equals("test") || !name.matches("[0-9]+(\\.[0-9]+){1,3}") || !sum.matches("[0-9a-fA-F]{64}") || Pack.NEWEST.compare(name, mine) >= 0) return;
		var j = new Net.Job(Tree.text(v, "jar"), root.resolve("launcher").resolve("launcher-" + name + ".jar"), sum, Tree.number(v, "size"));
		if (!Net.fine(j, true)) Net.load(j, new AtomicLong(), new AtomicBoolean());
		next = root.resolve("launcher").resolve("launcher-" + name + ".jar");
	}
	/** Loads versions that are newer than all we have. Returns the newest new one, or empty. */
	String update() throws IOException {
		if (feed.isEmpty()) return "";
		String best = "";
		var list = Tree.read(Net.text(feed));
		var fresh = Note.read(list);
		if (!fresh.isEmpty()) { news = Note.with(fresh); try { Note.save(notes(), fresh); } catch (IOException e) { System.err.println("The news were not saved: " + e); } }
		self(Tree.map(list, "launcher"));
		for (Object o : Tree.list(list, "versions")) {
			var v = Tree.map(o); String name = Tree.text(v, "version"), sum = Tree.text(v, "packSha256");
			if (!name.matches("[0-9]+(\\.[0-9]+){1,3}") || !sum.matches("[0-9a-fA-F]{64}") || packs.stream().anyMatch(p -> Pack.NEWEST.compare(p.version(), name) <= 0)) continue;
			Path to = packs().resolve("TheClient-" + name + ".mrpack"), half = packs().resolve(name + ".new");
			Net.load(new Net.Job(Tree.text(v, "pack"), half, sum, Tree.number(v, "packSize")), new AtomicLong(), new AtomicBoolean());
			try { if (!Pack.read(half).version().equals(name)) throw new IOException("The new version is not what the list says."); Files.move(half, to, StandardCopyOption.REPLACE_EXISTING); } finally { Files.deleteIfExists(half); }
			if (best.isEmpty() || Pack.NEWEST.compare(name, best) < 0) best = name;
		}
		look();
		return best;
	}
}