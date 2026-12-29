package theclient.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Worlds and other things that lie in another launcher. They are only read and copied, never changed there. */
record Other(String name, Path folder, List<Path> worlds, List<Path> packs, List<ModFile> mods, List<Path> pictures, boolean settings, boolean servers) {
	private static List<Path> list(Path p, java.util.function.Predicate<Path> want) { if (!Files.isDirectory(p)) return List.of(); try (var s = Files.list(p)) { return s.filter(want).sorted().toList(); } catch (IOException e) { return List.of(); } }
	static Other look(String name, Path folder, String game) {
		return new Other(name, folder, list(folder.resolve("saves"), p -> Files.exists(p.resolve("level.dat"))), list(folder.resolve("resourcepacks"), p -> true),
			ModFile.all(folder.resolve("mods")).stream().filter(m -> m.fits(game) && !m.id().equals("theclient")).toList(), list(folder.resolve("screenshots"), p -> p.toString().endsWith(".png")), Files.exists(folder.resolve("options.txt")), Files.exists(folder.resolve("servers.dat")));
	}
	boolean empty() { return worlds.isEmpty() && packs.isEmpty() && mods.isEmpty() && pictures.isEmpty() && !settings; }
	private static String some(int n, String what) { return n + " " + what + (n == 1 ? "" : "s"); }
	String line() { return some(worlds.size(), "world") + ", " + some(mods.size(), "fitting mod") + ", " + some(packs.size(), "resource pack"); }

	/** Every launcher we know the place of. */
	static List<Other> all(String game) {
		List<Other> out = new ArrayList<>();
		String home = System.getProperty("user.home"), system = Game.system(), data = System.getenv("APPDATA");
		Path apps = system.equals("windows") ? Path.of(data == null ? home + "/AppData/Roaming" : data) : system.equals("osx") ? Path.of(home, "Library/Application Support") : Path.of(home, ".local/share");
		add(out, "Minecraft Launcher", system.equals("windows") ? apps.resolve(".minecraft") : system.equals("osx") ? apps.resolve("minecraft") : Path.of(home, ".minecraft"), game);
		for (Path p : list(apps.resolve("ModrinthApp/profiles"), Files::isDirectory)) add(out, "Modrinth App, " + p.getFileName(), p, game);
		for (Path p : list(apps.resolve("PrismLauncher/instances"), Files::isDirectory)) add(out, "Prism Launcher, " + p.getFileName(), Files.isDirectory(p.resolve(".minecraft")) ? p.resolve(".minecraft") : p.resolve("minecraft"), game);
		for (Path p : list(Path.of(home, "curseforge/minecraft/Instances"), Files::isDirectory)) add(out, "CurseForge, " + p.getFileName(), p, game);
		return out;
	}
	private static void add(List<Other> out, String name, Path p, String game) { if (!Files.isDirectory(p) || out.size() >= 20) return; Other o = look(name, p, game); if (!o.empty()) out.add(o); }

	/** Copies the wanted kinds into our own game folder. What is there already stays. Returns what was done. */
	String copy(Set<String> want, Path to, Game.Progress w) throws IOException {
		List<Path[]> jobs = new ArrayList<>(); int skipped = 0;
		if (want.contains("Worlds")) for (Path p : worlds) jobs.add(new Path[] {p, free(to.resolve("saves"), p.getFileName().toString())});
		List<Path> single = new ArrayList<>();
		if (want.contains("Resource packs")) single.addAll(packs);
		if (want.contains("Mods")) for (ModFile m : mods) single.add(m.file());
		if (want.contains("Pictures")) single.addAll(pictures);
		if (want.contains("Settings") && servers) single.add(folder.resolve("servers.dat"));
		for (Path p : single) { Path t = to.resolve(folder.relativize(p).toString()); if (Files.exists(t)) skipped++; else jobs.add(new Path[] {p, t}); }
		long all = 0; for (Path[] j : jobs) all += size(j[0]);
		w.what = "Copying"; w.all = Math.max(1, all); w.done.set(0);
		Files.createDirectories(to);
		if (Files.getFileStore(to).getUsableSpace() < all + 200_000_000L) throw new IOException("The disk is too full. " + (all >> 20) + " MB are needed.");
		for (Path[] j : jobs) {
			// under another name until it is whole, so half a world never shows up in the game
			Path half = j[1].resolveSibling(j[1].getFileName() + ".copying");
			remove(half); Files.createDirectories(half.getParent());
			try { tree(j[0], half, w); Files.move(half, j[1]); } catch (IOException e) { remove(half); throw e; }
		}
		if (want.contains("Settings") && settings) {
			Path mine = to.resolve("options.txt");
			if (Files.exists(mine)) Files.copy(mine, to.resolve("options-before.txt"), StandardCopyOption.REPLACE_EXISTING);
			Files.copy(folder.resolve("options.txt"), mine, StandardCopyOption.REPLACE_EXISTING);
		}
		return "Everything is copied." + (skipped > 0 ? " " + skipped + " things were there already." : "");
	}
	private static Path free(Path in, String name) { Path p = in.resolve(name); for (int i = 2; Files.exists(p); i++) p = in.resolve(name + " (" + i + ")"); return p; }
	private static long size(Path p) throws IOException { if (!Files.isDirectory(p)) return Files.size(p); try (var s = Files.walk(p)) { long n = 0; for (Path f : (Iterable<Path>) s::iterator) if (Files.isRegularFile(f)) n += Files.size(f); return n; } }
	private static void tree(Path from, Path to, Game.Progress w) throws IOException {
		try (var s = Files.walk(from)) {
			for (Path f : (Iterable<Path>) s::iterator) {
				if (w.stop.get()) throw new IOException("Stopped");
				Path t = from.equals(f) ? to : to.resolve(from.relativize(f).toString());
				if (Files.isDirectory(f)) { Files.createDirectories(t); continue; }
				if (!Files.isRegularFile(f) || f.getFileName().toString().equals("session.lock")) continue;
				Files.copy(f, t); w.done.addAndGet(Files.size(t));
			}
		}
	}
	/** Only ever used for our own half copies. */
	private static void remove(Path p) throws IOException { if (!Files.exists(p)) return; try (var s = Files.walk(p)) { for (Path f : s.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(f); } }
}
