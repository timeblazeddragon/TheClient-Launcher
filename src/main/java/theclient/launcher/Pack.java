package theclient.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** One version of TheClient, stored as the same .mrpack file other launchers use. */
record Pack(String version, String game, String loader, Path file) {
	/** Newest first. */
	static final Comparator<String> NEWEST = (a, b) -> {
		String[] x = a.split("[^0-9]+"), y = b.split("[^0-9]+");
		for (int i = 0; i < Math.max(x.length, y.length); i++) { int d = Integer.compare(part(y, i), part(x, i)); if (d != 0) return d; }
		return b.compareTo(a);
	};
	private static int part(String[] p, int i) { try { return i < p.length ? Integer.parseInt(p[i]) : 0; } catch (NumberFormatException e) { return 0; } }

	static Pack read(Path file) throws IOException {
		try (ZipFile z = new ZipFile(file.toFile())) {
			ZipEntry e = z.getEntry("modrinth.index.json");
			if (e == null) throw new IOException("This file is not a version of TheClient.");
			var m = Tree.read(new String(z.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8));
			var needs = Tree.map(m, "dependencies");
			String version = Tree.text(m, "versionId"), game = Tree.text(needs, "minecraft"), loader = Tree.text(needs, "fabric-loader");
			// these become names of folders
			for (String s : new String[] {version, game, loader}) if (!s.matches("[0-9A-Za-z][0-9A-Za-z.+_-]{0,60}")) throw new IOException("This file is not a version of TheClient.");
			if (!Tree.text(m, "name").equals("TheClient") || z.getEntry("overrides/mods/theclient.jar") == null) throw new IOException("This file is not a version of TheClient.");
			return new Pack(version, game, loader, file);
		}
	}
	/** Every version in a folder, newest first. Broken files are left out. */
	static List<Pack> all(Path folder) throws IOException {
		List<Pack> out = new ArrayList<>();
		if (Files.isDirectory(folder)) try (var s = Files.list(folder)) {
			for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".mrpack")).sorted()::iterator) try { out.add(read(p)); } catch (IOException e) { System.err.println(p + ": " + e.getMessage()); }
		}
		out.sort((a, b) -> NEWEST.compare(a.version, b.version));
		return out;
	}
	/** Unpacks the mods next to the version and everything else into the game's folder, where the player's own files win. Returns the mods. */
	List<Path> unpack(Path mods, Path game) throws IOException {
		List<Path> out = new ArrayList<>();
		try (ZipFile z = new ZipFile(file.toFile())) {
			for (var all = z.entries(); all.hasMoreElements(); ) {
				ZipEntry e = all.nextElement();
				if (e.isDirectory() || !e.getName().startsWith("overrides/")) continue;
				String name = e.getName().substring(10);
				boolean mod = name.matches("mods/[^/\\\\]+\\.jar");
				Path root = mod ? mods : game, to = root.resolve(mod ? name.substring(5) : name).normalize();
				if (!to.startsWith(root)) throw new IOException("This version wants to write outside of its folder.");
				if (mod) out.add(to);
				if (Files.exists(to) && (!mod || Files.size(to) == e.getSize() && crc(to) == e.getCrc())) continue;
				Files.createDirectories(to.getParent());
				try (InputStream in = z.getInputStream(e)) { Files.copy(in, to, StandardCopyOption.REPLACE_EXISTING); }
			}
		}
		return out;
	}
	private static long crc(Path p) throws IOException { var c = new java.util.zip.CRC32(); c.update(Files.readAllBytes(p)); return c.getValue(); }
}