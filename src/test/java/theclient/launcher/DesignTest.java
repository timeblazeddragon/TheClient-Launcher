package theclient.launcher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import theclient.core.Account;
import theclient.core.Mail;
import theclient.core.Turn;

import static org.junit.jupiter.api.Assertions.*;

/** The parts of the new launcher: friends, crashes, copying, settings, time. */
class DesignTest {
	@TempDir Path dir;

	/** Public boards that only exist in the memory of the test. */
	private static final class Boards {
		final Map<String, List<String>> all = new ConcurrentHashMap<>(); final List<One> open = new ArrayList<>();
		final class One implements Mail.Board {
			Set<String> topics = Set.of(); BiConsumer<String, String> heard; boolean closed;
			@Override public boolean ready() { return !closed; }
			@Override public void post(int kind, String topic, String text, Consumer<String> done) { synchronized (Boards.this) { all.computeIfAbsent(topic, x -> new ArrayList<>()).add(text); for (One o : open) if (!o.closed && o.topics.contains(topic)) o.heard.accept(topic, text); } done.accept(""); }
			@Override public void listen(Set<String> t, BiConsumer<String, String> h) { synchronized (Boards.this) { topics = Set.copyOf(t); heard = h; for (String s : topics) for (String x : List.copyOf(all.getOrDefault(s, List.of()))) h.accept(s, x); } }
			@Override public void close() { closed = true; }
		}
		synchronized Mail.Board one() { One o = new One(); open.add(o); return o; }
	}
	private static void until(String what, BooleanSupplier yes) throws InterruptedException { for (int i = 0; i < 300; i++) { if (yes.getAsBoolean()) return; Thread.sleep(50); } fail(what); }
	private Path account(Boards b, String name) throws IOException { Path f = dir.resolve(name).resolve("account.txt"); Mail.Board x = b.one(); Mail.start(f, Account.create(x, name, "a long password 1", 300)); x.close(); return f; }

