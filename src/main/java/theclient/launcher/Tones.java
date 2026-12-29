package theclient.launcher;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/** Small soft notes, made while they play, so there are no sound files. A computer without sound simply stays quiet. */
final class Tones {
	private static final AudioFormat FORM = new AudioFormat(44100, 16, 1, true, false);
	private final ScheduledExecutorService own = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "TheClient sounds"); t.setDaemon(true); return t; });
	private SourceDataLine line;
	private ScheduledFuture<?> end;
	boolean on = true;
	void click() { play(.12, 520); }
	void done() { play(.55, 660, 990); }
	void note() { play(.4, 784, 1175); }
	void bad() { play(.35, 300); }
	private void play(double long_, double... notes) {
		if (on) own.execute(() -> {
			try {
				if (line == null) { line = AudioSystem.getSourceDataLine(FORM); line.open(FORM, 8820); line.start(); }
				byte[] b = wave(long_, notes); line.write(b, 0, b.length);
				if (end != null) end.cancel(false);
				// an open line keeps the sound of the computer awake
				end = own.schedule(() -> { if (line != null) { line.drain(); line.close(); line = null; } }, 4, TimeUnit.SECONDS);
			} catch (Exception | LinkageError e) { line = null; on = false; }
		});
	}
	/** Each note starts a little after the one before and fades away. */
	static byte[] wave(double length, double... notes) {
		int n = (int) (44100 * (length + .12 * (notes.length - 1))); byte[] out = new byte[n * 2];
		for (int i = 0; i < n; i++) {
			double v = 0;
			for (int k = 0; k < notes.length; k++) { double t = i / 44100.0 - .12 * k; if (t < 0 || t > length) continue; double p = t * notes[k] % 1; v += (4 * Math.abs(p - .5) - 1) * Math.min(1, t * 400) * Math.pow(1 - t / length, 2.5); }
			int s = (int) (v * 1800); out[i * 2] = (byte) s; out[i * 2 + 1] = (byte) (s >> 8);
		}
		return out;
	}
}
