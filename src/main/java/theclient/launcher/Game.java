package theclient.launcher;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Gets everything one version needs from Mojang and Fabric, and starts it. */
final class Game {
	static final String LIST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json", ASSETS = "https://resources.download.minecraft.net/", FABRIC = "https://meta.fabricmc.net/v2/versions/loader/",
		JAVA = "https://launchermeta.mojang.com/v1/products/java-runtime/2ec0cc96c44e5a76b9c8b7c39df7210883d12871/all.json";
	/** What the window shows. */
	static final class Progress {
		volatile String what = "";
		volatile long all;
		final AtomicLong done = new AtomicLong();
		final AtomicBoolean stop = new AtomicBoolean();
		double part() { return all <= 0 ? 0 : Math.max(0, Math.min(1, done.get() / (double) all)); }
	}
	final Path root;
	final Pack pack;
	final Progress progress;
	/** Files already here are read again, for "Repair". */
	boolean careful;
	/** Starts without the mods that the player has added. */
	boolean plain;
	private Map<String, Object> vanilla, fabric;
	private Path java;
	private List<Path> mods = List.of();
	private final List<Path> marks = new ArrayList<>();

	Game(Path root, Pack pack, Progress progress) { this.root = root; this.pack = pack; this.progress = progress; }
	/** Worlds, settings and the player's own mods. Every version for the same Minecraft shares them. */
	Path folder() { return root.resolve("games").resolve(pack.game()); }
	private Path version() { return root.resolve("minecraft").resolve(pack.game()); }
	private Path mark() { return root.resolve("versions").resolve(pack.version()).resolve("ready"); }
	boolean ready() { return Files.exists(mark()); }

	// ---------- lists ----------