	@Test void friendsWriteToEachOther() throws Exception {
		Boards b = new Boards(); Path a = account(b, "Alex"), r = account(b, "Robin"); List<String> told = new java.util.concurrent.CopyOnWriteArrayList<>();
		Friends alex = new Friends(a, b::one, () -> { }, (k, s) -> told.add(s)), robin = new Friends(r, b::one, () -> { }, (k, s) -> { });
		alex.start(); robin.start(); assertEquals("Alex", alex.me());
		until("both are there", () -> alex.state() == Friends.State.ON && robin.state() == Friends.State.ON);
		alex.add("Robin");
		until("Robin is asked", () -> robin.rows().stream().anyMatch(x -> x.is() == Mail.Is.ASKS && x.name().equals("Alex")));
		assertEquals(1, robin.news());
		robin.answer(robin.rows().get(0).id(), true);
		until("they are friends", () -> alex.rows().stream().anyMatch(x -> x.is() == Mail.Is.FRIEND) && robin.rows().stream().anyMatch(x -> x.is() == Mail.Is.FRIEND));
		String toRobin = alex.rows().get(0).id(), toAlex = robin.rows().get(0).id();
		alex.chat(toRobin); alex.write(toRobin, "Hello  Robin"); alex.write(toRobin, "x".repeat(400));
		until("the messages arrive", () -> robin.rows().get(0).unread() == 2);
		robin.chat(toAlex); until("they can be read", () -> robin.lines().size() == 2 && robin.rows().get(0).unread() == 0);
		assertEquals(300, robin.lines().get(1).text().length());
		until("the writer sees that they arrived", () -> alex.lines().size() == 2 && alex.lines().stream().noneMatch(Friends.Line::waits));
		// the game wants the account: the launcher lets go, and takes it back later
		alex.pause(); Turn game = new Turn(a); assertTrue(game.take()); alex.resume();
		until("the game has them", () -> alex.state() == Friends.State.GAME);
		// what the game writes meanwhile can be read in the launcher, and the launcher does not touch it
		assertEquals("Robin", alex.rows().get(0).name()); alex.chat(toRobin); until("the old messages stay in sight", () -> alex.lines().size() == 2);
		String before = Files.readString(a), more = before + theclient.core.Wire.join("line", toRobin, "abc", "" + System.currentTimeMillis(), "1", "Written in the game") + "\n"; Files.writeString(a, more); Files.setLastModifiedTime(a, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 1000));
		until("the message from the game shows up", () -> alex.lines().size() == 3 && alex.lines().get(2).mine() && alex.lines().get(2).text().equals("Written in the game"));
		alex.write(toRobin, "not now"); Thread.sleep(1200); assertEquals(more, Files.readString(a), "only the game writes while it runs");
		robin.write(toAlex, "Are you there?"); Thread.sleep(500); game.release();
		until("back again, and nothing was lost", () -> alex.state() == Friends.State.ON && alex.lines().stream().anyMatch(l -> l.text().equals("Are you there?")) && alex.lines().stream().anyMatch(l -> l.text().equals("Written in the game")));
		new Turn(a).want(); until("it steps back for the game", () -> alex.state() == Friends.State.GAME); assertTrue(game.take(), "the lock is free"); game.release();
		alex.pause();
		robin.remove(toAlex); until("the friend is gone", () -> robin.rows().isEmpty()); robin.pause();
	}
	@Test void groupsAndPictures() throws Exception {
		Boards b = new Boards(); Path a = account(b, "Ada"), r = account(b, "Rob");
		Friends ada = new Friends(a, b::one, () -> { }, (k, s) -> { }), rob = new Friends(r, b::one, () -> { }, (k, s) -> { });
		ada.start(); rob.start(); until("both are there", () -> ada.state() == Friends.State.ON && rob.state() == Friends.State.ON);
		ada.add("Rob"); until("Rob is asked", () -> !rob.rows().isEmpty()); rob.answer(rob.rows().get(0).id(), true);
		until("they are friends", () -> ada.rows().stream().anyMatch(x -> x.is() == Mail.Is.FRIEND));
		String toRob = ada.rows().get(0).id();
		// the game makes the group, and the launcher shows it
		var f = Friends.class.getDeclaredField("mail"); f.setAccessible(true); Mail m = (Mail) f.get(ada);
		ada.run(() -> m.create("Builders", List.of(toRob)));
		until("both see the group", () -> ada.rows().get(0).group() && rob.rows().stream().anyMatch(Friends.Row::group));
		String g = ada.rows().get(0).id(); assertEquals(2, ada.rows().get(0).people()); rob.chat(g); ada.chat(g);
		ada.write(g, "Hello group"); until("Rob reads it with the name", () -> rob.lines().size() == 1 && rob.lines().get(0).from().equals("Ada"));
		Path shot = dir.resolve("shot.png"); var i = new java.awt.image.BufferedImage(1280, 720, java.awt.image.BufferedImage.TYPE_INT_RGB); var p = i.createGraphics(); p.setColor(java.awt.Color.ORANGE); p.fillRect(100, 100, 500, 300); p.dispose(); javax.imageio.ImageIO.write(i, "png", shot.toFile());
		ada.share(g, shot); until("the picture arrives", () -> rob.lines().size() == 2 && rob.lines().get(1).picture() != null);
		assertEquals(1280, theclient.core.Postcard.open(Files.readAllBytes(rob.lines().get(1).picture())).getWidth());
		// and the same is there while the game has the account
		rob.pause(); Turn game = new Turn(r); assertTrue(game.take()); rob.resume();
		until("read from the file", () -> rob.state() == Friends.State.GAME && rob.lines().size() == 2 && rob.lines().get(1).picture() != null && Files.exists(rob.lines().get(1).picture()) && rob.lines().get(0).from().equals("Ada"));
		game.release(); ada.leave(g); until("left", () -> ada.rows().stream().noneMatch(Friends.Row::group)); ada.pause(); rob.pause();
	}
	@Test void stepsBackWhenAnOlderGameWritesTheFile() throws Exception {
		Boards b = new Boards(); Path a = account(b, "Alex"); Friends f = new Friends(a, b::one, () -> { }, (k, s) -> { }); f.start();
		until("there", () -> f.state() == Friends.State.ON); Thread.sleep(4000);
		String other = Files.readString(a) + "told\t5\n"; Files.writeString(a, other); Files.setLastModifiedTime(a, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 60_000));
		until("it steps back", () -> f.state() == Friends.State.GAME); f.pause();
		assertEquals(other, Files.readString(a), "the file of the game is left alone");
	}

	private Path mod(Path folder, String file, String id, String name, String wants, String... classes) throws IOException {
		Files.createDirectories(folder); Path p = folder.resolve(file);
		try (var z = new ZipOutputStream(Files.newOutputStream(p))) { z.putNextEntry(new ZipEntry("fabric.mod.json")); z.write(("{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"version\":\"2.1\",\"depends\":{\"minecraft\":" + wants + "}}").getBytes(StandardCharsets.UTF_8)); for (String c : classes) z.putNextEntry(new ZipEntry(c)); }
		return p;
	}
	@Test void modsSayWhatTheyWorkWith() throws Exception {
		String[] yes = {"\"26.3\"", "\"*\"", "\">=26.1\"", "\"~26.3\"", "\"26.x\"", "[\"1.21\",\"26.3\"]", "\">=26.2 <27\""}, no = {"\"1.21.11\"", "\">26.3\"", "\"~26.2\"", "\"<26.3\"", "[]", "\">=26.2 <26.3\""};
		for (String s : yes) assertTrue(ModFile.read(mod(dir, "a.jar", "a", "A", s)).fits("26.3"), s);
		for (String s : no) assertFalse(ModFile.read(mod(dir, "a.jar", "a", "A", s)).fits("26.3"), s);
	}
	@Test void findsTheGuiltyMod() throws Exception {
		Path mods = dir.resolve("mods"); mod(mods, "good.jar", "good", "Good Mod", "\"26.3\"", "com/good/Good.class"); mod(mods, "bad.jar", "bad-mod", "Bad Mod", "\"1.21.1\"", "org/bad/Thing.class");
		var all = ModFile.all(mods);
		Crash c = Crash.read("---- Minecraft Crash Report ----\njava.lang.NullPointerException\n\tat net.minecraft.client.Minecraft.tick(Minecraft.java:5)\n\tat knot//org.bad.Thing.run(Thing.java:3)\n-- System Details --\n\tat com.good.Good.x(Good.java:1)", "", all, "26.3");
		assertEquals("Bad Mod", c.mod().name()); assertTrue(c.why().contains("does not say that it works with Minecraft 26.3"), c.why());
		assertEquals("Bad Mod", Crash.read("x\n\tat net.minecraft.world.Level.handler$abc000$bad_mod$tick(Level.java)", "", all, "26.3").mod().name());
		assertTrue(Crash.read("", "java.lang.OutOfMemoryError: Java heap space", all, "26.3").memory());
		assertNull(Crash.read("x\n\tat net.minecraft.client.Minecraft.tick(Minecraft.java:5)", "", all, "26.3").mod());
	}
	@Test void copiesWithoutTouchingTheOther() throws Exception {
		Path from = dir.resolve("other"), to = dir.resolve("mine");
		Files.createDirectories(from.resolve("saves/World/region")); Files.writeString(from.resolve("saves/World/level.dat"), "level"); Files.writeString(from.resolve("saves/World/region/r"), "region"); Files.writeString(from.resolve("saves/World/session.lock"), "x");
		Files.createDirectories(from.resolve("resourcepacks")); Files.writeString(from.resolve("resourcepacks/Pack.zip"), "pack"); Files.writeString(from.resolve("options.txt"), "theirs");
		mod(from.resolve("mods"), "fit.jar", "fit", "Fit", "\"26.3\""); mod(from.resolve("mods"), "old.jar", "old", "Old", "\"1.20\"");
		Files.createDirectories(to.resolve("saves/World")); Files.writeString(to.resolve("saves/World/level.dat"), "mine"); Files.writeString(to.resolve("options.txt"), "mine");
		Other o = Other.look("Other", from, "26.3"); assertEquals("1 world, 1 fitting mod, 1 resource pack", o.line());
		o.copy(Set.of("Worlds", "Mods", "Resource packs", "Settings"), to, new Game.Progress());
		assertEquals("mine", Files.readString(to.resolve("saves/World/level.dat"))); assertEquals("region", Files.readString(to.resolve("saves/World (2)/region/r"))); assertFalse(Files.exists(to.resolve("saves/World (2)/session.lock")));
		assertTrue(Files.exists(to.resolve("mods/fit.jar"))); assertFalse(Files.exists(to.resolve("mods/old.jar")));
		assertEquals("theirs", Files.readString(to.resolve("options.txt"))); assertEquals("mine", Files.readString(to.resolve("options-before.txt")));
		assertEquals("theirs", Files.readString(from.resolve("options.txt"))); assertTrue(Files.exists(from.resolve("saves/World/session.lock")));
		try (var s = Files.walk(to)) { assertTrue(s.noneMatch(p -> p.toString().endsWith(".copying"))); }
	}
	@Test void settingsForThisComputer() throws Exception {
		Path f = dir.resolve("options.txt"); Files.writeString(f, "fov:0.5\nrenderDistance:32\n");
		new Specs("i5", 8, 16, "Intel(R) Iris(R) Xe Graphics", "").write(f);
		assertEquals(List.of("fov:0.5", "renderDistance:12"), Files.readAllLines(f).subList(0, 2)); assertTrue(Files.readString(f).contains("renderClouds:\"fast\""));
		assertTrue(Specs.inside("AMD Radeon(TM) Graphics")); assertFalse(Specs.inside("NVIDIA GeForce RTX 4060")); assertFalse(Specs.inside("AMD Radeon RX 6600"));
		assertEquals("i5-1135G7", Specs.tidy("11th Gen Intel(R) Core(TM) i5-1135G7 @ 2.40GHz"));
	}
	@Test void theColorIsTheSameInBoth() throws Exception {
		Files.createDirectories(dir.resolve("packs")); Home h = new Home(dir); Path c = h.game().resolve("config/theclient.properties"); Files.createDirectories(c.getParent());
		Files.writeString(c, "a=1\ntheme.accentColor=" + Home.PLAIN + "\nb=2\n"); h.hue(); assertEquals(Home.GOLD, h.color, "gold stays until somebody picks something");
		h.hue(0xFF8FC4); assertEquals("a=1\ntheme.accentColor=" + 0xFF8FC4 + "\nb=2\n", Files.readString(c)); assertEquals(0xFF8FC4, new Home(dir).color);
		Files.writeString(c, "theme.accentColor=" + 0xA9EC5A + "\n"); assertEquals(0xA9EC5A, new Home(dir).color, "changed in the client");
	}
	@Test void countsTheTimeAndGivesLessMemory() throws Exception {
		Files.writeString(dir.resolve("launcher.json"), "{\"memory\":\"3\"}"); Home h = new Home(dir); assertEquals("", h.time());
		h.played(3 * 3600 + 60); assertEquals("3 hours played this week", new Home(dir).time());
		h.days.clear(); h.played(120); assertEquals("3 hours played, 2 minutes this week", h.time());
		assertEquals("41 hours", Home.time(41 * 3600)); assertTrue(Game.speed(1536, 8).contains("-Xmx1536M"));
	}
	/** Paints pages into files when asked with -Dpictures=FOLDER, to look at them. */
	@Test void paintsEveryPage() throws Exception {
		System.setProperty("java.awt.headless", "true"); Files.createDirectories(dir.resolve("packs"));
		for (String n : new String[] {"0.15.12", "0.15.11"}) try (var z = new ZipOutputStream(Files.newOutputStream(dir.resolve("packs/TheClient-" + n + ".mrpack")))) { z.putNextEntry(new ZipEntry("modrinth.index.json")); z.write(("{\"name\":\"TheClient\",\"versionId\":\"" + n + "\",\"dependencies\":{\"minecraft\":\"26.3\",\"fabric-loader\":\"0.20.1\"}}").getBytes(StandardCharsets.UTF_8)); z.putNextEntry(new ZipEntry("overrides/mods/theclient.jar")); }
		Home h = new Home(dir); h.played(41 * 3600); Path shots = Files.createDirectories(h.game().resolve("screenshots")); for (int k = 0; k < 7; k++) javax.imageio.ImageIO.write(View.lobbyPicture(k), "png", shots.resolve(k + ".png").toFile());
		String out = System.getProperty("pictures", "");
		for (int[] s : new int[][] {{1000, 620}, {820, 540}, {1500, 900}}) {
			View v = new View(h, false); v.setSize(s[0], s[1]);
			for (String p : View.PAGES) { v.go(p); BufferedImage i = new BufferedImage(s[0], s[1], BufferedImage.TYPE_INT_RGB); v.paint(i.createGraphics()); Thread.sleep(out.isEmpty() ? 20 : 1800); v.paint(i.createGraphics()); Thread.sleep(out.isEmpty() ? 0 : 1500); v.paint(i.createGraphics()); if (!out.isEmpty()) javax.imageio.ImageIO.write(i, "png", new java.io.File(out, p + "-" + s[0] + ".png")); }
			// Windows cannot delete a picture that is still being read
			for (Path p : v.shots.all) until("every picture is read", () -> v.shots.small(p) != null);
			v.go("Home"); v.work = new Game.Progress(); v.work.what = "Downloading Minecraft 26.3"; v.work.all = 400 << 20; v.work.done.set(230 << 20);
			for (int k = 0; k < 2; k++) { if (k == 1) { v.work = null; v.crash = new Crash("Minecraft crashed", "The mod Example Mod 2.1 probably caused it. It does not say that it works with Minecraft 26.3.", new ModFile(dir, "x", "Example Mod", "2.1", List.of()), false, ""); } BufferedImage i = new BufferedImage(s[0], s[1], BufferedImage.TYPE_INT_RGB); v.paint(i.createGraphics()); if (!out.isEmpty()) javax.imageio.ImageIO.write(i, "png", new java.io.File(out, (k == 0 ? "Loading-" : "Crash-") + s[0] + ".png")); }
		}
	}
	@Test void paintsFriends() throws Exception {
		System.setProperty("java.awt.headless", "true"); Boards b = new Boards(); Path a = account(b, "Alex"); Files.copy(a, dir.resolve("account.txt"));
		String[] names = {"Robin", "Sam", "Kim"}; List<Friends> others = new ArrayList<>();
		Friends alex = new Friends(dir.resolve("account.txt"), b::one, () -> { }, (k, s) -> { }); alex.start(); until("on", () -> alex.state() == Friends.State.ON);
		for (String n : names) { Friends o = new Friends(account(b, n), b::one, () -> { }, (k, s) -> { }); o.start(); others.add(o); until("on", () -> o.state() == Friends.State.ON); o.add("Alex"); }
		until("asked", () -> alex.rows().size() == 3); for (var r : alex.rows()) if (!r.name().equals("Kim")) alex.answer(r.id(), true);
		until("friends", () -> others.get(0).rows().get(0).is() == Mail.Is.FRIEND && others.get(1).rows().get(0).is() == Mail.Is.FRIEND);
		String me = others.get(0).rows().get(0).id(), robin = alex.rows().stream().filter(r -> r.name().equals("Robin")).findFirst().get().id();
		others.get(0).write(me, "Hey, want to play later?"); until("arrived", () -> alex.rows().stream().anyMatch(r -> r.unread() == 1));
		alex.write(robin, "Sure! I'm building a tower on the hill behind the village right now, come and see it when you have time."); alex.said(robin, new String[] {"here", "Robin", "", "host", "Sky base", "1", ""}); Thread.sleep(300);
		View v = new View(new Home(dir), false, alex); String out = System.getProperty("pictures", "");
		for (int k = 0; k < 2; k++) { if (k == 0) v.go("Friends"); else v.chat(robin); v.setSize(1000, 620); BufferedImage i = new BufferedImage(1000, 620, BufferedImage.TYPE_INT_RGB); for (int j = 0; j < 3; j++) { Thread.sleep(400); v.paint(i.createGraphics()); } if (!out.isEmpty()) javax.imageio.ImageIO.write(i, "png", new java.io.File(out, k == 0 ? "Friends-full.png" : "Chat.png")); }
		alex.pause(); for (Friends o : others) o.pause();
	}
}
