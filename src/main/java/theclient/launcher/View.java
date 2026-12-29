package theclient.launcher;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.filechooser.FileNameExtensionFilter;
import theclient.core.Wire;

/** The window: a menu at the side, the lobby behind everything, and the lantern that fills with light while the game loads. */
final class View extends JPanel {
	static final Color INK = new Color(0xF3F2FF), MUTED = new Color(0xB9B7DC), DARK = new Color(0x17152A), PLATE = new Color(20, 18, 43, 226), SOLID = new Color(20, 18, 43, 244), CELL = new Color(0x232045), KEY = new Color(0x322D63), HOT = new Color(0x403A7C), GREEN = new Color(0x54D98C);
	private static final int NAV = 92, L = NAV + 30, R = 28;
	static final List<String> PAGES = List.of("Home", "News", "Pictures", "Friends", "Versions", "Settings");
	/** The lobbies in the order of the client. */
	private static final String[] LOBBIES = {"midnight", "cherry", "nether", "winter", "desert", "end", "ocean", "jungle", "mushroom"};
	private static final int[] FLAKES = {0xF0B6E4, 0xFFC2E2, 0xFF8A4A, 0xFFFFFF, 0xF3DC9A, 0xC79BFF, 0xA8E8FF, 0xB5EF8A, 0xFFB3A8};
	private record Hit(Rectangle at, Runnable run) {}
	private final List<Hit> hits = new ArrayList<>();
	/** Buttons on a page only count where the page is in sight. */
	Rectangle sight;
	final Home home;
	final Tones tones = new Tones();
	final Shots shots = new Shots(() -> SwingUtilities.invokeLater(this::repaint));
	private final Pages pages;
	final Friends friends;
	/** Whose messages are open. */
	String chat = "";
	private final javax.swing.JTextField field = new javax.swing.JTextField();
	private String fieldIs = "", fieldNow = ""; private Rectangle fieldAt; private Runnable fieldDone;
	private final Timer timer;
	private final boolean live;
	/** One of {@link #PAGES}, or Copy. */
	String page = "Home";
	int pick, lobby;
	private int mx = -1, my = -1;
	private boolean quick, plain, sure;
	private String message = "";
	private long said;
	Game.Progress work;
	private boolean running, killed;
	private Process game;
	/** The search for updates is over. */
	private volatile boolean looked;
	/** The last game ended with a problem, and the window still says so. */
	Crash crash;
	private String asked = "";

