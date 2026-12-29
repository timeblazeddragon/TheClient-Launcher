package theclient.launcher;

import java.awt.Desktop;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;

/** The screenshots of the game. Small copies are made in the background, only for the ones that are in sight. */
final class Shots {
	private static final BufferedImage NONE = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
	private final ExecutorService own = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "TheClient pictures"); t.setDaemon(true); return t; });
	private final Map<Path, BufferedImage> small = new ConcurrentHashMap<>();
	private final Runnable changed;
	volatile List<Path> all = List.of();
	volatile Path open;
	volatile BufferedImage big;
	Shots(Runnable changed) { this.changed = changed; }
	void look(Path folder) {
		own.execute(() -> {
			List<Path> found = List.of();
			if (Files.isDirectory(folder)) try (var s = Files.list(folder)) { found = s.filter(p -> p.toString().toLowerCase().endsWith(".png")).sorted((a, b) -> Long.compare(b.toFile().lastModified(), a.toFile().lastModified())).toList(); } catch (IOException e) { /* then none */ }
			all = found; small.keySet().retainAll(found); changed.run();
		});
	}
	/** The small copy, or null while it is on its way. */
	BufferedImage small(Path p) {
		BufferedImage i = small.putIfAbsent(p, NONE);
		if (i == null) own.execute(() -> { try { small.put(p, load(p, 640, 360)); } catch (IOException | RuntimeException e) { System.err.println("Not a picture: " + p.getFileName()); } changed.run(); });
		return i == NONE ? null : i;
	}
	void open(Path p) { open = p; big = null; if (p != null) own.execute(() -> { try { BufferedImage i = load(p, 1920, 1080); if (p.equals(open)) big = i; } catch (IOException | RuntimeException e) { open = null; } changed.run(); }); }
	private static BufferedImage load(Path p, int w, int h) throws IOException {
		// pictures of friends are looked at before they are unpacked
		BufferedImage i = p.toString().endsWith(".jpg") ? theclient.core.Postcard.open(Files.readAllBytes(p)) : ImageIO.read(p.toFile());
		if (i == null) throw new IOException("no picture");
		double s = Math.min(1, Math.max(w / (double) i.getWidth(), h / (double) i.getHeight()));
		BufferedImage out = new BufferedImage(Math.max(1, (int) (i.getWidth() * s)), Math.max(1, (int) (i.getHeight() * s)), BufferedImage.TYPE_INT_RGB);
		Graphics2D g = out.createGraphics(); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(i, 0, 0, out.getWidth(), out.getHeight(), null); g.dispose();
		return out;
	}
	/** Puts the whole picture into the clipboard. */
	static void copy(Path p) throws IOException {
		BufferedImage read = ImageIO.read(p.toFile()), i = new BufferedImage(read.getWidth(), read.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D g = i.createGraphics(); g.drawImage(read, 0, 0, null); g.dispose();
		Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new Transferable() {
			@Override public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[] {DataFlavor.imageFlavor}; }
			@Override public boolean isDataFlavorSupported(DataFlavor f) { return f.equals(DataFlavor.imageFlavor); }
			@Override public Image getTransferData(DataFlavor f) { return i; }
		}, null);
	}
	/** Into the recycle bin, never away for good. */
	static void bin(Path p) throws IOException { if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH) || !Desktop.getDesktop().moveToTrash(p.toFile())) throw new IOException("The picture could not be moved to the recycle bin."); }
}
