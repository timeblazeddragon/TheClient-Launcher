package theclient.launcher;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.swing.SwingUtilities;
import theclient.core.Mail;
import theclient.core.Wire;

/** Everything beside Home. Each page is one long sheet that can be scrolled. */
final class Pages {
	/** Gold for the launcher, and the colors of the client's menus. */
	private static final int[] COLORS = {Home.GOLD, 0x5DDCFF, 0xB8A2FF, 0xFF8FC4, 0xA9EC5A, 0xFFB44F, 0xFF8D7D};
	private static final String[] KINDS = {"Worlds", "Settings", "Resource packs", "Mods", "Pictures"};
	private final View v;
	private final Home home;
	private int scroll, most, x, y, w;
	Specs specs;
	List<Other> others;
	private Other from;
	private final Set<String> want = new LinkedHashSet<>();
	Pages(View v) { this.v = v; home = v.home; }

	void scroll(int by) { scroll = Math.max(0, Math.min(most, scroll + by)); }
	/** Who gets the picture that is picked next, or empty. */
	private String share = "";
	void open(String page) {
		scroll = 0; lines = -1; if (!page.equals("Pictures")) share = "";
		if (page.equals("Pictures")) v.shots.look(home.game().resolve("screenshots"));
		if (!page.equals("Settings")) return;
		String game = home.packs.isEmpty() ? "26.3" : home.packs.get(v.pick).game();
		if (specs == null) v.run(() -> { Specs s = Specs.look(); SwingUtilities.invokeLater(() -> { specs = s; v.repaint(); }); });
		v.run(() -> { List<Other> o = Other.all(game); SwingUtilities.invokeLater(() -> { others = o; v.repaint(); }); });
	}
	void draw(Graphics2D g, int x, int top, int w, int h) {
		this.x = x; this.w = w; Friends.Row friend = v.friends.row(v.chat); boolean chat = v.page.equals("Chat"); String title = v.page.equals("Copy") && from != null ? "Copy from " + from.name() : v.page.equals("Chat") ? friend == null ? "Friends" : friend.name() : v.page;
		View.text(g, View.fit(g, title, 28, true, w - 140), x, top + 28, 28, true, View.INK);
		if (v.page.equals("Pictures") && !share.isEmpty()) { String to = share; v.right(g, "Back", x + w, top, false, () -> v.chat(to)); }
		else if (v.page.equals("Pictures")) v.right(g, "Open folder", x + w, top, false, () -> v.folder(home.game().resolve("screenshots")));
		if (v.page.equals("Copy")) v.right(g, "Back", x + w, top, false, () -> v.go("Settings"));
		if (chat) {
			v.right(g, "Back", x + w, top, false, () -> v.go("Friends"));
			Runnable send = () -> { if (!v.typed().isBlank() && v.friends.state() == Friends.State.ON) { v.friends.write(v.chat, v.typed()); v.clear(); } };
			v.input(g, "chat " + v.chat, v.friends.state() == Friends.State.GAME ? "Minecraft is running, so write there" : "Write something", x, top + h - 38, w - 184, send); v.button(g, "Picture", x + w - 174, top + h - 36, 82, false, () -> { if (v.friends.state() != Friends.State.ON) return; share = v.chat; v.go("Pictures"); }); v.button(g, "Send", x + w - 82, top + h - 36, 82, true, send);
			int left = Wire.TEXT - v.typed().length(); if (left < 60) View.text(g, left + " left", x + w - 252, top + h - 13, 13, false, View.MUTED);
		}
		int area = h - (chat ? 98 : 48); Rectangle sight = new Rectangle(x, top + 48, w, area);
		var old = g.getClip(); g.clip(sight); v.sight = sight;
		scroll = Math.min(scroll, most); y = sight.y - scroll;
		switch (v.page) { case "News" -> news(g); case "Pictures" -> pictures(g, sight); case "Friends" -> friends(g); case "Versions" -> versions(g); case "Chat" -> chat(g, sight); case "Copy" -> copy(g); default -> settings(g); }
		most = Math.max(0, y + scroll - sight.y - area); g.setClip(old); v.sight = null;
		if (most > 0) { int bar = Math.max(30, area * area / (area + most)); g.setColor(new Color(0x4A4580)); g.fill(new RoundRectangle2D.Double(x + w + 8, sight.y + (area - bar) * (scroll / (double) most), 6, bar, 6, 6)); }
	}
	/** Begins a box of this height. */
	private void box(Graphics2D g, String title, int height) { View.plate(g, x, y, w, height, View.SOLID); if (!title.isEmpty()) View.text(g, title, x + 16, y + 28, 17, true, View.INK); }
	private void quiet(Graphics2D g, String s) { box(g, "", 56); View.text(g, View.fit(g, s, 15, false, w - 32), x + 16, y + 34, 15, false, View.MUTED); y += 66; }

