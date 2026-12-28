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
	int memory;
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
		memory = (int) Tree.number(m, "memory");
		if (memory < 1 || memory > 32) memory = usual();
		// the versions that came with the launcher
		try (InputStream in = Home.class.getResourceAsStream("/packs/list.txt")) {
			if (in != null) for (String s : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) if (s.matches("[\\w.+-]+\\.mrpack") && !Files.exists(packs().resolve(s))) try (InputStream one = Home.class.getResourceAsStream("/packs/" + s)) { if (one != null) { Path half = packs().resolve(s + ".part"); Files.copy(one, half, StandardCopyOption.REPLACE_EXISTING); Files.move(half, packs().resolve(s)); } }
		}
		news = Note.saved(notes());
		look();
	}
	private Path notes() { return root.resolve("news.json"); }
	/** A broken file only means that the settings start anew. */
	private Map<String, Object> read() { try { return Tree.read(Files.readString(file())); } catch (IOException e) { return Map.of(); } }
	static Path usualFolder() {
		String home = System.getProperty("user.home"), data = System.getenv("APPDATA"), linux = System.getenv("XDG_DATA_HOME");
		return switch (Game.system()) { case "windows" -> Path.of(data == null ? home + "/AppData/Roaming" : data, "TheClient"); case "osx" -> Path.of(home, "Library/Application Support/TheClient"); default -> linux == null || linux.isEmpty() ? Path.of(home, ".local/share/TheClient") : Path.of(linux, "TheClient"); };
	}
	/** A third of the computer's memory, from 2 to 6 GB. */
	private static int usual() { try { return (int) Math.max(2, Math.min(6, Math.round(((com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean()).getTotalMemorySize() / 3.0 / (1L << 30)))); } catch (Throwable e) { return 2; } }
	Path packs() { return root.resolve("packs"); }
	private Path file() { return root.resolve("launcher.json"); }
	void look() throws IOException { packs = Pack.all(packs()); }
	void save() {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("pick", pick); m.put("update", "" + update); m.put("hide", "" + hide); m.put("memory", "" + memory);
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