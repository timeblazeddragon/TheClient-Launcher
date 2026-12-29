package theclient.launcher;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** What this computer has, and which settings fit it. Nothing of this leaves the computer. */
record Specs(String processor, int cores, long gigabytes, String graphics, String screen) {
	private static String ask(String... command) {
		try {
			Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
			if (!p.waitFor(5, TimeUnit.SECONDS)) { p.destroy(); return ""; }
			return new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) { return ""; } catch (InterruptedException e) { Thread.currentThread().interrupt(); return ""; }
	}
	private static List<String> registry(String key, String name) { List<String> out = new ArrayList<>(); for (String l : ask("reg", "query", key, "/s", "/v", name).split("\\R")) { int i = l.indexOf("REG_SZ"); if (i > 0 && l.contains(name)) out.add(l.substring(i + 6).strip()); } return out; }
	static String tidy(String s) { return s.replaceAll("\\((R|TM|C)\\)|\\bCPU\\b|\\d+th Gen|@.*|\\d+-Core Processor|with Radeon.*|Graphics( Family)?$", " ").replaceAll("\\s+", " ").strip().replace("Intel Core ", "").strip(); }
	static long memory() { try { return Math.round(((com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean()).getTotalMemorySize() / (double) (1L << 30)); } catch (Throwable e) { return 8; } }
	static Specs look() {
		String cpu = "", gpu = "", screen = "";
		if (Game.system().equals("windows")) {
			cpu = registry("HKLM\\HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "ProcessorNameString").stream().findFirst().orElse("");
			// the strongest one: a real graphics card before the one in the processor
			for (String s : registry("HKLM\\SYSTEM\\CurrentControlSet\\Control\\Class\\{4d36e968-e325-11ce-bfc1-08002be10318}", "DriverDesc")) if (!s.contains("Basic") && !s.contains("Virtual") && !s.contains("Remote") && (gpu.isEmpty() || inside(gpu) && !inside(s))) gpu = s;
		} else if (Game.system().equals("osx")) { cpu = ask("sysctl", "-n", "machdep.cpu.brand_string").strip(); if (cpu.startsWith("Apple")) gpu = cpu; }
		else cpu = ask("sh", "-c", "grep -m1 'model name' /proc/cpuinfo | cut -d: -f2").strip();
		if (!GraphicsEnvironment.isHeadless()) try { var m = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDisplayMode(); screen = m.getWidth() + " x " + m.getHeight() + (m.getRefreshRate() > 0 ? ", " + m.getRefreshRate() + " Hz" : ""); } catch (java.awt.HeadlessException e) { /* then not */ }
		return new Specs(tidy(cpu), Runtime.getRuntime().availableProcessors(), memory(), gpu, screen);
	}
	/** Graphics that are a part of the processor. */
	static boolean inside(String g) { return g.isEmpty() || g.contains("Intel") && !g.contains("Arc") || g.matches(".*Radeon(\\(TM\\))? (Vega.*|\\d+M|Graphics).*") || g.equals("AMD Radeon(TM) Graphics"); }
	/** More than 2 GB only helps with many mods, and takes memory away from everything else. */
	int megabytes() { return gigabytes < 6 ? 1536 : 2048; }
	int view() { return gigabytes < 6 ? 8 : inside(graphics) ? cores <= 4 ? 10 : 12 : 16; }
	String line() { return (megabytes() == 2048 ? "2" : "1.5") + " GB memory, view distance " + view() + (inside(graphics) ? ", flat clouds." : ", full clouds."); }
	/** Puts the fitting settings into Minecraft's own file. Everything else in it stays. */
	void write(Path options) throws IOException {
		Map<String, String> set = Map.of("renderDistance", "" + view(), "simulationDistance", "" + Math.min(8, view()), "renderClouds", inside(graphics) ? "\"fast\"" : "\"true\"");
		List<String> out = new ArrayList<>(), left = new ArrayList<>(set.keySet());
		if (Files.exists(options)) for (String l : Files.readAllLines(options, StandardCharsets.UTF_8)) { int i = l.indexOf(':'); String k = i < 0 ? "" : l.substring(0, i); if (set.containsKey(k)) { left.remove(k); out.add(k + ":" + set.get(k)); } else out.add(l); }
		for (String k : left) out.add(k + ":" + set.get(k));
		Path half = options.resolveSibling("options.txt.part"); Files.write(half, out, StandardCharsets.UTF_8); Files.move(half, options, StandardCopyOption.REPLACE_EXISTING);
	}
}