	/** A list that never changes is kept, so the game also starts without internet. */
	private Map<String, Object> kept(Path file, String url, String sum) throws IOException {
		if (Files.exists(file) && (sum.isEmpty() || Net.sum(file, "SHA-1").equalsIgnoreCase(sum))) return Tree.read(Files.readString(file));
		var j = new Net.Job(url, file, sum, 0);
		Net.load(j, new AtomicLong(), progress.stop);
		return Tree.read(Files.readString(file));
	}
	private void lists() throws IOException {
		Path own = version().resolve("version.json");
		if (Files.exists(own)) vanilla = Tree.read(Files.readString(own));
		else {
			for (Object o : Tree.list(Tree.read(Net.text(LIST)), "versions")) { var v = Tree.map(o); if (Tree.text(v, "id").equals(pack.game())) vanilla = kept(own, Tree.text(v, "url"), Tree.text(v, "sha1")); }
			if (vanilla == null) throw new IOException("Mojang has no Minecraft " + pack.game());
		}
		fabric = kept(version().resolve("fabric-" + pack.loader() + ".json"), FABRIC + pack.game() + "/" + pack.loader() + "/profile/json", "");
	}
	static String system() { String s = System.getProperty("os.name").toLowerCase(); return s.contains("win") ? "windows" : s.contains("mac") ? "osx" : "linux"; }
	private static boolean arm() { return System.getProperty("os.arch").equals("aarch64"); }
	/** Mojang's rules: the last one that fits decides. A wish we do not know is always no. */
	static boolean allowed(List<Object> rules, String system) {
		if (rules.isEmpty()) return true;
		boolean yes = false;
		for (Object o : rules) {
			var r = Tree.map(o); var os = Tree.map(r, "os");
			if (!Tree.map(r, "features").isEmpty()) continue;
			String name = Tree.text(os, "name"), arch = Tree.text(os, "arch");
			if (!name.isEmpty() && !name.equals(system) || arch.equals("x86")) continue;
			yes = Tree.text(r, "action").equals("allow");
		}
		return yes;
	}
	/** group:name:version[:extra] as a path. */
	static String path(String name) { String[] p = name.split(":"); return p[0].replace('.', '/') + "/" + p[1] + "/" + p[2] + "/" + p[1] + "-" + p[2] + (p.length > 3 ? "-" + p[3] : "") + ".jar"; }
	private static String same(String name) { String[] p = name.split(":"); return p[0] + ":" + p[1] + (p.length > 3 ? ":" + p[3] : ""); }
	/** Fabric's libraries first, and each only once. */
	private List<Net.Job> libraries() throws IOException {
		Map<String, Net.Job> out = new LinkedHashMap<>();
		Path to = root.resolve("libraries");
		for (Object o : Tree.list(fabric, "libraries")) { var l = Tree.map(o); String n = Tree.text(l, "name"), p = path(n), at = Tree.text(l, "url"); out.putIfAbsent(same(n), new Net.Job((at.isEmpty() ? "https://maven.fabricmc.net/" : at) + p, safe(to, p), Tree.text(l, "sha1"), Tree.number(l, "size"))); }
		for (Object o : Tree.list(vanilla, "libraries")) {
			var l = Tree.map(o); var a = Tree.map(Tree.map(l, "downloads"), "artifact"); String n = Tree.text(l, "name");
			if (a.isEmpty() || !allowed(Tree.list(l, "rules"), system())) continue;
			// natives for another kind of processor are not needed
			if (n.matches(".*:natives-[a-z]+-arm64") != arm() && n.contains(":natives-") && !n.endsWith(":natives-linux") || n.endsWith("-x86")) continue;
			out.putIfAbsent(same(n), new Net.Job(Tree.text(a, "url"), safe(to, Tree.text(a, "path")), Tree.text(a, "sha1"), Tree.number(a, "size")));
		}
		return new ArrayList<>(out.values());
	}
	private static Path safe(Path root, String name) throws IOException { Path p = root.resolve(name).normalize(); if (!p.startsWith(root) || p.equals(root)) throw new IOException("A list wants to write outside of its folder."); return p; }
	private List<Net.Job> assets() throws IOException {
		var a = Tree.map(vanilla, "assetIndex"); String id = Tree.text(a, "id");
		var index = kept(safe(root.resolve("assets/indexes"), id + ".json"), Tree.text(a, "url"), Tree.text(a, "sha1"));
		Map<String, Net.Job> out = new LinkedHashMap<>();
		for (Object o : Tree.map(index, "objects").values()) { var x = Tree.map(o); String h = Tree.text(x, "hash"); if (!h.matches("[0-9a-f]{40}")) throw new IOException("The list of sounds is broken"); String p = h.substring(0, 2) + "/" + h; out.put(h, new Net.Job(ASSETS + p, root.resolve("assets/objects").resolve(p), h, Tree.number(x, "size"))); }
		return new ArrayList<>(out.values());
	}
	private Net.Job client() { var c = Tree.map(Tree.map(vanilla, "downloads"), "client"); return new Net.Job(Tree.text(c, "url"), version().resolve("client.jar"), Tree.text(c, "sha1"), Tree.number(c, "size")); }
	/** Mojang's own Java, so the player does not have to install one. */
	private List<Net.Job> runtime() throws IOException {
		String part = Tree.text(Tree.map(vanilla, "javaVersion"), "component"), sys = system().equals("windows") ? arm() ? "windows-arm64" : "windows-x64" : system().equals("osx") ? arm() ? "mac-os-arm64" : "mac-os" : "linux";
		if (!part.matches("[a-z0-9-]+")) throw new IOException("Mojang does not say which Java this needs");
		Path to = root.resolve("java").resolve(part), list = root.resolve("java").resolve(part + ".json");
		java = to.resolve(system().equals("windows") ? "bin/javaw.exe" : system().equals("osx") ? "jre.bundle/Contents/Home/bin/java" : "bin/java");
		Map<String, Object> files;
		if (Files.exists(list)) files = Tree.read(Files.readString(list));
		else {
			var found = Tree.list(Tree.map(Tree.read(Net.text(JAVA)), sys), part);
			if (found.isEmpty()) throw new IOException("Mojang has no Java for this computer");
			var m = Tree.map(Tree.map(found.get(0)), "manifest");
			files = kept(list, Tree.text(m, "url"), Tree.text(m, "sha1"));
		}
		List<Net.Job> out = new ArrayList<>();
		for (var e : Tree.map(files, "files").entrySet()) {
			var f = Tree.map(e.getValue()); Path at = safe(to, e.getKey()); String type = Tree.text(f, "type");
			if (type.equals("directory")) Files.createDirectories(at);
			else if (type.equals("link")) { if (!Files.exists(at, LinkOption.NOFOLLOW_LINKS)) { Path goal = Path.of(Tree.text(f, "target")); if (!at.getParent().resolve(goal).normalize().startsWith(to)) throw new IOException("A list wants to write outside of its folder."); Files.createDirectories(at.getParent()); Files.createSymbolicLink(at, goal); } }
			else { var r = Tree.map(Tree.map(f, "downloads"), "raw"); out.add(new Net.Job(Tree.text(r, "url"), at, Tree.text(r, "sha1"), Tree.number(r, "size"))); if (Tree.text(f, "executable").equals("true")) marks.add(at); }
		}
		return out;
	}

