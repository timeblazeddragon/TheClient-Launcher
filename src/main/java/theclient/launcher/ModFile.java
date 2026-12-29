package theclient.launcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** A mod of the player: its name, and whether it is made for a version of Minecraft. */
record ModFile(Path file, String id, String name, String version, List<String> wants) {
	static ModFile read(Path file) {
		try (ZipFile z = new ZipFile(file.toFile())) {
			ZipEntry e = z.getEntry("fabric.mod.json");
			if (e == null || e.getSize() > 1 << 20) return null;
			var m = Tree.read(new String(z.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8));
			Object o = Tree.map(m, "depends").get("minecraft"); List<String> wants = new ArrayList<>();
			if (o instanceof String s) wants.add(s); else for (Object x : Tree.list(o)) wants.add(x.toString());
			String id = Tree.text(m, "id"), name = Tree.text(m, "name");
			return new ModFile(file, id, name.isEmpty() ? id : name, Tree.text(m, "version"), wants);
		} catch (IOException | RuntimeException e) { return null; }
	}
	static List<ModFile> all(Path folder) {
		List<ModFile> out = new ArrayList<>();
		if (Files.isDirectory(folder)) try (var s = Files.list(folder)) { for (Path p : s.filter(f -> f.toString().endsWith(".jar")).sorted().toList()) { ModFile m = read(p); if (m != null) out.add(m); } } catch (IOException e) { /* then none */ }
		return out;
	}
	/** Whether the mod says that it works with this Minecraft. A mod that says nothing is not trusted. */
	boolean fits(String game) { return wants.stream().anyMatch(w -> { for (String t : w.trim().split("\\s+")) if (!one(t, game)) return false; return !w.isBlank(); }); }
	private static int[] parts(String v) { String[] p = v.replaceAll("[-+].*", "").split("\\."); int[] out = new int[3]; for (int i = 0; i < 3 && i < p.length; i++) try { out[i] = Integer.parseInt(p[i]); } catch (NumberFormatException e) { break; } return out; }
	private static boolean one(String t, String game) {
		if (t.equals("*")) return true;
		String v = t.replaceFirst("^[<>=~^]+", ""), sign = t.substring(0, t.length() - v.length());
		int[] a = parts(game), b = parts(v); int d = java.util.Arrays.compare(a, b);
		return switch (sign) {
			case ">=" -> d >= 0; case ">" -> d > 0; case "<=" -> d <= 0; case "<" -> d < 0;
			case "~" -> d >= 0 && a[0] == b[0] && a[1] == b[1]; case "^" -> d >= 0 && a[0] == b[0];
			default -> v.matches(".*\\.[x*]") ? (game + ".").startsWith(v.substring(0, v.length() - 1)) : d == 0;
		};
	}
}