	View(Home home, boolean live) { this(home, live, null); }
	/** The test brings its own friends. */
	View(Home home, boolean live, Friends given) {
		this.home = home; this.live = live; pages = new Pages(this); pick = home.picked(); tones.on = home.sounds && live;
		friends = given != null ? given : new Friends(account(), Relays::new, this::fresh, (kind, s) -> SwingUtilities.invokeLater(() -> { message(s); if (kind.equals("message")) tones.note(); }));
		setLayout(null); field.setVisible(false); field.setOpaque(false); field.setForeground(INK); field.setCaretColor(INK); field.setSelectionColor(HOT); field.setSelectedTextColor(INK); field.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 14, 0, 14)); field.setFont(font(15, false)); add(field);
		((javax.swing.text.AbstractDocument) field.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
			@Override public void insertString(FilterBypass b, int at, String s, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException { replace(b, at, 0, s, a); }
			@Override public void replace(FilterBypass b, int at, int gone, String s, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException { String t = s == null ? "" : s.replaceAll("\\R", " "); int room = Wire.TEXT - (b.getDocument().getLength() - gone); b.replace(at, gone, t.length() > room ? t.substring(0, Math.max(0, room)) : t, a); repaint(); }
		});
		field.addActionListener(e -> { if (fieldDone != null) fieldDone.run(); repaint(); });
		field.addKeyListener(new KeyAdapter() { @Override public void keyPressed(KeyEvent e) { if (e.getKeyCode() == KeyEvent.VK_ESCAPE) { if (page.equals("Chat")) go("Friends"); else requestFocusInWindow(); } } });
		lobby = lobby(); setFocusable(true);
		MouseAdapter m = new MouseAdapter() {
			@Override public void mouseMoved(MouseEvent e) { mx = e.getX(); my = e.getY(); repaint(); }
			@Override public void mouseExited(MouseEvent e) { mx = my = -1; repaint(); }
			@Override public void mouseDragged(MouseEvent e) { mouseMoved(e); }
			@Override public void mousePressed(MouseEvent e) { requestFocusInWindow(); if (SwingUtilities.isLeftMouseButton(e)) for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).at.contains(e.getPoint())) { hits.get(i).run.run(); repaint(); return; } }
			@Override public void mouseWheelMoved(MouseWheelEvent e) { if (shots.open == null && crash == null) pages.scroll((int) (e.getPreciseWheelRotation() * 48)); repaint(); }
		};
		addMouseListener(m); addMouseMotionListener(m); addMouseWheelListener(m);
		addKeyListener(new KeyAdapter() { @Override public void keyPressed(KeyEvent e) {
			switch (e.getKeyCode()) {
				case KeyEvent.VK_ENTER -> { if (page.equals("Home") && work == null && crash == null && !running) play(); }
				case KeyEvent.VK_ESCAPE -> { if (shots.open != null) shots.open(null); else if (crash != null) crash = null; else if (quick) quick = false; else if (work == null) go("Home"); }
				default -> { }
			}
			repaint();
		} });
		// nothing is painted while the window is hidden or the game runs, so the game gets the whole computer
		timer = new Timer(40, e -> { if (looked && home.next != null && idle()) { Path to = home.next; home.next = null; Swap.to(to, home.root, this); return; } var w = SwingUtilities.getWindowAncestor(this); if (w == null || !w.isActive() && work == null || running) return; if (page.equals("Home") || work != null) repaint(); });
		if (!live) return;
		timer.start(); friends.start();
		run(() -> { if (home.update && !home.feed.isEmpty()) { try { String n = home.update(); if (!n.isEmpty()) SwingUtilities.invokeLater(() -> { pick = home.picked(); message("TheClient " + n + " is here."); }); } finally { SwingUtilities.invokeLater(() -> looked = true); } } });
	}
	private Path account() { return (home.root.equals(Home.usualFolder().toAbsolutePath()) ? Home.usualFolder() : home.root).resolve("account.txt"); }
	private void fresh() { SwingUtilities.invokeLater(this::repaint); }
	/** The lobby that the player has picked in the client. */
	private int lobby() {
		Path p = home.game().resolve("config/theclient.properties");
		if (Files.exists(p)) try { for (String s : Files.readAllLines(p)) if (s.matches("hall\\.lobby=[0-8]")) return s.charAt(11) - '0'; } catch (IOException | java.io.UncheckedIOException e) { /* then the first one */ }
		return 0;
	}
	String message() { return message; }
	void message(String s) { message = s; said = System.nanoTime(); repaint(); }
	void end() { timer.stop(); new Thread(friends::pause, "TheClient goodbye").start(); }
	/** Nobody would miss this window: no game, no download, no other page, no dialog on top. */
	private boolean idle() {
		if (work != null || running || crash != null || quick || !page.equals("Home") || !(SwingUtilities.getWindowAncestor(this) instanceof java.awt.Frame f) || !f.isShowing() || (f.getExtendedState() & java.awt.Frame.ICONIFIED) != 0) return false;
		for (var w : f.getOwnedWindows()) if (w.isShowing()) return false;
		return true;
	}
	boolean busy() { return work != null || running; }
	interface Act { void run() throws Exception; }
	void run(Act a) { Thread t = new Thread(() -> { try { a.run(); } catch (Exception e) { SwingUtilities.invokeLater(() -> message(e.getMessage() == null ? "That did not work: " + e : e.getMessage())); } }, "TheClient launcher"); t.setDaemon(true); t.start(); }
	/** The first one is the newest, and picking it means to stay with the newest. */
	void choose(int i) { pick = i; home.pick = i == 0 ? "" : home.packs.get(i).version(); home.save(); }
	void go(String to) { page = to; quick = sure = false; asked = ""; if (!to.equals("Chat") && !chat.isEmpty()) { chat = ""; friends.chat(""); } if (live) message = ""; pages.open(to); }
	void chat(String id) { chat = id; friends.chat(id); go("Chat"); }
	/** Shows the text field at this place. It keeps its words as long as the same thing is written. */
	void input(Graphics2D g, String is, String hint, int x, int y, int w, Runnable done) {
		plate(g, x, y, w, 38, CELL); fieldNow = is; fieldAt = new Rectangle(x, y, w, 38); fieldDone = done;
		if (field.getText().isEmpty()) text(g, fit(g, hint, 15, false, w - 28), x + 14, y + 24, 15, false, new Color(0x8582AE));
	}
	String typed() { return field.getText(); }
	void clear() { field.setText(""); }
	/** Moves the field after the page was drawn, because a page does not know before where it will be. */
	private void place() {
		String is = fieldNow; Rectangle at = fieldAt; fieldNow = "";
		if (is.equals(fieldIs) && (is.isEmpty() || at.equals(field.getBounds()))) return;
		SwingUtilities.invokeLater(() -> { boolean other = !is.equals(fieldIs); fieldIs = is; if (other) field.setText(""); field.setVisible(!is.isEmpty()); if (!is.isEmpty()) { field.setBounds(at); if (other) field.requestFocusInWindow(); } else if (other) requestFocusInWindow(); repaint(); });
	}
	/** The first press only asks. True at the second one. */
	boolean twice(String what) { if (asked.equals(what)) { asked = ""; return true; } asked = what; return false; }
	boolean asks(String what) { return asked.equals(what); }

	// ---------- what the buttons do ----------

	void play() {
		if (work != null || home.packs.isEmpty()) return;
		if (running) { if (SwingUtilities.getWindowAncestor(this) instanceof java.awt.Frame f) f.setExtendedState(java.awt.Frame.ICONIFIED); return; }
		Pack p = home.packs.get(pick);
		Game.Progress w = work = new Game.Progress();
		boolean alone = plain;
		message = ""; page = "Home"; quick = false; crash = null; killed = false;
		run(() -> {
			try {
				Game g = new Game(home.root, p, w); g.plain = alone;
				g.prepare();
				if (home.tune) { Specs.look().write(g.folder().resolve("options.txt")); home.tune = false; home.save(); }
				w.done.set(1); w.all = 1; w.what = "Starting the game";
				// from here on the friends belong to the game
				friends.pause();
				tones.done(); Thread.sleep(500);
				long since = System.currentTimeMillis();
				Process now = g.start(Account.NOBODY, home.memory);
				var window = SwingUtilities.getWindowAncestor(this);
				SwingUtilities.invokeLater(() -> { game = now; running = true; work = null; repaint(); if (home.hide && window != null) window.setVisible(false); });
				long counted = since;
				while (!now.waitFor(30, TimeUnit.SECONDS)) counted = count(counted);
				count(counted);
				Crash bad = now.exitValue() == 0 || killed ? null : Crash.look(g.folder(), g.log(), since, p.game());
				SwingUtilities.invokeLater(() -> {
					running = false; game = null; crash = killed ? null : bad; if (crash != null) tones.bad();
					home.hue(); lobby = lobby();
					if (window != null) window.setVisible(true); repaint();
				});
			} finally { friends.resume(); SwingUtilities.invokeLater(() -> { if (work == w) work = null; repaint(); }); }
		});
	}
	private long count(long from) { long now = System.currentTimeMillis(), s = (now - from) / 1000; if (s > 0) SwingUtilities.invokeLater(() -> home.played(s)); return from + s * 1000; }
	void folder(Path p) { try { if (!Files.exists(p)) { message("There is nothing yet. Play once first."); return; } Desktop.getDesktop().open(p.toFile()); } catch (IOException | UnsupportedOperationException e) { message("The folder is " + p); } }
	void add() {
		JFileChooser c = new JFileChooser(); c.setFileFilter(new FileNameExtensionFilter("A version of TheClient (.mrpack)", "mrpack"));
		if (c.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
		try { Pack p = home.add(c.getSelectedFile().toPath()); for (int i = 0; i < home.packs.size(); i++) if (home.packs.get(i).version().equals(p.version())) choose(i); message("TheClient " + p.version() + " is there now."); } catch (IOException e) { message(e.getMessage()); }
	}
	void repair() {
		if (busy() || home.packs.isEmpty()) return;
		Game.Progress w = work = new Game.Progress(); go("Home");
		run(() -> { try { Game g = new Game(home.root, home.packs.get(pick), w); g.careful = true; g.prepare(); SwingUtilities.invokeLater(() -> message("Every file is fine.")); } finally { SwingUtilities.invokeLater(() -> work = null); } });
	}
	void copy(Other from, java.util.Set<String> want) {
		if (busy()) { message("Close the game first."); return; }
		Game.Progress w = work = new Game.Progress(); go("Home"); Path to = home.game();
		run(() -> { try { String s = from.copy(want, to, w); SwingUtilities.invokeLater(() -> message(s)); } finally { SwingUtilities.invokeLater(() -> work = null); } });
	}
	void color(int c) { if (running) { message("Close the game first, so both get the same color."); return; } home.hue(c); }

	// ---------- drawing ----------

	private static final Font FONT;
	static { Font f; try (var in = View.class.getResourceAsStream("/outfit.ttf")) { f = Font.createFont(Font.TRUETYPE_FONT, in); } catch (IOException | FontFormatException e) { f = new Font(Font.SANS_SERIF, Font.PLAIN, 12); } FONT = f; }
	private static final Map<Integer, Font> FONTS = new HashMap<>();
	static Font font(int size, boolean bold) { return FONTS.computeIfAbsent(size * 2 + (bold ? 1 : 0), k -> FONT.deriveFont(bold ? Font.BOLD : Font.PLAIN, (float) size).deriveFont(Map.of(java.awt.font.TextAttribute.TRACKING, size < 20 ? .015 : 0))); }
	static void text(Graphics2D g, String s, int x, int y, int size, boolean bold, Color c) { g.setFont(font(size, bold)); g.setColor(c); g.drawString(s, x, y); }
	static int wide(Graphics2D g, String s, int size, boolean bold) { return g.getFontMetrics(font(size, bold)).stringWidth(s); }
	static String fit(Graphics2D g, String s, int size, boolean bold, int w) { if (wide(g, s, size, bold) <= w) return s; while (!s.isEmpty() && wide(g, s + "...", size, bold) > w) s = s.substring(0, s.length() - 1); return s + "..."; }
	static List<String> wrap(Graphics2D g, String s, int size, int w) {
		List<String> out = new ArrayList<>(); String now = "";
		for (String word : s.split(" ")) { String more = now.isEmpty() ? word : now + " " + word; if (!now.isEmpty() && wide(g, more, size, false) > w) { out.add(now); now = word; } else now = more; }
		out.add(now); return out;
	}
	static void plate(Graphics2D g, int x, int y, int w, int h, Color c) { g.setColor(c); g.fill(new RoundRectangle2D.Double(x, y, w, h, 18, 18)); }
	Color hue() { return new Color(home.color); }
	private static Color lighter(Color c) { return new Color(c.getRed() + (255 - c.getRed()) / 3, c.getGreen() + (255 - c.getGreen()) / 3, c.getBlue() + (255 - c.getBlue()) / 3); }
	boolean over(int x, int y, int w, int h) { return (sight == null || sight.contains(mx, my)) && mx >= x && my >= y && mx < x + w && my < y + h; }
	void hit(int x, int y, int w, int h, Runnable r) { Rectangle a = new Rectangle(x, y, w, h); if (sight != null) a = a.intersection(sight); if (!a.isEmpty()) hits.add(new Hit(a, r)); }
	void press(int x, int y, int w, int h, Runnable r) { hit(x, y, w, h, () -> { tones.click(); r.run(); }); }
	int button(Graphics2D g, String s, int x, int y, boolean strong, Runnable r) { int w = wide(g, s, 14, true) + 28; button(g, s, x, y, w, strong, r); return w; }
	/** A button that ends at x. Returns where it begins. */
	int right(Graphics2D g, String s, int x, int y, boolean strong, Runnable r) { int w = wide(g, s, 14, true) + 28; button(g, s, x - w, y, w, strong, r); return x - w; }
	void button(Graphics2D g, String s, int x, int y, int w, boolean strong, Runnable r) {
		boolean hot = over(x, y, w, 34);
		g.setColor(strong ? hot ? lighter(hue()) : hue() : hot ? HOT : KEY); g.fill(new RoundRectangle2D.Double(x, y, w, 34, 14, 14));
		text(g, s, x + (w - wide(g, s, 14, true)) / 2, y + 22, 14, true, strong ? DARK : INK);
		if (r != null) press(x, y, w, 34, r);
	}
	void toggle(Graphics2D g, int right, int y, boolean on, Runnable r) {
		g.setColor(on ? hue() : new Color(0x3A365F)); g.fill(new RoundRectangle2D.Double(right - 46, y, 46, 26, 26, 26));
		g.setColor(on ? DARK : Color.WHITE); g.fillOval(right - (on ? 23 : 43), y + 3, 20, 20);
		press(right - 46, y, 46, 26, r);
	}
	/** A face made of squares. Its colors come from the name, so a friend always looks the same. */
	static void face(Graphics2D g, String name, int x, int y, int size) {
		int h = name.toLowerCase().hashCode() * 0x9E3779B9; int[] hair = {0x5A3A22, 0xC9682B, 0x2B2B3A, 0xE8D27A, 0x8A8FA8, 0x7A2F3A}, skin = {0xF0C3A0, 0xE0A988, 0xC98F6A, 0x8D5A3C, 0xF3D2B5}, eye = {0x4A5FD0, 0x3F8F4A, 0x4A3524, 0x7A4AC0};
		int a = hair[(h >>> 4) % hair.length], b = skin[(h >>> 12) % skin.length], c = eye[(h >>> 20) % eye.length];
		String[] art = {"aaaaaaaa", "aaaaaaaa", "abbbbbba", "bbbbbbbb", "bwcbbcwb", "bbbbbbbb", "bbbmmbbb", "bbbbbbbb"};
		for (int j = 0; j < 8; j++) for (int i = 0; i < 8; i++) { char p = art[j].charAt(i); g.setColor(new Color(p == 'a' ? a : p == 'b' ? b : p == 'c' ? c : p == 'w' ? 0xFFFFFF : 0x7A4A35)); int x0 = x + i * size / 8, y0 = y + j * size / 8; g.fillRect(x0, y0, x + (i + 1) * size / 8 - x0, y + (j + 1) * size / 8 - y0); }
	}
	/** Small pictures made of squares. */
	static void icon(Graphics2D g, String kind, int x, int y, int size, Color c) {
		String[] art = switch (kind) {
			case "Home" -> new String[] {"...##...", "..####..", ".######.", "########", ".######.", ".##..##.", ".##..##.", ".##..##."};
			case "News" -> new String[] {"########", "#......#", "#.##.#.#", "#.##...#", "#....#.#", "#.####.#", "#......#", "########"};
			case "Pictures" -> new String[] {"########", "#......#", "#.#....#", "#....#.#", "#.#.####", "########", "########", "########"};
			case "Friends" -> new String[] {".##..##.", "####.###", "####.###", ".##..##.", "........", "####.###", "########", "########"};
			case "Versions" -> new String[] {".######.", "........", "########", "#......#", "#.####.#", "#.####.#", "#......#", "########"};
			case "Quick" -> new String[] {"........", "###.####", "........", "######.#", "........", "#.######", "........", "........"};
			default -> new String[] {"#.#..#.#", ".######.", "###..###", ".#....#.", ".#....#.", "###..###", ".######.", "#.#..#.#"};
		};
		g.setColor(c); double q = size / 8.0;
		for (int j = 0; j < 8; j++) for (int i = 0; i < 8; i++) if (art[j].charAt(i) == '#') { int x0 = (int) Math.round(x + i * q), y0 = (int) Math.round(y + j * q); g.fillRect(x0, y0, (int) Math.round(x + (i + 1) * q) - x0, (int) Math.round(y + (j + 1) * q) - y0); }
	}
	static BufferedImage lobbyPicture(int i) { return LOBBY.computeIfAbsent(i, k -> { try (var in = View.class.getResourceAsStream("/lobby/" + LOBBIES[k] + ".jpg")) { return javax.imageio.ImageIO.read(in); } catch (IOException e) { throw new java.io.UncheckedIOException(e); } }); }
	private static final Map<Integer, BufferedImage> LOBBY = new HashMap<>();
	/** Draws a picture so that it fills the place, like a photo in a frame. */
	static void cover(Graphics2D g, BufferedImage i, int x, int y, int w, int h) {
		double s = Math.max(w / (double) i.getWidth(), h / (double) i.getHeight()); int sw = (int) (w / s), sh = (int) (h / s), sx = (i.getWidth() - sw) / 2, sy = (i.getHeight() - sh) / 2;
		g.drawImage(i, x, y, x + w, y + h, sx, sy, sx + sw, sy + sh, null);
	}
	private BufferedImage back; private String backIs = "";
	/** The lobby in the size of the window. It is only made again when something about it changes. */
	private void background(Graphics2D g, int w, int h, boolean soft) {
		double s = g.getTransform().getScaleX(); int pw = (int) Math.ceil(w * s), ph = (int) Math.ceil(h * s); String is = pw + " " + ph + " " + soft + " " + lobby;
		if (!is.equals(backIs)) {
			BufferedImage i = lobbyPicture(lobby), out = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_RGB);
			if (soft) { BufferedImage a = new BufferedImage(Math.max(1, w / 12), Math.max(1, h / 12), BufferedImage.TYPE_INT_RGB); Graphics2D t = a.createGraphics(); smooth(t); cover(t, small(i), 0, 0, a.getWidth(), a.getHeight()); t.dispose(); i = blur(a); }
			Graphics2D t = out.createGraphics(); smooth(t); cover(t, i, 0, 0, pw, ph);
			if (soft) { t.setColor(new Color(11, 10, 20, 150)); t.fillRect(0, 0, pw, ph); }
			else { t.setPaint(new GradientPaint(0, 0, new Color(11, 10, 20, 100), 0, ph / 4f, new Color(11, 10, 20, 0))); t.fillRect(0, 0, pw, ph / 4); t.setPaint(new GradientPaint(0, ph * .45f, new Color(11, 10, 20, 0), 0, ph, new Color(11, 10, 20, 230))); t.fillRect(0, (int) (ph * .45), pw, ph); }
			t.dispose(); back = out; backIs = is;
		}
		var old = g.getTransform(); g.translate(NAV, 0); g.scale(1 / s, 1 / s); g.drawImage(back, 0, 0, null); g.setTransform(old);
	}
	private static BufferedImage blur(BufferedImage i) {
		float[] k = {1 / 16f, 2 / 16f, 1 / 16f, 2 / 16f, 4 / 16f, 2 / 16f, 1 / 16f, 2 / 16f, 1 / 16f};
		var op = new java.awt.image.ConvolveOp(new java.awt.image.Kernel(3, 3, k), java.awt.image.ConvolveOp.EDGE_NO_OP, null);
		for (int n = 0; n < 5; n++) i = op.filter(i, null);
		// growing in small steps leaves no squares
		while (i.getWidth() < 500) { BufferedImage a = new BufferedImage(i.getWidth() * 2, i.getHeight() * 2, BufferedImage.TYPE_INT_RGB); Graphics2D t = a.createGraphics(); smooth(t); t.drawImage(i, 0, 0, a.getWidth(), a.getHeight(), null); t.dispose(); i = op.filter(a, null); }
		return i;
	}
	private static void smooth(Graphics2D g) { g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); }
	/** Halving a few times is smoother than one big step. */
	private static BufferedImage small(BufferedImage i) { while (i.getWidth() > 200) { BufferedImage a = new BufferedImage(i.getWidth() / 2, i.getHeight() / 2, BufferedImage.TYPE_INT_RGB); Graphics2D t = a.createGraphics(); smooth(t); t.drawImage(i, 0, 0, a.getWidth(), a.getHeight(), null); t.dispose(); i = a; } return i; }
	private void flakes(Graphics2D g, int w, int h) {
		double t = live ? System.nanoTime() / 1e9 : 5; var r = new java.util.Random(7); int c = FLAKES[lobby]; boolean up = lobby == 2 || lobby == 6;
		g.setColor(new Color(c >> 16, c >> 8 & 255, c & 255, 190));
		for (int i = 0; i < 40; i++) { double v = 9 + r.nextDouble() * 18, x = r.nextDouble() * w - t * v * .6, y = r.nextDouble() * h + (up ? -t : t) * v; int s = 2 + r.nextInt(3); g.fillRect(NAV + (int) (((x % w) + w) % w), (int) (((y % h) + h) % h), s * 8 / 5, s); }
	}
	@Override protected void paintComponent(Graphics g0) {
		Graphics2D g = (Graphics2D) g0; int w = getWidth(), h = getHeight();
		hits.clear(); sight = null;
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON); smooth(g);
		boolean front = page.equals("Home") && work == null && crash == null;
		background(g, w - NAV, h, !front);
		if (work != null) loading(g, w, h);
		else if (crash == null) { if (front) { flakes(g, w - NAV, h); front(g, w, h); } else pages.draw(g, L, 24, w - L - R, h - 48); }
		nav(g, h);
		if (crash != null && work == null) crashed(g, w, h);
		if (shots.open != null) picture(g, w, h);
		if (!message.isEmpty() && work == null && (!live || System.nanoTime() - said < 12e9)) { String s = fit(g, message, 14, true, w - NAV - 120); int mw = wide(g, s, 14, true) + 32, x = NAV + (w - NAV - mw) / 2; plate(g, x, 24, mw, 38, SOLID); text(g, s, x + 16, 48, 14, true, hue()); press(x, 24, mw, 38, () -> message = ""); }
		place();
		boolean hand = false; for (int i = hits.size() - 1; i >= 0 && !hand; i--) if (hits.get(i).at.contains(mx, my)) { hand = hits.get(i).run != NOTHING; break; }
		setCursor(Cursor.getPredefinedCursor(hand ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
	}
	/** Keeps clicks from going to what lies behind. */
	private static final Runnable NOTHING = () -> { };
	private void nav(Graphics2D g, int h) {
		g.setColor(new Color(0x0E0C1F)); g.fillRect(0, 0, NAV, h);
		Lantern.draw(g, 19, 12, 54);
		for (int i = 0; i < PAGES.size(); i++) {
			String n = PAGES.get(i); boolean last = i == PAGES.size() - 1, now = page.equals(n) || last && page.equals("Copy") || n.equals("Friends") && page.equals("Chat"); int y = last ? h - 74 : 82 + i * 63; boolean hot = over(8, y, 76, 59);
			if (now || hot) plate(g, 8, y, 76, 59, new Color(now ? 0x262250 : 0x1C1938));
			Color c = now ? hue() : hot ? INK : MUTED; icon(g, n, 35, y + 10, 22, c);
			text(g, n, 46 - wide(g, n, 13, true) / 2, y + 49, 13, true, c);
			int here = !n.equals("Friends") ? 0 : friends.news() > 0 ? friends.news() : friends.count();
			if (here > 0) { g.setColor(friends.news() > 0 ? new Color(0xFF8FC4) : GREEN); g.fillOval(55, y + 4, 18, 18); String s = "" + Math.min(99, here); text(g, s, 64 - wide(g, s, 11, true) / 2, y + 17, 11, true, DARK); }
			press(8, y, 76, 59, () -> { if (work == null) { crash = null; go(n); } });
		}
	}
	private void front(Graphics2D g, int w, int h) {
		int cw = w - L - R;
		// who plays
		int here = friends.count(); String me = friends.me(), low = me.isEmpty() ? "Sign in inside the game" : friends.news() > 0 ? "Something new from friends" : here == 0 ? "No friends online" : here + (here == 1 ? " friend online" : " friends online"), top = me.isEmpty() ? "Welcome" : me;
		int tw = Math.max(wide(g, top, 15, true), wide(g, low, 13, false)) + 68;
		plate(g, L, 22, tw, 54, PLATE); face(g, me, L + 8, 30, 38); text(g, top, L + 56, 45, 15, true, INK); text(g, low, L + 56, 63, 13, false, MUTED); press(L, 22, tw, 54, () -> go("Friends"));
		if (!home.news.isEmpty()) { Note n = home.news.get(0); int nw = 260, x = w - R - nw; plate(g, x, 22, nw, 60, PLATE); text(g, "New in " + n.version(), x + 14, 46, 15, true, hue()); text(g, fit(g, n.title(), 14, false, nw - 28), x + 14, 67, 14, false, INK); press(x, 22, nw, 60, () -> go("News")); }
		// the versions
		int ty = h - 24 - 104; double part = (cw - 40) / 5.5; int first = (int) (part * 1.5);
		String mine = home.packs.isEmpty() ? "26.3" : home.packs.get(pick).game();
		tile(g, L, ty, first, "Java " + mine, home.packs.isEmpty() ? "Loading the first version" : "TheClient " + home.packs.get(pick).version(), lobby, true);
		String[] names = {"26.2", "1.21.11", "1.12.2", "1.8.8"}; int[] looks = {6, 4, 7, 8};
		for (int i = 0; i < 4; i++) { int x = L + first + 10 + (int) (i * (part + 10)); tile(g, x, ty, (i == 3 ? w - R : (int) (x + part)) - x, names[i], "Coming later", looks[i], false); }
		// the big buttons
		int by = ty - 22 - 72, px = w - R - 82 - 260;
		text(g, "Java " + mine, L - 2, by + 42, 44, true, INK);
		String time = home.time(); text(g, fit(g, time.isEmpty() ? "Ready when you are" : time, 15, false, px - L - 14), L, by + 65, 15, false, new Color(0xDCDAF5));
		boolean hot = over(px, by, 260, 72); Color c = running ? GREEN : hue(), dark = new Color((int) (c.getRed() * .8), (int) (c.getGreen() * .8), (int) (c.getBlue() * .8));
		plate(g, px, by, 260, 72, dark); plate(g, px, by, 260, 67, hot ? lighter(c) : c);
		String s = running ? "Running" : "Play"; text(g, s, px + 130 - wide(g, s, 26, true) / 2, by + (running ? 34 : 43), 26, true, DARK);
		if (running) { String b = "Go back to the game"; text(g, b, px + 130 - wide(g, b, 13, false) / 2, by + 54, 13, false, DARK); }
		press(px, by, 260, 72, this::play);
		plate(g, w - R - 72, by, 72, 72, PLATE); icon(g, "Quick", w - R - 50, by + 22, 28, quick || over(w - R - 72, by, 72, 72) ? hue() : INK); press(w - R - 72, by, 72, 72, () -> { quick = !quick; sure = false; });
		if (quick) {
			int rows = running ? 3 : 2, qh = rows * 50 + 16, qw = 350, x = w - R - qw, y = by - 12 - qh, end = x + qw - 16;
			plate(g, x, y, qw, qh, SOLID); hit(x, y, qw, qh, NOTHING);
			line(g, x + 16, y + 10, "Memory", gigabytes()); button(g, "-", end - 78, y + 16, 36, false, () -> memory(-512)); button(g, "+", end - 36, y + 16, 36, false, () -> memory(512));
			line(g, x + 16, y + 60, "Start without your own mods", "If something is broken"); toggle(g, end, y + 70, plain, () -> plain = !plain);
			if (running) { line(g, x + 16, y + 110, "Game does not answer?", "What is not saved gets lost"); right(g, sure ? "Really close" : "Close it", end, y + 116, sure, () -> { if (!sure) { sure = true; return; } killed = true; if (game != null) game.destroy(); quick = sure = false; }); }
		}
	}
	String gigabytes() { return home.memory % 1024 == 0 ? home.memory / 1024 + " GB" : home.memory / 1024 + ".5 GB"; }
	void memory(int by) { home.memory = Math.max(1024, Math.min(16384, (home.memory + by) / 512 * 512)); home.save(); }
	static void line(Graphics2D g, int x, int y, String a, String b) { text(g, a, x, y + (b.isEmpty() ? 27 : 18), 15, true, INK); if (!b.isEmpty()) text(g, b, x, y + 37, 13, false, MUTED); }
	private void tile(Graphics2D g, int x, int y, int w, String name, String low, int look, boolean on) {
		var old = g.getClip(); g.clip(new RoundRectangle2D.Double(x, y, w, 104, 18, 18));
		cover(g, thumb(look), x, y, w, 104);
		if (on) { g.setPaint(new GradientPaint(0, y + 30, new Color(11, 10, 20, 0), 0, y + 104, new Color(11, 10, 20, 220))); g.fillRect(x, y, w, 104); } else { g.setColor(new Color(11, 10, 20, 176)); g.fillRect(x, y, w, 104); }
		g.setClip(old);
		if (on) { g.setColor(hue()); g.setStroke(new BasicStroke(3)); g.draw(new RoundRectangle2D.Double(x - .5, y - .5, w + 1, 105, 18, 18)); }
		Lantern.draw(g, x + w - 36, y + 8, 27, on ? 1 : 0, on ? 1 : 0);
		text(g, fit(g, name, 18, true, w - 20), x + 12, y + 76, 18, true, INK); text(g, fit(g, low, 13, false, w - 20), x + 12, y + 94, 13, false, new Color(0xDCDAF5));
		press(x, y, w, 104, () -> { if (on) go("Versions"); else message("Eaglercraft " + name + " comes later."); });
	}
	private static final Map<Integer, BufferedImage> THUMBS = new HashMap<>();
	private static BufferedImage thumb(int i) { return THUMBS.computeIfAbsent(i, k -> { BufferedImage a = new BufferedImage(600, 338, BufferedImage.TYPE_INT_RGB); Graphics2D t = a.createGraphics(); t.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC); t.drawImage(lobbyPicture(k), 0, 0, 600, 338, null); t.dispose(); return a; }); }
	private void loading(Graphics2D g, int w, int h) {
		Game.Progress p = work; double part = p.all > 0 ? p.part() : 0; int cx = NAV + (w - NAV) / 2, size = 220, y = h / 2 - 190;
		if (part > 0) { float r = (float) (size * (.55 + .35 * part)); g.setPaint(new RadialGradientPaint(cx, y + size * .55f, r, new float[] {0, 1}, new Color[] {new Color(255, 214, 92, (int) (120 * part)), new Color(255, 214, 92, 0)})); g.fillRect(cx - (int) r, y + (int) (size * .55 - r), (int) (2 * r), (int) (2 * r)); }
		Lantern.draw(g, cx - size / 2.0, y, size, part, .35 + .65 * part);
		String a = p.all > 0 ? (int) (part * 100) + "%" : "One moment", b = p.what + (p.all > 1 << 20 ? ", " + (p.done.get() >> 20) + " of " + (p.all >> 20) + " MB" : "");
		text(g, a, cx - wide(g, a, 26, true) / 2, y + size + 42, 26, true, INK); text(g, b, cx - wide(g, b, 15, false) / 2, y + size + 68, 15, false, MUTED);
		int bw = wide(g, "Stop", 14, true) + 28; button(g, "Stop", cx - bw / 2, y + size + 88, false, () -> p.stop.set(true));
	}
	private void crashed(Graphics2D g, int w, int h) {
		Crash c = crash; int bw = Math.min(560, w - NAV - 40), x = NAV + (w - NAV - bw) / 2; List<String> why = wrap(g, c.why(), 15, bw - 48); if (why.size() > 6) why = why.subList(0, 6); int bh = 130 + why.size() * 21, y = (h - bh) / 2;
		g.setColor(new Color(11, 10, 20, 120)); g.fillRect(NAV, 0, w - NAV, h); hit(NAV, 0, w - NAV, h, NOTHING);
		plate(g, x, y, bw, bh, SOLID); text(g, c.title(), x + 24, y + 42, 25, true, INK);
		for (int i = 0; i < why.size(); i++) text(g, why.get(i), x + 24, y + 72 + i * 21, 15, false, INK);
		int bx = x + 24, by = y + bh - 54;
		if (c.mod() != null) bx += 8 + button(g, "Turn the mod off and play", bx, by, true, () -> { try { Files.move(c.mod().file(), c.mod().file().resolveSibling(c.mod().file().getFileName() + ".disabled"), StandardCopyOption.REPLACE_EXISTING); play(); } catch (IOException e) { message("The mod could not be turned off. Close the game first."); } });
		else if (c.memory()) bx += 8 + button(g, "Give it more and play", bx, by, true, () -> { memory(1024); play(); });
		else bx += 8 + button(g, "Try again", bx, by, true, this::play);
		bx += 8 + button(g, "Copy the report", bx, by, false, () -> { try { Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(c.report()), null); message("The report is copied."); } catch (IllegalStateException e) { message("Another program holds the clipboard. Try again."); } });
		button(g, "Close", bx, by, false, () -> crash = null);
	}
	private void picture(Graphics2D g, int w, int h) {
		Path p = shots.open; BufferedImage i = shots.big;
		g.setColor(new Color(11, 10, 20, 242)); g.fillRect(0, 0, w, h); hit(0, 0, w, h, () -> shots.open(null));
		if (i != null) { double s = Math.min((w - 80) / (double) i.getWidth(), (h - 130) / (double) i.getHeight()); int iw = (int) (i.getWidth() * s), ih = (int) (i.getHeight() * s); g.drawImage(i, (w - iw) / 2, (h - 80 - ih) / 2, iw, ih, null); hit((w - iw) / 2, (h - 80 - ih) / 2, iw, ih, NOTHING); }
		String gone = asks("bin") ? "Really delete" : "Delete"; int all = 24; for (String s : new String[] {"Copy picture", "Show in folder", gone, "Close"}) all += wide(g, s, 14, true) + 28;
		int x = (w - all) / 2, y = h - 58;
		x += 8 + button(g, "Copy picture", x, y, true, () -> run(() -> { try { Shots.copy(p); } catch (IllegalStateException e) { throw new IOException("Another program holds the clipboard. Try again."); } SwingUtilities.invokeLater(() -> message("The picture is copied.")); }));
		x += 8 + button(g, "Show in folder", x, y, false, () -> folder(p.getParent()));
		if (!p.toString().endsWith(".jpg")) x += 8 + button(g, gone, x, y, asks("bin"), () -> { if (twice("bin")) { shots.open(null); run(() -> { Shots.bin(p); shots.look(p.getParent()); }); } });
		button(g, "Close", x, y, false, () -> shots.open(null));
	}
	/** The lantern as the picture of the window: a simple one for small places, and the whole one. */
	static List<BufferedImage> icons() { List<BufferedImage> all = new ArrayList<>(); for (int n : new int[] {16, 24, 32, 48, 64, 96, 128, 256}) all.add(picture("icon-" + n)); return all; }
	private static BufferedImage picture(String name) { try (var in = View.class.getResourceAsStream("/" + name + ".png")) { return javax.imageio.ImageIO.read(in); } catch (IOException e) { throw new java.io.UncheckedIOException(e); } }
}
