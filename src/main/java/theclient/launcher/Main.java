package theclient.launcher;

import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/** Our own launcher. --folder PATH uses another folder. For the tests: --check says what a version needs, --picture FILE PAGE paints the window into a file. */
public final class Main {
	static final String VERSION = Main.class.getPackage().getImplementationVersion() == null ? "test" : Main.class.getPackage().getImplementationVersion();
	private Main() {}
	private static String after(List<String> a, String key) { int i = a.indexOf(key); return i < 0 || i + 1 >= a.size() ? null : a.get(i + 1); }
	public static void main(String[] args) throws Exception {
		List<String> a = Arrays.asList(args);
		String folder = after(a, "--folder"), picture = after(a, "--picture");
		if (picture == null && !a.contains("--check") && !a.contains("--prepare")) { System.setProperty("apple.awt.application.name", "TheClient"); System.setProperty("apple.laf.useScreenMenuBar", "true"); }
		Home home = new Home(folder == null ? Home.usualFolder() : Path.of(folder).toAbsolutePath());
		if (a.contains("--prepare")) { Game g = new Game(home.root, home.packs.get(0), new Game.Progress()); g.prepare(); System.out.println("missing " + g.missing().size()); java.nio.file.Files.write(home.root.resolve("command.txt"), g.command(Account.NOBODY, home.memory)); return; }
		if (a.contains("--check")) { check(home); return; }
		if (picture != null) { System.setProperty("java.awt.headless", "true"); View v = new View(home, false); v.setSize(1000, 620); v.page = List.of("News", "Settings", "Account").contains(String.valueOf(after(a, picture))) ? after(a, picture) : ""; BufferedImage i = new BufferedImage(1000, 620, BufferedImage.TYPE_INT_RGB); v.paint(i.createGraphics()); javax.imageio.ImageIO.write(i, "png", new File(picture)); System.exit(0); }
		SwingUtilities.invokeLater(() -> {
			JFrame f = new JFrame("TheClient");
			View v = new View(home, true);
			v.setPreferredSize(new Dimension(1000, 620));
			f.setContentPane(v); f.pack(); f.setMinimumSize(new Dimension(820, 540)); f.setIconImage(v.icon());
			f.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
			f.setLocationRelativeTo(null); Swap.arrive(f, v); f.setVisible(true); v.requestFocusInWindow();
		});
	}
	private static void check(Home home) throws IOException {
		for (Pack p : home.packs) {
			Game g = new Game(home.root, p, new Game.Progress());
			var need = g.missing(); long all = 0; for (var j : need) all += j.size();
			System.out.println(p.version() + " for " + p.game() + " needs " + need.size() + " files, " + (all >> 20) + " MB");
		}
	}
}