	// ---------- getting ready ----------

	/** Every file, and which are missing. */
	List<Net.Job> missing() throws IOException {
		progress.what = "Looking what is needed";
		lists();
		List<Net.Job> all = new ArrayList<>(libraries());
		all.add(client()); all.addAll(runtime()); all.addAll(assets());
		List<Net.Job> out = new ArrayList<>();
		for (Net.Job j : all) { if (progress.stop.get()) throw new IOException("Stopped"); if (!Net.fine(j, careful)) out.add(j); }
		return out;
	}
	void prepare() throws IOException {
		var need = missing();
		long all = 0; for (Net.Job j : need) all += j.size();
		progress.done.set(0); progress.all = all;
		if (!need.isEmpty()) {
			progress.what = "Downloading Minecraft " + pack.game();
			long free = Files.getFileStore(root).getUsableSpace();
			if (free < all + 200_000_000L) throw new IOException("The disk is too full. " + (all >> 20) + " MB are needed.");
			Net.load(need, progress.done, progress.stop);
		}
		for (Path p : marks) p.toFile().setExecutable(true, false);
		warm();
		progress.what = "Getting TheClient " + pack.version() + " ready";
		Files.createDirectories(folder());
		mods = pack.unpack(root.resolve("versions").resolve(pack.version()).resolve("mods"), folder());
		Files.createDirectories(mark().getParent());
		Files.writeString(mark(), "");
	}

