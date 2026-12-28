package theclient.launcher;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.filechooser.FileNameExtensionFilter;

/** The window: pick a portal, press Play. The buttons are where they are in the client. */
final class View extends JPanel {
	private static final Color INK = new Color(0xF3F2FF), MUTED = new Color(0xBCBCE0), STAR = new Color(0xFFD65C), DARK = new Color(0x15142D), PLATE = new Color(18, 22, 42, 225), HOT = new Color(37, 44, 72, 245), CELL = new Color(0x232B4A);
	private static final int M = 18, DOCK = 66, PIXEL = 4;
	private record Hit(int x, int y, int w, int h, Runnable run) { boolean in(int a, int b) { return a >= x && b >= y && a < x + w && b < y + h; } }
	private final List<Hit> hits = new ArrayList<>();
	private final Home home;
	private final Scene scene = new Scene();
	private final long start = System.nanoTime();
	private final Timer timer;
	/** News, Settings or empty. */
	String page = "";
	private int pick, mx = -1, my = -1, scroll, scrollMax;
	private double at, zoom;
	private String message = "";
	private Game.Progress work;
	private boolean running;
	/** The search for updates is over. */
	private volatile boolean looked;
	/** The last game ended with a problem, and the window still says so. */
	private boolean trouble;
	private BufferedImage small;