	private void news(Graphics2D g) {
		for (Note n : home.news) {
			int rows = 0; for (String l : n.lines()) rows += View.wrap(g, l, 14, w - 50).size();
			int height = 48 + rows * 20 + n.lines().size() * 6;
			if (y + height > 0 && y < 5000) {
				box(g, n.version() + ": " + n.title(), height); int at = y + 54;
				for (String l : n.lines()) { g.setColor(v.hue()); g.fillRect(x + 17, at - 8, 5, 5); for (String s : View.wrap(g, l, 14, w - 50)) { View.text(g, s, x + 32, at, 14, false, View.INK); at += 20; } at += 6; }
			}
			y += height + 10;
		}
	}
	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm"), DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.ENGLISH);
	private static String when(Path p) { LocalDateTime t = LocalDateTime.ofInstant(Instant.ofEpochMilli(p.toFile().lastModified()), ZoneId.systemDefault()); LocalDate d = t.toLocalDate(), now = LocalDate.now(); return (d.equals(now) ? "Today" : d.equals(now.minusDays(1)) ? "Yesterday" : DAY.format(d)) + ", " + CLOCK.format(t); }
	private void pictures(Graphics2D g, Rectangle sight) {
		List<Path> all = v.shots.all;
		if (all.isEmpty()) { quiet(g, "No pictures yet. Press F2 in the game to take one."); return; }
		int cols = Math.max(3, w / 300), cw = (w - (cols - 1) * 12) / cols, ch = cw * 9 / 16;
		for (int i = 0; i < all.size(); i++) {
			Path p = all.get(i); int px = x + i % cols * (cw + 12), py = y + i / cols * (ch + 12);
			if (py > sight.y + sight.height || py + ch < sight.y) continue;
			BufferedImage s = v.shots.small(p); var old = g.getClip(); g.clip(new RoundRectangle2D.Double(px, py, cw, ch, 16, 16));
			g.setColor(View.CELL); g.fillRect(px, py, cw, ch); if (s != null) View.cover(g, s, px, py, cw, ch);
			g.setPaint(new java.awt.GradientPaint(0, py + ch - 44, new Color(0, 0, 0, 0), 0, py + ch, new Color(0, 0, 0, 200))); g.fillRect(px, py + ch - 44, cw, 44);
			View.text(g, when(p), px + 12, py + ch - 11, 13, false, View.INK); g.setClip(old);
			if (v.over(px, py, cw, ch)) { g.setColor(v.hue()); g.setStroke(new java.awt.BasicStroke(3)); g.draw(new RoundRectangle2D.Double(px + 1, py + 1, cw - 2, ch - 2, 16, 16)); }
			v.press(px, py, cw, ch, () -> { if (share.isEmpty()) { v.shots.open(p); return; } String to = share; v.friends.share(to, p); v.chat(to); });
		}
		y += (all.size() + cols - 1) / cols * (ch + 12);
	}
	private void friends(Graphics2D g) {
		Friends f = v.friends;
		if (f.state() == Friends.State.NONE) { quiet(g, "Make a TheClient account in the game first. Then your friends show up here."); return; }
		if (f.state() == Friends.State.GAME) { quiet(g, "Minecraft is running, so write to your friends there. You can read along here."); group(g, "Friends", f.rows()); return; }
		box(g, "Add a friend", 104); Runnable ask = () -> { if (!v.typed().isBlank()) { f.add(v.typed()); v.clear(); } };
		v.input(g, "add", "Their username or friend code", x + 16, y + 48, w - 130, ask); v.button(g, "Ask", x + w - 98, y + 50, 82, true, ask); y += 114;
		List<Friends.Row> all = f.rows();
		group(g, "Wants to be your friend", all.stream().filter(r -> r.is() == Mail.Is.ASKS).toList());
		List<Friends.Row> mine = all.stream().filter(r -> r.is() == Mail.Is.FRIEND && !r.group()).toList();
		group(g, "Groups", all.stream().filter(Friends.Row::group).toList());
		if (mine.isEmpty()) quiet(g, f.connected() ? "No friends yet. Type a username above to ask somebody." : "Connecting...");
		group(g, "Online", mine.stream().filter(Friends.Row::here).toList());
		group(g, "Not here", mine.stream().filter(r -> !r.here()).toList());
		group(g, "Asked", all.stream().filter(r -> r.is() == Mail.Is.ASKED).toList());
		if (!mine.isEmpty()) { View.text(g, f.connected() ? "It can take five minutes until a friend who plays shows up as online." : "Connecting...", x + 4, y + 14, 13, false, View.INK); y += 24; }
	}
	private void group(Graphics2D g, String title, List<Friends.Row> some) {
		if (some.isEmpty()) return;
		box(g, title, 46 + some.size() * 56); int at = y + 42;
		for (Friends.Row r : some) {
			View.face(g, r.name(), x + 16, at + 4, 38); int end = x + w - 16; String id = r.id();
			switch (r.is()) {
				case ASKS -> { end = v.right(g, "Decline", end, at + 6, false, () -> v.friends.answer(id, false)) - 8; end = v.right(g, "Accept", end, at + 6, true, () -> v.friends.answer(id, true)); }
				case ASKED -> end = v.right(g, "Take back", end, at + 6, false, () -> v.friends.remove(id));
				default -> { if (v.friends.state() == Friends.State.GAME) { end = v.right(g, r.unread() > 0 ? "Read " + r.unread() + " new" : "Read", end, at + 6, r.unread() > 0, () -> v.chat(id)); break; } boolean sure = v.asks(id); end = v.right(g, r.group() ? sure ? "Really leave" : "Leave" : sure ? "Really remove" : "Remove", end, at + 6, sure, () -> { if (v.twice(id)) { if (r.group()) v.friends.leave(id); else v.friends.remove(id); } }) - 8; end = v.right(g, r.unread() > 0 ? "Read " + r.unread() + " new" : "Write", end, at + 6, r.unread() > 0, () -> v.chat(id)); }
			}
			View.text(g, View.fit(g, r.name(), 15, true, end - x - 80), x + 66, at + 20, 15, true, View.INK);
			String is = r.is() == Mail.Is.ASKS ? r.sure() ? "Says hello" : "Careful, this name may belong to somebody else" : r.is() == Mail.Is.ASKED ? "Has not answered yet" : r.group() ? "Group of " + r.people() : v.friends.state() == Friends.State.GAME ? "" : where(r);
			View.text(g, View.fit(g, is, 13, false, end - x - 80), x + 66, at + 39, 13, false, r.here() ? View.GREEN : View.MUTED); at += 56;
		}
		y += 56 + some.size() * 56;
	}
	private static String where(Friends.Row r) { return switch (r.state()) { case "host" -> "Playing in \"" + r.world() + "\", you can join in the game"; case "world" -> "In a world"; case "server" -> "On a server"; case "menu" -> "In the lobby"; default -> "Offline"; }; }
	/** How many lines there were, so new ones scroll into sight. */
	private int lines;
	private void chat(Graphics2D g, Rectangle sight) {
		List<Friends.Line> all = v.friends.lines(); int start = y, most = (int) (w * .7);
		if (all.isEmpty()) quiet(g, "Nothing here yet. Your friend gets your message even when they are offline.");
		Friends.Row who = v.friends.row(v.chat);
		if (who != null && !who.known().isEmpty()) for (String s : View.wrap(g, who.known(), 13, w - 8)) { View.text(g, s, x + 4, y + 14, 13, false, View.MUTED); y += 20; }
		String day = "";
		for (Friends.Line l : all) {
			LocalDateTime t = LocalDateTime.ofInstant(Instant.ofEpochMilli(l.time()), ZoneId.systemDefault()); String d = DAY.format(t);
			if (!d.equals(day)) { day = d; String s = t.toLocalDate().equals(LocalDate.now()) ? "Today" : d; View.text(g, s, x + (w - View.wide(g, s, 13, false)) / 2, y + 16, 13, false, View.INK); y += 28; }
			if (!l.from().isEmpty()) { View.text(g, l.from(), x + 4, y + 13, 13, true, v.hue()); y += 20; }
			if (l.picture() != null) {
				int pw = Math.min(420, most), ph = pw * 9 / 16, px = l.mine() ? x + w - pw : x; Path p = l.picture();
				if (y + ph > sight.y && y < sight.y + sight.height) {
					BufferedImage s = v.shots.small(p); var old = g.getClip(); g.clip(new RoundRectangle2D.Double(px, y, pw, ph, 16, 16));
					g.setColor(View.CELL); g.fillRect(px, y, pw, ph); if (s != null) View.cover(g, s, px, y, pw, ph);
					g.setPaint(new java.awt.GradientPaint(0, y + ph - 44, new Color(0, 0, 0, 0), 0, y + ph, new Color(0, 0, 0, 200))); g.fillRect(px, y + ph - 44, pw, 44);
					View.text(g, CLOCK.format(t) + (l.waits() ? ", not received yet" : ""), px + 14, y + ph - 11, 12, false, View.INK); g.setClip(old);
					v.press(px, y, pw, ph, () -> v.shots.open(p));
				}
				y += ph + 8; continue;
			}
			List<String> rows = View.wrap(g, l.text(), 15, most - 28); int bw = 0; for (String s : rows) bw = Math.max(bw, View.wide(g, s, 15, false));
			String low = CLOCK.format(t) + (l.waits() ? ", not received yet" : ""); bw = Math.min(most, Math.max(bw, View.wide(g, low, 12, false)) + 28); int bh = 30 + rows.size() * 20, bx = l.mine() ? x + w - bw : x;
			if (y + bh > sight.y && y < sight.y + sight.height) {
				View.plate(g, bx, y, bw, bh, l.mine() ? new Color(0x3A3570) : View.SOLID);
				for (int i = 0; i < rows.size(); i++) View.text(g, rows.get(i), bx + 14, y + 23 + i * 20, 15, false, View.INK);
				View.text(g, low, bx + 14, y + bh - 9, 12, false, View.MUTED);
			}
			y += bh + 8;
		}
		if (all.size() != lines) { lines = all.size(); scroll = Math.max(0, y - start - sight.height); v.repaint(); }
	}
	private void versions(Graphics2D g) {
		int n = Math.max(1, home.packs.size()); box(g, "Java", 94 + n * 50); int at = y + 40;
		if (home.packs.isEmpty()) View.line(g, x + 16, at, "No version yet", "It is loaded as soon as there is internet.");
		for (int i = 0; i < home.packs.size(); i++) {
			Pack p = home.packs.get(i); int k = i; boolean now = i == v.pick;
			View.line(g, x + 16, at, "TheClient " + p.version(), "Minecraft " + p.game() + (i == 0 ? ", always the newest" : ""));
			v.right(g, now ? "Picked" : "Pick", x + w - 16, at + 6, now, now ? null : () -> { if (!v.busy()) v.choose(k); }); at += 50;
		}
		v.button(g, "Add a version from a file", x + 16, at + 6, false, v::add); y += 104 + n * 50;
		String[] names = {"26.2", "1.21.11", "1.12.2", "1.8.8"}; box(g, "Eaglercraft", 48 + 4 * 50 + 26); at = y + 40;
		for (String s : names) { View.line(g, x + 16, at, "Minecraft " + s, "Coming later"); Lantern.draw(g, x + w - 48, at + 6, 32, 0, 0); at += 50; }
		View.text(g, "These will run without Java and also work without internet.", x + 16, at + 16, 13, false, View.MUTED); y += 48 + 4 * 50 + 36;
	}
	private void settings(Graphics2D g) {
		int end = x + w - 16; Specs s = specs;
		box(g, "Your PC", 168); String[] a = {"Processor", "Memory", "Graphics", "Screen"}; int cw = (w - 32 - 24) / 4;
		for (int i = 0; i < 4; i++) {
			int cx = x + 16 + i * (cw + 8); View.plate(g, cx, y + 42, cw, 54, View.CELL); View.text(g, a[i], cx + 11, y + 62, 13, false, View.MUTED);
			String t = s == null ? "..." : switch (i) { case 0 -> s.processor().isEmpty() ? s.cores() + " threads" : s.processor(); case 1 -> s.gigabytes() + " GB"; case 2 -> s.graphics().isEmpty() ? "Unknown" : Specs.tidy(s.graphics()); default -> s.screen().isEmpty() ? "Unknown" : s.screen(); };
			View.text(g, View.fit(g, t, 14, true, cw - 20), cx + 11, y + 83, 14, true, View.INK);
		}
		View.line(g, x + 16, y + 106, "Best for this PC", s == null ? "Looking..." : s.line());
		if (s != null) v.right(g, home.tune ? "Set at the next start" : "Use these", end, y + 114, !home.tune, () -> { home.tune = !home.tune; if (home.tune) home.memory = s.megabytes(); home.save(); });
		y += 178;
		box(g, "Launcher", 296); int at = y + 40;
		View.line(g, x + 16, at, "Theme color", "The same as in the client. Changing one changes both.");
		for (int i = 0; i < COLORS.length; i++) { int c = COLORS[i], cx = end - (COLORS.length - i) * 34 + 6; g.setColor(new Color(c)); g.fillOval(cx, at + 9, 28, 28); if (home.color == c) { g.setColor(Color.WHITE); g.setStroke(new java.awt.BasicStroke(3)); g.drawOval(cx + 1, at + 10, 26, 26); } v.press(cx, at + 9, 28, 28, () -> v.color(c)); }
		at += 50; View.line(g, x + 16, at, "Memory for the game", v.gigabytes() + ". More only helps with many mods."); v.button(g, "-", end - 78, at + 6, 36, false, () -> v.memory(-512)); v.button(g, "+", end - 36, at + 6, 36, false, () -> v.memory(512));
		at += 50; View.line(g, x + 16, at, "Sounds", "Small notes for clicks"); v.toggle(g, end, at + 10, home.sounds, () -> { home.sounds = v.tones.on = !home.sounds; home.save(); });
		at += 50; View.line(g, x + 16, at, "Hide the launcher while you play", "It comes back when you close the game"); v.toggle(g, end, at + 10, home.hide, () -> { home.hide = !home.hide; home.save(); });
		at += 50; View.line(g, x + 16, at, "Load new versions by itself", "When the launcher starts"); v.toggle(g, end, at + 10, home.update, () -> { home.update = !home.update; home.save(); });
		y += 306;
		int n = others == null || others.isEmpty() ? 1 : others.size(); box(g, "Copy your stuff from another launcher", 70 + n * 50); at = y + 40;
		if (others == null || others.isEmpty()) View.line(g, x + 16, at, others == null ? "Looking..." : "No other launcher found", others == null ? "" : "It looks for Minecraft, Modrinth, Prism and CurseForge.");
		else for (Other o : others) { View.line(g, x + 16, at, View.fit(g, o.name(), 15, true, w - 240), o.line()); v.right(g, "Choose what to copy", end, at + 6, false, () -> { from = o; want.clear(); for (String k : KINDS) if (count(o, k) > 0 && !k.equals("Settings")) want.add(k); v.go("Copy"); }); at += 50; }
		View.text(g, "It only copies. Nothing in the other launcher changes.", x + 16, y + 52 + n * 50, 13, false, View.MUTED); y += 80 + n * 50;
		box(g, "Help", 90); int bx = x + 16; Path game = home.game();
		bx += 8 + v.button(g, "Repair files", bx, y + 42, false, v::repair); bx += 8 + v.button(g, "Open the log", bx, y + 42, false, () -> v.folder(game.resolve("logs/launcher.txt"))); v.button(g, "Game folder", bx, y + 42, false, () -> v.folder(game));
		View.text(g, "Launcher " + Main.VERSION, end - View.wide(g, "Launcher " + Main.VERSION, 13, false), y + 64, 13, false, View.MUTED); y += 90;
	}
	private static int count(Other o, String kind) { return switch (kind) { case "Worlds" -> o.worlds().size(); case "Settings" -> o.settings() || o.servers() ? 1 : 0; case "Resource packs" -> o.packs().size(); case "Mods" -> o.mods().size(); default -> o.pictures().size(); }; }
	private void copy(Graphics2D g) {
		if (from == null) { v.go("Settings"); return; }
		box(g, "What do you want?", 48 + KINDS.length * 50); int at = y + 40;
		for (String k : KINDS) {
			int n = count(from, k);
			String low = switch (k) { case "Settings" -> n == 0 ? "None there" : "Controls, video and your server list. Your old file is kept as options-before.txt."; case "Mods" -> n == 0 ? "None there that say they work with this Minecraft" : n + " that say they work with this Minecraft"; default -> n == 0 ? "None there" : "" + n; };
			View.line(g, x + 16, at, k, low); if (n > 0) v.toggle(g, x + w - 16, at + 10, want.contains(k), () -> { if (!want.remove(k)) want.add(k); }); at += 50;
		}
		y += 58 + KINDS.length * 50;
		v.button(g, "Copy now", x, y, true, () -> { if (want.isEmpty()) v.message("Pick something first."); else v.copy(from, Set.copyOf(want)); });
		View.text(g, "What you have here already is not replaced, only the settings.", x + 120, y + 22, 13, false, View.MUTED); y += 44;
	}
}