	/**
	 * Java starts faster when it finds its own classes already sorted in a file, and our file for the game can only be built on top of that one.
	 * Mojang's Java comes without it, so it is made here once. It takes about a second.
	 */
	private void warm() {
		try {
			Path home = java.getParent().getParent(), at = home.resolve(system().equals("windows") ? "bin/server" : "lib/server"), old = folder().resolve("theclient-start.jsa");
			if (!Files.isDirectory(at) || Files.exists(at.resolve("classes_coh.jsa"))) return;
			progress.what = "Teaching Java to start faster";
			Process p = new ProcessBuilder(java.toString(), "-XX:+UseCompactObjectHeaders", "-Xshare:dump").directory(root.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
			if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); p.waitFor(5, TimeUnit.SECONDS); Files.deleteIfExists(at.resolve("classes_coh.jsa")); }
			// one that was built on something else is of no use
			Files.deleteIfExists(old);
		} catch (IOException e) { System.err.println("Java starts as fast as before: " + e.getMessage()); }
		catch (InterruptedException e) { Thread.currentThread().interrupt(); }
	}

	// ---------- starting ----------

	/** How the game's memory is used, in megabytes. Java takes what it needs and gives the rest back, and the system's own memory keeps less leftovers than the one that comes with the game. */
	static List<String> speed(int memory, int cores) {
		List<String> out = new ArrayList<>(List.of("-XX:+IgnoreUnrecognizedVMOptions", "-Xms256M", "-Xmx" + memory + "M", "-XX:+UnlockExperimentalVMOptions", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=25", "-Dorg.lwjgl.system.allocator=system"));
		if (cores >= 12 && memory >= 6144) out.add("-XX:+UseZGC"); else out.addAll(List.of("-XX:+UseG1GC", "-XX:MaxGCPauseMillis=40", "-XX:G1NewSizePercent=20", "-XX:G1ReservePercent=15"));
		out.addAll(List.of("-XX:+UseCompactObjectHeaders", "-XX:+UseStringDeduplication", "-XX:+ExplicitGCInvokesConcurrent", "-XX:+AutoCreateSharedArchive", "-XX:SharedArchiveFile=theclient-start.jsa"));
		return out;
	}
	private static void words(List<String> out, List<Object> from, Map<String, String> fill) {
		for (Object o : from) {
			if (o instanceof String s) { out.add(fill(s, fill)); continue; }
			var m = Tree.map(o);
			if (m.isEmpty() || Tree.list(m, "rules").stream().anyMatch(r -> !Tree.map(Tree.map(r), "features").isEmpty()) || !allowed(Tree.list(m, "rules"), system())) continue;
			Object v = m.get("value");
			if (v instanceof String s) out.add(fill(s, fill)); else for (Object x : Tree.list(v)) out.add(fill(x.toString(), fill));
		}
	}
	static String fill(String s, Map<String, String> with) { for (var e : with.entrySet()) s = s.replace("${" + e.getKey() + "}", e.getValue()); return s; }
	List<String> command(Account who, int memory) throws IOException {
		String line = File.pathSeparator;
		StringBuilder jars = new StringBuilder();
		for (Net.Job j : libraries()) jars.append(jars.isEmpty() ? "" : line).append(j.file());
		Path natives = version().resolve("natives");
		Files.createDirectories(natives);
		Map<String, String> fill = new LinkedHashMap<>();
		fill.put("natives_directory", natives.toString()); fill.put("launcher_name", "TheClient"); fill.put("launcher_version", Main.VERSION); fill.put("classpath", jars.toString()); fill.put("classpath_separator", line); fill.put("library_directory", root.resolve("libraries").toString());
		fill.put("auth_player_name", who.name); fill.put("auth_uuid", who.id); fill.put("auth_access_token", who.key); fill.put("auth_xuid", ""); fill.put("clientid", ""); fill.put("user_type", "msa"); fill.put("user_properties", "{}");
		fill.put("version_name", "TheClient " + pack.version()); fill.put("version_type", "TheClient"); fill.put("game_directory", folder().toString()); fill.put("assets_root", root.resolve("assets").toString()); fill.put("assets_index_name", Tree.text(Tree.map(vanilla, "assetIndex"), "id"));
		List<String> out = new ArrayList<>();
		out.add(java.toString());
		out.addAll(speed(memory, Runtime.getRuntime().availableProcessors()));
		words(out, Tree.list(Tree.map(vanilla, "arguments"), "jvm"), fill);
		words(out, Tree.list(Tree.map(fabric, "arguments"), "jvm"), fill);
		// the version's own mods stay out of the player's mods folder, so versions never mix
		out.add("-Dtheclient.launcher=" + Main.VERSION);
		// Minecraft itself is not in the list of libraries: it has a very long list of its files inside, and Java needs over a minute to read that when it makes its file for faster starts
		out.add("-Dfabric.gameJarPath.client=" + client().file());
		out.add("-Dfabric.addMods=" + String.join(line, mods.stream().map(Path::toString).toList()));
		if (plain) { Path none = root.resolve("no-mods"); Files.createDirectories(none); out.add("-Dfabric.modsFolder=" + none); }
		out.add(Tree.text(fabric, "mainClass"));
		words(out, Tree.list(Tree.map(vanilla, "arguments"), "game"), fill);
		words(out, Tree.list(Tree.map(fabric, "arguments"), "game"), fill);
		return out;
	}
	Path log() { return folder().resolve("logs/launcher.txt"); }
	Process start(Account who, int memory) throws IOException {
		Files.createDirectories(log().getParent());
		// the key of the account only goes to the game, never into a file
		return new ProcessBuilder(command(who, memory)).directory(folder().toFile()).redirectErrorStream(true).redirectOutput(log().toFile()).start();
	}
}