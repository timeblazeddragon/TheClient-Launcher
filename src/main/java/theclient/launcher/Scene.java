package theclient.launcher;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Random;

/** A night plaza with one portal for every version, painted by hand in big pixels. */
final class Scene {
	private static final int[] GLOW = {0x5DDCFF, 0xB8A2FF, 0xFF8FC4, 0xA9EC5A, 0xFFB44F, 0xFF8D7D};
	private BufferedImage still;
	private static int mix(int a, int b, double t) { t = Math.max(0, Math.min(1, t)); int o = 0; for (int s = 16; s >= 0; s -= 8) o = o << 8 | (int) Math.round((a >> s & 255) * (1 - t) + (b >> s & 255) * t); return o; }
	private static void box(Graphics2D g, int c, double x, double y, double w, double h) { g.setColor(new Color(c)); g.fillRect((int) Math.round(x), (int) Math.round(y), (int) Math.round(w), (int) Math.round(h)); }
	static int color(Pack p) { return GLOW[Math.floorMod(Math.floorMod(p.version().hashCode(), 97) * 5 + 1, GLOW.length)]; }

	private void still(int w, int h) {
		still = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = still.createGraphics(); Random r = new Random(7);
		int ground = h * 62 / 100;
		for (int y = 0; y < ground; y += 4) box(g, mix(0x0A0720, 0x4A3586, y / (double) ground), 0, y, w, 4);
		for (int i = 0; i < w * ground / 320; i++) { int c = r.nextInt(4) == 0 ? 0xFFFFFF : 0x9A8FD0; box(g, c, r.nextInt(w), r.nextInt(ground * 3 / 4), 1, 1); }
		box(g, 0xF4F0FF, w * .82, h * .1, 13, 13); box(g, 0xD9D2F2, w * .82 + 8, h * .1 + 3, 3, 3); box(g, 0xD9D2F2, w * .82 + 3, h * .1 + 7, 2, 2);
		for (int layer = 0; layer < 2; layer++) for (int x = 0; x < w; x += 4) { double up = (Math.sin(x * .021 + layer * 2) + Math.sin(x * .047 + layer)) * 9 + 22 - layer * 12; box(g, layer == 0 ? 0x2A2058 : 0x1F1846, x, ground - up, 4, up); }
		// cherry trees on both sides
		for (int i = 0; i < 9; i++) {
			int x = i < 5 ? i * 17 - 10 : w - (i - 5) * 19 - 20, y = ground - 34 - (i * 37 % 13), s = 30;
			box(g, 0x33213A, x + s / 2 - 2, y + 18, 5, ground - y - 10);
			for (int k = 0; k < 26; k++) { int bx = x + r.nextInt(s) - 3, by = y + r.nextInt(24) - 2; box(g, new int[] {0x6A4BA8, 0x8259BC, 0xA06FCB, 0x573C92}[k * 4 / 26], bx, by, 8, 7); }
		}
		for (int y = ground; y < h; y += 5) for (int x = 0; x < w + 9; x += 9) {
			int shift = (y / 5 & 1) * 4; double far = (y - ground) / (double) (h - ground);
			box(g, mix(0x3A3F66, 0x1E2140, far * .8 + r.nextDouble() * .22), x - shift, y, 9, 5);
			box(g, mix(0x272B4C, 0x15172E, far), x - shift, y + 4, 9, 1);
		}
		// grass at the edge of the stones
		for (int x = 0; x < w; x += 3) box(g, x % 2 == 0 ? 0x24493C : 0x2D5944, x, ground - 2 + r.nextInt(2), 3, 4);
		g.dispose();
	}
	/** at is the place of the list, so 1.5 is between the second and the third. full is 0 to 1 while a version loads, or -1. */
	void draw(Graphics2D g, int w, int h, java.util.List<Pack> packs, double at, double time, double full) {
		if (still == null || still.getWidth() != w || still.getHeight() != h) still(w, h);
		g.drawImage(still, 0, 0, null);
		int ground = h * 62 / 100;
		for (int pass = 3; pass >= 0; pass--) for (int i = 0; i < packs.size(); i++) {
			double d = i - at; if (Math.round(Math.abs(d)) != pass) continue;
			double size = 1 - Math.min(.45, Math.abs(d) * .3), x = w / 2.0 + d * w * .27;
			if (x < -40 || x > w + 40) continue;
			portal(g, x, ground + 14 * size, size, color(packs.get(i)), i * 9 + 3, time, Math.abs(d) < .5 ? full : -1, Math.abs(d) < .5);
		}
		for (int i = 0; i < 26; i++) { double p = (time * (.02 + i % 5 * .006) + i * .137) % 1; box(g, 0xE6A9E0, (i * 71 + Math.sin(time * .6 + i) * 9) % w, p * h, 2, 1); }
	}
	/** Two big stones wide pillars, a lintel, gold edges, lamps and a small world behind. */
	private static void portal(Graphics2D g, double x, double y, double s, int glow, int seed, double time, double full, boolean near) {
		double w = 58 * s, h = 84 * s, p = 11 * s; int dim = near ? 0 : 0x15142D;
		double t = near ? 0 : .35;
		if (near) for (int i = 0; i < 6; i++) { g.setColor(new Color(glow >> 16 & 255, glow >> 8 & 255, glow & 255, 16)); g.fillRect((int) (x - w * .75 - i * 5), (int) (y + i * 2), (int) (w * 1.5 + i * 10), 4); }
		int top = mix(mix(glow, 0x15142D, .45), dim, t), low = mix(mix(glow, 0xFFFFFF, .25), dim, t);
		for (int k = 0; k < 12; k++) box(g, mix(top, low, k / 11.0), x - w / 2 + p, y - h + p + k * (h - p) / 12, w - p * 2, (h - p) / 12 + 1);
		Random r = new Random(seed);
		for (int k = 0; k < 9; k++) { double hx = x - w / 2 + p + k * (w - p * 2) / 9, up = (6 + r.nextInt(14)) * s; box(g, mix(mix(glow, 0x15142D, .62), dim, t), hx, y - up, (w - p * 2) / 9 + 1, up); }
		// it fills up with light while its files arrive
		if (full >= 0) { double up = (h - p) * full; g.setColor(new Color(255, 214, 92, 120)); g.fillRect((int) (x - w / 2 + p), (int) (y - up), (int) (w - p * 2), (int) up); }
		for (int k = 0; k < 7; k++) { double q = (time * .12 + k * .143) % 1; box(g, mix(0xFFFFFF, dim, t), x - w / 2 + p + 2 + (k * 13 * s) % Math.max(1, w - p * 2 - 4), y - 4 - q * (h - p - 8), 1, 1); }
		for (int side = -1; side <= 1; side += 2) {
			double px = side < 0 ? x - w / 2 : x + w / 2 - p;
			for (int k = 0; k < 7; k++) { box(g, mix(k % 2 == 0 ? 0x4C5078 : 0x3F4368, dim, t), px, y - h + k * h / 7, p, h / 7 + 1); box(g, mix(0x2A2D4C, dim, t), px, y - h + (k + 1) * h / 7 - 1, p, 1); }
			box(g, mix(0xD9A441, dim, t), side < 0 ? px + p - 2 * s : px, y - h + p, Math.max(1, 2 * s), h - p);
			box(g, mix(0xFFD98A, dim, t * .6), px - 1, y - h - 9 * s, p + 2, 9 * s); box(g, mix(0xFFF6D8, dim, t * .6), px + 2 * s, y - h - 7 * s, p - 4 * s, 5 * s);
		}
		for (int k = 0; k < 6; k++) box(g, mix(k % 2 == 0 ? 0x565B88 : 0x474B74, dim, t), x - w / 2 + p + k * (w - p * 2) / 6, y - h, (w - p * 2) / 6 + 1, p * .8);
		box(g, mix(0x9A6BFF, dim, t), x - 4 * s, y - h - 2 * s, 8 * s, 9 * s); box(g, mix(0xC9AEFF, dim, t), x - 2 * s, y - h, 3 * s, 4 * s);
	}
}