	View(Home home, boolean live) {
		this.home = home; pick = home.picked(); at = pick;
		setFocusable(true);
		MouseAdapter m = new MouseAdapter() {
			@Override public void mouseMoved(MouseEvent e) { mx = e.getX(); my = e.getY(); repaint(); }
			@Override public void mouseDragged(MouseEvent e) { mouseMoved(e); }
			@Override public void mousePressed(MouseEvent e) { requestFocusInWindow(); for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).in(e.getX(), e.getY())) { hits.get(i).run.run(); repaint(); return; } }
			@Override public void mouseWheelMoved(MouseWheelEvent e) { if (page.isEmpty()) turn(e.getWheelRotation()); else scroll = Math.max(0, Math.min(scrollMax, scroll + e.getWheelRotation() * 40)); repaint(); }
		};
		addMouseListener(m); addMouseMotionListener(m); addMouseWheelListener(m);
		addKeyListener(new KeyAdapter() { @Override public void keyPressed(KeyEvent e) { switch (e.getKeyCode()) { case KeyEvent.VK_LEFT -> turn(-1); case KeyEvent.VK_RIGHT -> turn(1); case KeyEvent.VK_ENTER -> play(); case KeyEvent.VK_ESCAPE -> page = ""; default -> { } } repaint(); } });
		// nothing is painted while the window is hidden or the game runs, so the game gets the whole computer
		timer = new Timer(40, e -> { if (looked && home.next != null && idle()) { Path to = home.next; home.next = null; Swap.to(to, home.root, this); return; } var w = SwingUtilities.getWindowAncestor(this); if (w == null || !w.isActive() && work == null || running) return; at += (pick - at) * .2; zoom += ((work != null && work.part() >= 1 ? 1 : 0) - zoom) * .1; repaint(); });
		if (!live) return;
		timer.start();
		run(() -> { if (home.update && !home.feed.isEmpty()) { try { String n = home.update(); if (!n.isEmpty()) say("TheClient " + n + " is here.", true); } finally { SwingUtilities.invokeLater(() -> looked = true); } } });
	}
	String message() { return message; }
	void message(String s) { message = s; repaint(); }
	void end() { timer.stop(); }
	/** Nobody would miss this window: no game, no download, no other page, no dialog on top. */
	private boolean idle() {
		if (work != null || running || trouble || !page.isEmpty() || !(SwingUtilities.getWindowAncestor(this) instanceof java.awt.Frame f) || !f.isShowing() || (f.getExtendedState() & java.awt.Frame.ICONIFIED) != 0) return false;
		for (var w : f.getOwnedWindows()) if (w.isShowing()) return false;
		return true;
	}
	private interface Act { void run() throws Exception; }
	private void run(Act a) { Thread t = new Thread(() -> { try { a.run(); } catch (Exception e) { say(e.getMessage() == null ? "That did not work: " + e : e.getMessage(), false); } }, "TheClient launcher"); t.setDaemon(true); t.start(); }
	private void say(String s, boolean fresh) { SwingUtilities.invokeLater(() -> { message = s; if (fresh) { pick = home.pick.isEmpty() ? 0 : home.picked(); } repaint(); }); }
	private void turn(int by) { if (home.packs.isEmpty() || work != null) return; choose(Math.max(0, Math.min(home.packs.size() - 1, pick + by))); }
	/** The first one is the newest, and picking it means to stay with the newest. */
	private void choose(int i) { pick = i; home.pick = i == 0 ? "" : home.packs.get(i).version(); home.save(); }

	// ---------- what the buttons do ----------

	private void play() {
		if (work != null) { work.stop.set(true); return; }
		if (running || home.packs.isEmpty()) return;
		// the game starts as the demo and is unlocked by signing in there
		Pack p = home.packs.get(pick);
		Game.Progress w = work = new Game.Progress();
		message = ""; page = ""; trouble = false;
		run(() -> {
			try {
				Game g = new Game(home.root, p, w);
				g.prepare();
				w.done.set(1); w.all = 1; w.what = "Starting";
				Thread.sleep(700);
				Process game = g.start(Account.NOBODY, home.memory);
				var window = SwingUtilities.getWindowAncestor(this);
				SwingUtilities.invokeLater(() -> { running = true; work = null; message = "TheClient is running."; repaint(); if (home.hide && window != null) window.setVisible(false); });
				int end = game.waitFor();
				SwingUtilities.invokeLater(() -> { running = false; zoom = 0; trouble = end != 0; message = end == 0 ? "" : "The game stopped with a problem. Settings, Open the log shows more."; if (window != null) window.setVisible(true); repaint(); });
			} finally { SwingUtilities.invokeLater(() -> { if (work == w) work = null; repaint(); }); }
		});
	}
	private void folder(Path p) { try { if (!Files.exists(p)) { message = "There is nothing yet. Play once first."; return; } Desktop.getDesktop().open(p.toFile()); } catch (IOException | UnsupportedOperationException e) { message = "The folder is " + p; } }
	private void add() {
		JFileChooser c = new JFileChooser(); c.setFileFilter(new FileNameExtensionFilter("A version of TheClient (.mrpack)", "mrpack"));
		if (c.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
		try { Pack p = home.add(c.getSelectedFile().toPath()); for (int i = 0; i < home.packs.size(); i++) if (home.packs.get(i).version().equals(p.version())) choose(i); page = ""; message = "TheClient " + p.version() + " is there now."; } catch (IOException e) { message = e.getMessage(); }
	}
	private void repair() {
		if (work != null || running || home.packs.isEmpty()) return;
		Game.Progress w = work = new Game.Progress(); page = "";
		run(() -> { try { Game g = new Game(home.root, home.packs.get(pick), w); g.careful = true; g.prepare(); say("Every file is fine.", false); } finally { SwingUtilities.invokeLater(() -> work = null); } });
	}

	// ---------- drawing ----------

	private static Font font(int size, boolean bold) { return new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, size); }
	private static void text(Graphics2D g, String s, int x, int y, int size, boolean bold, Color c) { g.setFont(font(size, bold)); g.setColor(c); g.drawString(s, x, y); }
	private static int wide(Graphics2D g, String s, int size, boolean bold) { return g.getFontMetrics(font(size, bold)).stringWidth(s); }
	private static String fit(Graphics2D g, String s, int size, boolean bold, int w) { if (wide(g, s, size, bold) <= w) return s; while (!s.isEmpty() && wide(g, s + "...", size, bold) > w) s = s.substring(0, s.length() - 1); return s + "..."; }
	private static List<String> wrap(Graphics2D g, String s, int size, int w) {
		List<String> out = new ArrayList<>(); String now = "";
		for (String word : s.split(" ")) { String more = now.isEmpty() ? word : now + " " + word; if (!now.isEmpty() && wide(g, more, size, false) > w) { out.add(now); now = word; } else now = more; }
		out.add(now); return out;
	}
	/** A plate with cut corners, like in the client. */
	private static void plate(Graphics2D g, int x, int y, int w, int h, Color c) { g.setColor(c); g.fillRect(x + 4, y, w - 8, 4); g.fillRect(x, y + 4, w, h - 8); g.fillRect(x + 4, y + h - 4, w - 8, 4); }
	private boolean over(int x, int y, int w, int h) { return mx >= x && my >= y && mx < x + w && my < y + h; }
	private void hit(int x, int y, int w, int h, Runnable r) { hits.add(new Hit(x, y, w, h, r)); }
	private void button(Graphics2D g, String s, int x, int y, int w, int h, boolean strong, Runnable r) {
		boolean hot = over(x, y, w, h);
		plate(g, x, y, w, h, strong ? hot ? new Color(0xFFE79A) : STAR : hot ? new Color(0x3A4470) : CELL);
		text(g, s, x + (w - wide(g, s, 14, true)) / 2, y + h / 2 + 5, 14, true, strong ? DARK : INK);
		hit(x, y, w, h, r);
	}
	@Override protected void paintComponent(Graphics g0) {
		Graphics2D g = (Graphics2D) g0; int w = getWidth(), h = getHeight();
		hits.clear();
		int sw = (w + PIXEL - 1) / PIXEL, sh = (h + PIXEL - 1) / PIXEL;
		if (small == null || small.getWidth() != sw || small.getHeight() != sh) small = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB);
		Graphics2D s = small.createGraphics();
		scene.draw(s, sw, sh, home.packs, at, (System.nanoTime() - start) / 1e9, work == null ? -1 : work.part()); s.dispose();
		double big = PIXEL * (1 + zoom * zoom * 5);
		g.drawImage(small, (int) (w / 2.0 - sw / 2.0 * big), (int) (h * .5 - sh * .5 * big), (int) (sw * big), (int) (sh * big), null);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		text(g, "TheClient", M + 2, M + 24, 28, true, INK);
		if (page.isEmpty()) portals(g, w, h); else panel(g, w, h);
		dock(g, w, h);
		boolean hand = false; for (Hit t : hits) hand |= t.in(mx, my);
		setCursor(Cursor.getPredefinedCursor(hand ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
	}
	private String title(String version) { for (Note n : home.news) if (n.version().equals(version)) return n.title(); return "TheClient"; }
	private void portals(Graphics2D g, int w, int h) {
		if (home.packs.isEmpty()) { String s = "No version yet. Add one in Settings."; text(g, s, (w - wide(g, s, 16, true)) / 2, h / 2, 16, true, INK); return; }
		for (int i = 0; i < home.packs.size(); i++) {
			double d = i - at; if (Math.abs(d) > 1.6) continue;
			int n = i, x = (int) (w / 2.0 + d * w * .27), y = (int) (h * .62) + 70; Pack p = home.packs.get(i); boolean now = i == pick;
			String a = "TheClient " + p.version(), b = now ? title(p.version()) + (i == 0 ? "  -  newest" : "") : "Minecraft " + p.game();
			int size = now ? 18 : 14, lw = Math.max(wide(g, a, size, true), wide(g, b, 13, false)) + 28;
			plate(g, x - lw / 2, y, lw, 50, PLATE);
			text(g, a, x - wide(g, a, size, true) / 2, y + 22, size, true, now ? STAR : INK);
			text(g, b, x - wide(g, b, 13, false) / 2, y + 40, 13, false, MUTED);
			if (!now) hit(x - 90, (int) (h * .3), 180, (int) (h * .32) + 120, () -> { if (work == null) choose(n); });
		}
	}
	private void square(Graphics2D g, String label, int x, int y, int w) {
		boolean hot = over(x, y, w, DOCK) || page.equals(label);
		plate(g, x, y, w, DOCK, hot ? HOT : PLATE);
		icon(g, label, x + w / 2 - 12, y + 10, hot ? STAR : INK);
		text(g, label, x + (w - wide(g, label, 13, true)) / 2, y + 54, 13, true, hot ? STAR : INK);
		hit(x, y, w, DOCK, () -> { page = page.equals(label) ? "" : label; scroll = 0; message = ""; });
	}
	/** Small pictures made of squares. */
	private static void icon(Graphics2D g, String kind, int x, int y, Color c) {
		String[] art = switch (kind) {
			case "News" -> new String[] {"########", "#......#", "#.####.#", "#......#", "#.####.#", "#.##...#", "#......#", "########"};
			case "Account" -> new String[] {"..####..", "..####..", "..####..", "...##...", ".######.", "########", "########", "########"};
			case "Play" -> new String[] {"##......", "####....", "######..", "########", "########", "######..", "####....", "##......"};
			default -> new String[] {"#.#..#.#", ".######.", "###..###", ".#....#.", ".#....#.", "###..###", ".######.", "#.#..#.#"};
		};
		g.setColor(c);
		for (int j = 0; j < 8; j++) for (int i = 0; i < 8; i++) if (art[j].charAt(i) == '#') g.fillRect(x + i * 3, y + j * 3, 3, 3);
	}
	private void dock(Graphics2D g, int w, int h) {
		int y = h - M - DOCK, pw = Math.min(330, w - M * 2 - 330);
		boolean hot = over(M, y, pw, DOCK);
		String top = work != null ? "Stop" : running ? "Playing" : "Play", low = work != null ? work.what : home.packs.isEmpty() ? "" : "TheClient " + home.packs.get(pick).version() + " for Minecraft " + home.packs.get(pick).game();
		plate(g, M, y, pw, DOCK, hot ? new Color(0xFFE79A) : STAR);
		icon(g, "Play", M + 20, y + 21, DARK);
		text(g, top, M + 60, y + 30, 20, true, DARK);
		text(g, fit(g, low, 13, false, pw - 74), M + 60, y + 50, 13, false, new Color(0x5C4712));
		if (work != null && work.all > 0) { g.setColor(new Color(0x9A7A1E)); g.fillRect(M + 4, y + DOCK - 6, (int) ((pw - 8) * work.part()), 4); String n = (work.done.get() >> 20) + " of " + (work.all >> 20) + " MB"; if (work.all > 1 << 20) text(g, n, M + pw - 14 - wide(g, n, 13, true), y + 30, 13, true, new Color(0x5C4712)); }
		hit(M, y, pw, DOCK, this::play);
		String[] all = {"News", "Settings"};
		for (int i = 0; i < 2; i++) square(g, all[i], w - M - (2 - i) * 104 + 4, y, 100);
		if (!message.isEmpty()) { String s = fit(g, message, 14, true, w - 100); int mw = wide(g, s, 14, true) + 28; plate(g, (w - mw) / 2, y - 44, mw, 32, new Color(0xF012162A, true)); text(g, s, (w - mw) / 2 + 14, y - 23, 14, true, STAR); }
	}
	private void panel(Graphics2D g, int w, int h) {
		int pw = Math.min(700, w - M * 2), x = (w - pw) / 2, y = 64, ph = h - y - DOCK - M * 2 - (message.isEmpty() ? 0 : 44);
		// a click beside it closes it
		hit(0, 0, w, h, () -> page = "");
		plate(g, x, y, pw, ph, new Color(0xF012162A, true)); hit(x, y, pw, ph, () -> { });
		text(g, page, x + 22, y + 36, 22, true, INK);
		button(g, "Close", x + pw - 92, y + 14, 74, 30, false, () -> page = "");
		if (page.equals("News")) {
			var old = g.getClip(); int top = y + 56, area = ph - 66, at = top - scroll, begin = at;
			g.clipRect(x, top, pw, area);
			for (Note n : home.news) {
				text(g, n.version() + "  " + n.title(), x + 22, at + 24, 16, true, STAR); at += 34;
				for (String l : n.lines()) {
					List<String> some = wrap(g, l, 13, pw - 70); int lh = 8 + some.size() * 18;
					if (at > top - lh && at < top + area) { plate(g, x + 20, at, pw - 40, lh, CELL); for (int i = 0; i < some.size(); i++) text(g, some.get(i), x + 34, at + 18 + i * 18, 13, false, INK); }
					at += lh + 4;
				}
				at += 10;
			}
			scrollMax = Math.max(0, at - begin - area); scroll = Math.min(scroll, scrollMax);
			g.setClip(old);
		} else if (page.equals("Settings")) {
			int ry = y + 70;
			row(g, x, ry, pw, "Memory for the game", home.memory + " GB. More only helps with many mods.");
			button(g, "-", x + pw - 100, ry, 36, 32, false, () -> { home.memory = Math.max(2, home.memory - 1); home.save(); });
			button(g, "+", x + pw - 58, ry, 36, 32, false, () -> { home.memory = Math.min(16, home.memory + 1); home.save(); });
			row(g, x, ry += 54, pw, "New versions come by themselves", home.feed.isEmpty() ? "There is no place for new versions yet." : "They are loaded when the launcher starts.");
			button(g, home.update ? "On" : "Off", x + pw - 100, ry, 78, 32, home.update, () -> { home.update = !home.update; home.save(); });
			row(g, x, ry += 54, pw, "Hide the launcher while you play", "It comes back when you close the game.");
			button(g, home.hide ? "On" : "Off", x + pw - 100, ry, 78, 32, home.hide, () -> { home.hide = !home.hide; home.save(); });
			ry += 60; int bw = (pw - 44 - 24) / 4;
			button(g, "Add a version", x + 22, ry, bw, 36, false, this::add);
			button(g, "Repair files", x + 22 + (bw + 8), ry, bw, 36, false, this::repair);
			Path game = home.packs.isEmpty() ? home.root : home.root.resolve("games").resolve(home.packs.get(pick).game());
			button(g, "Game folder", x + 22 + (bw + 8) * 2, ry, bw, 36, false, () -> folder(game));
			button(g, "Open the log", x + 22 + (bw + 8) * 3, ry, bw, 36, false, () -> folder(game.resolve("logs/launcher.txt")));
		}
	}
	private static void row(Graphics2D g, int x, int y, int pw, String a, String b) { text(g, a, x + 22, y + 14, 15, true, INK); text(g, b, x + 22, y + 32, 13, false, MUTED); }
	/** The portal as the picture of the window. */
	BufferedImage icon() {
		BufferedImage i = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB); Graphics2D g = i.createGraphics();
		for (int y = 0; y < 8; y++) for (int x = 1; x < 7; x++) { boolean f = x == 1 || x == 6 || y == 0; g.setColor(f ? new Color((x + y) % 2 == 0 ? 0x565B88 : 0x3F4368) : new Color(0x7D4CE0 + (x * 7 + y * 13) % 4 * 0x0C1808)); g.fillRect(x * 8, y * 8, 8, 8); }
		g.setColor(STAR); g.fillRect(8, 0, 8, 8); g.fillRect(48, 0, 8, 8); g.dispose(); return i;
	}
}