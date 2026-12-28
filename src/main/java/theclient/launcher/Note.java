package theclient.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import theclient.core.News;

/** What is new in one version. It comes with the list of versions, so a new version needs no new launcher. */
record Note(String version, String title, List<String> lines) {
	/** The news that came with the launcher, for the first start and for older versions. */
	private static List<Note> own() { List<Note> out = new ArrayList<>(); for (News n : News.ALL) out.add(new Note(n.version, n.title, n.lines.stream().map(l -> l[1]).toList())); return out; }
	private static String cut(String s, int most) { return s.length() <= most ? s : s.substring(0, most) + "..."; }
	/** Reads {"versions":[{"version":"1.0.0","news":{"title":"...","lines":["..."]}}]}. Versions without news are left out. */
	static List<Note> read(Map<String, Object> list) {
		List<Note> out = new ArrayList<>();
		for (Object o : Tree.list(list, "versions")) {
			var v = Tree.map(o); var n = Tree.map(v, "news"); String version = Tree.text(v, "version"), title = Tree.text(n, "title");
			if (title.isEmpty() || !version.matches("[0-9]+(\\.[0-9]+){1,3}")) continue;
			List<String> lines = new ArrayList<>();
			for (Object l : Tree.list(n, "lines")) if (l instanceof String s && lines.size() < 40) lines.add(cut(s, 400));
			out.add(new Note(version, cut(title, 80), List.copyOf(lines)));
		}
		return out;
	}
	/** Loaded news win over our own. Newest first. */
	static List<Note> with(List<Note> loaded) {
		List<Note> out = new ArrayList<>(loaded);
		for (Note n : own()) if (loaded.stream().noneMatch(m -> m.version.equals(n.version))) out.add(n);
		out.sort((a, b) -> Pack.NEWEST.compare(a.version, b.version));
		return List.copyOf(out);
	}
	static List<Note> saved(Path file) { try { return with(Files.exists(file) ? read(Tree.read(Files.readString(file))) : List.of()); } catch (IOException e) { return with(List.of()); } }
	static void save(Path file, List<Note> notes) throws IOException {
		List<Object> all = new ArrayList<>();
		for (Note n : notes) { Map<String, Object> v = new LinkedHashMap<>(), t = new LinkedHashMap<>(); t.put("title", n.title); t.put("lines", new ArrayList<Object>(n.lines)); v.put("version", n.version); v.put("news", t); all.add(v); }
		Map<String, Object> m = new LinkedHashMap<>(); m.put("versions", all);
		Path half = file.resolveSibling(file.getFileName() + ".part"); Files.writeString(half, Json.write(m)); Files.move(half, file, StandardCopyOption.REPLACE_EXISTING);
	}
}