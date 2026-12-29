package theclient.launcher;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;

/** The lantern, drawn as shapes on a field of 100 x 100, so it is sharp at every size. */
final class Lantern {
	private static final Path2D FRAME = new Path2D.Double(Path2D.WIND_EVEN_ODD), GLASS = new Path2D.Double(), STAR = new Path2D.Double();
	private static void add(Path2D to, double... p) { to.moveTo(p[0], p[1]); for (int i = 2; i < p.length; i += 2) to.lineTo(p[i], p[i + 1]); to.closePath(); }
	static {
		add(FRAME, 33, 24, 33, 13, 42, 3, 58, 3, 67, 13, 67, 24, 84, 43, 84, 82, 90, 82, 90, 97, 10, 97, 10, 82, 16, 82, 16, 43);
		add(FRAME, 43, 22, 57, 22, 57, 17, 54, 13, 46, 13, 43, 17);
		add(FRAME, 27, 77, 27, 47, 40, 33, 60, 33, 73, 47, 73, 77);
		add(GLASS, 26.5, 77.5, 26.5, 47, 39.8, 32.5, 60.2, 32.5, 73.5, 47, 73.5, 77.5);
		STAR.moveTo(50, 36); STAR.quadTo(52.72, 52.3, 67, 55.5); STAR.quadTo(52.72, 58.7, 50, 75); STAR.quadTo(47.28, 58.7, 33, 55.5); STAR.quadTo(47.28, 52.3, 50, 36); STAR.closePath();
	}
	private Lantern() {}
	static void draw(Graphics2D on, double x, double y, double size) { draw(on, x, y, size, 1, 1); }
	/** light is how far the glass is filled, from 0 to 1, and star how bright the star is. */
	static void draw(Graphics2D on, double x, double y, double size, double light, double star) {
		Graphics2D g = (Graphics2D) on.create(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.translate(x, y); g.scale(size / 100, size / 100);
		var all = g.getClip(); double top = 78 - 46 * light;
		if (light < 1) { g.setColor(new Color(0x2A2150)); g.fill(GLASS); g.clip(new Rectangle2D.Double(0, top, 100, 100 - top)); }
		g.setColor(new Color(0x7A55E6)); g.fill(GLASS); g.setClip(all); g.setColor(new Color(0xFFD65C)); g.fill(FRAME);
		var old = g.getClip(); g.clip(new Rectangle2D.Double(50, light < 1 ? top : 0, 50, 100)); g.setColor(new Color(0x5A38C4)); g.fill(GLASS); g.setClip(old);
		g.clip(new Rectangle2D.Double(50, 0, 50, 100)); g.setColor(new Color(0xF0A92E)); g.fill(FRAME); g.setClip(old);
		g.setColor(new Color(255, 255, 255, (int) (255 * star))); g.fill(STAR); g.dispose();
	}
}
