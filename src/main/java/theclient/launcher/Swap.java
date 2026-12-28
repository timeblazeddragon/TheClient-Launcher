package theclient.launcher;

import java.awt.Frame;
import java.awt.Rectangle;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/** Changes to a newer launcher without closing the app, so the taskbar and the Dock keep its name and picture. */
final class Swap {
	private static final String PLACE = "theclient.window", SAID = "theclient.message", BEFORE = "theclient.swapped";
	private Swap() {}

	/** Opens the window of the newer launcher and closes ours. When the new one does not open, ours stays. */
	static void to(Path jar, Path root, View old) {
		// a launcher with a wrong number inside would change to itself forever
		if (jar.toString().equals(System.getProperty(BEFORE))) return;
		System.setProperty(BEFORE, jar.toString());
		Frame mine = (Frame) SwingUtilities.getWindowAncestor(old);
		Rectangle r = mine.getBounds();
		System.setProperty(PLACE, r.x + " " + r.y + " " + r.width + " " + r.height + " " + mine.getExtendedState() + " " + mine.isActive());
		System.setProperty(SAID, (old.message().isEmpty() ? "" : old.message() + " ") + "The launcher was updated.");
		try {
			var loader = new URLClassLoader("launcher", new URL[] {jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
			Class.forName("theclient.launcher.Main", true, loader).getMethod("main", String[].class).invoke(null, (Object) new String[] {"--folder", root.toString()});
		} catch (Exception | LinkageError e) { failed(e); return; }
		// its window is made by an event that waits before this one
		SwingUtilities.invokeLater(() -> {
			for (Frame f : Frame.getFrames()) if (f != mine && f.isShowing()) { old.end(); mine.dispose(); return; }
			failed(null);
		});
	}
	private static void failed(Throwable e) {
		System.clearProperty(PLACE); System.clearProperty(SAID);
		System.err.println("The new launcher did not open, so this one stays: " + e);
	}
	/** In the new launcher: takes the place of the old window. */
	static void arrive(JFrame f, View v) {
		String s = System.getProperty(PLACE), said = System.getProperty(SAID);
		System.clearProperty(PLACE); System.clearProperty(SAID);
		if (s == null) return;
		String[] p = s.split(" ");
		try {
			f.setBounds(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
			f.setExtendedState(Integer.parseInt(p[4])); f.setAutoRequestFocus(Boolean.parseBoolean(p[5]));
		} catch (RuntimeException e) { f.setLocationRelativeTo(null); }
		if (said != null) v.message(said);
	}
}