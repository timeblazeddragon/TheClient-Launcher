package theclient.core;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

/** Pictures between friends. They are made so small that one fits into a note. Slow, so never on the thread of a game or window. */
public final class Postcard {
	/** So many bytes a picture may have, and so many dots on one side. */
	public static final int MOST = 54_000, WIDEST = 1920;
	/** Width, and the worst quality in percent that is still fine there. Sharp ones come first. */
	private static final int[][] TRIES = {{1280, 60}, {960, 50}, {854, 45}, {720, 40}, {560, 35}, {400, 20}, {240, 10}};
	private Postcard() {}

	public static byte[] pack(BufferedImage full) throws IOException {
		for (int[] t : TRIES) {
			if (t[0] > full.getWidth() && t[0] > 400) continue;
			BufferedImage small = fit(full, Math.min(t[0], full.getWidth()));
			// the worst one first, because when that is too big the others are as well
			byte[] best = jpeg(small, t[1] / 100f);
			if (best.length > MOST) continue;
			for (int q = t[1] + 10; q <= 90; q += 10) { byte[] b = jpeg(small, q / 100f); if (b.length > MOST) break; best = b; }
			return best;
		}
		throw new IOException("the picture is too big");
	}
	private static BufferedImage fit(BufferedImage in, int w) {
		int h = Math.max(1, Math.min(WIDEST, (int) Math.round(in.getHeight() * (double) w / in.getWidth())));
		// halves first, so that no dots are left out
		while (in.getWidth() / 2 >= w && in.getHeight() / 2 >= h) in = scale(in, in.getWidth() / 2, in.getHeight() / 2);
		return scale(in, w, h);
	}
	private static BufferedImage scale(BufferedImage in, int w, int h) {
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(in, 0, 0, w, h, null);
		g.dispose();
		return out;
	}
	private static byte[] jpeg(BufferedImage in, float quality) throws IOException {
		ImageWriter w = ImageIO.getImageWritersByFormatName("jpeg").next();
		ByteArrayOutputStream b = new ByteArrayOutputStream();
		try (ImageOutputStream o = ImageIO.createImageOutputStream(b)) {
			ImageWriteParam p = w.getDefaultWriteParam();
			p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT); p.setCompressionQuality(quality);
			w.setOutput(o);
			w.write(null, new IIOImage(in, null, null), p);
		} finally { w.dispose(); }
		return b.toByteArray();
	}
	/** Whether this can be such a picture at all. */
	static boolean looks(byte[] b) { return b.length > 100 && b.length <= MOST && (b[0] & 255) == 0xFF && (b[1] & 255) == 0xD8 && (b[2] & 255) == 0xFF; }
	/** Reads what somebody else has sent. Its size is checked before anything is unpacked. */
	public static BufferedImage open(byte[] b) throws IOException {
		if (!looks(b)) throw new IOException("not a picture");
		Iterator<ImageReader> all = ImageIO.getImageReadersByFormatName("jpeg");
		ImageReader r = all.next();
		try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(b))) {
			r.setInput(in, true, true);
			if (r.getWidth(0) > WIDEST || r.getHeight(0) > WIDEST) throw new IOException("too large");
			return r.read(0);
		} catch (RuntimeException e) { throw new IOException(e); } finally { r.dispose(); }
	}
}
