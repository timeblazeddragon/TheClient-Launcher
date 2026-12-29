package theclient.launcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/** Why the game stopped, as well as it can be told: the likely mod, or too little memory. */
record Crash(String title, String why, ModFile mod, boolean memory, String report) {
	private static final Pattern FRAME = Pattern.compile("\\bat (?:[\\w.-]+/+)?([\\w.$]+)\\.([\\w$<>]+)\\(");
	private static String text(Path p) { try { byte[] b = Files.readAllBytes(p); int most = 2_000_000; return new String(b, Math.max(0, b.length - most), Math.min(most, b.length), StandardCharsets.UTF_8); } catch (IOException e) { return ""; } }

	/** Looks for the report of a game that began at this time. */
	static Crash look(Path game, Path log, long since, String version) {
		String report = "";
		Path folder = game.resolve("crash-reports");
		if (Files.isDirectory(folder)) try (var s = Files.list(folder)) {
			Path newest = s.filter(p -> p.toString().endsWith(".txt") && p.toFile().lastModified() >= since).max((a, b) -> Long.compare(a.toFile().lastModified(), b.toFile().lastModified())).orElse(null);
			if (newest != null) report = text(newest);
		} catch (IOException e) { /* then only the log */ }
		return read(report, text(log), ModFile.all(game.resolve("mods")), version);
	}
	static Crash read(String report, String log, List<ModFile> mods, String version) {
		String all = report.isEmpty() ? log : report;
		if ((report + log).contains("java.lang.OutOfMemoryError")) return new Crash("Minecraft ran out of memory", "Give it a bit more memory and try again.", null, true, all);
		if (log.contains("Incompatible mods found") || log.contains("Some of your mods are incompatible")) {
			for (ModFile m : mods) if (!m.fits(version) && names(log, m)) return blame(m, version, all);
			String line = log.lines().map(String::strip).filter(l -> l.startsWith("- ")).findFirst().orElse("");
			return new Crash("Some mods do not fit together", line.isEmpty() ? "One of them needs another version." : line.substring(2), mods.stream().filter(m -> names(line, m)).findFirst().orElse(null), false, all);
		}
		int end = all.indexOf("-- System Details --");
		ModFile m = guilty(end < 0 ? all : all.substring(0, end), mods);
		return m != null ? blame(m, version, all) : new Crash("Minecraft crashed", report.isEmpty() ? "It left no report. The log may show more." : "None of your own mods looks guilty.", null, false, all);
	}
	private static boolean names(String s, ModFile m) { return s.contains("'" + m.name() + "'") || s.contains("(" + m.id() + ")"); }
	private static Crash blame(ModFile m, String version, String all) { return new Crash("Minecraft crashed", "The mod " + m.name() + " " + m.version() + " probably caused it." + (m.fits(version) ? "" : " It does not say that it works with Minecraft " + version + "."), m, false, all); }
	/** The first line of the crash that belongs to a mod of the player. */
	private static ModFile guilty(String s, List<ModFile> mods) {
		if (mods.isEmpty()) return null;
		java.util.Set<String> seen = new java.util.HashSet<>();
		for (Matcher f = FRAME.matcher(s); f.find() && seen.size() < 400; ) {
			if (!seen.add(f.group(1) + "." + f.group(2))) continue;
			for (ModFile m : mods) {
				// what a mod has put into the game itself carries its name
				if (!m.id().isEmpty() && f.group(2).contains("$" + m.id().replace('-', '_') + "$") || f.group(2).contains("$" + m.id() + "$")) return m;
				if (f.group(1).startsWith("net.minecraft.") || f.group(1).startsWith("java.")) continue;
				try (ZipFile z = new ZipFile(m.file().toFile())) { if (z.getEntry(f.group(1).replace('.', '/') + ".class") != null) return m; } catch (IOException e) { /* the next one */ }
			}
		}
		return null;
	}
}
