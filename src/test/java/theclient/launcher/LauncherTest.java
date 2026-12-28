package theclient.launcher;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class LauncherTest {
	@TempDir Path dir;
	private HttpServer server;
	private final Map<String, byte[]> files = new HashMap<>();

	@BeforeEach void open() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", x -> { byte[] b = files.get(x.getRequestURI().getPath()); x.sendResponseHeaders(b == null ? 404 : 200, b == null ? -1 : b.length); if (b != null) x.getResponseBody().write(b); x.close(); });
		server.start();
		Net.SWAP.put("https://test/", "http://127.0.0.1:" + server.getAddress().getPort() + "/");
		Home.other = "https://test/versions.json";
	}
	@AfterEach void close() { server.stop(0); Net.SWAP.clear(); Home.other = null; }

	private static byte[] zip(String... namesAndTexts) throws IOException {
		var out = new ByteArrayOutputStream();
		try (var z = new ZipOutputStream(out)) { for (int i = 0; i < namesAndTexts.length; i += 2) { z.putNextEntry(new ZipEntry(namesAndTexts[i])); z.write(namesAndTexts[i + 1].getBytes(StandardCharsets.UTF_8)); z.closeEntry(); } }
		return out.toByteArray();
	}
	private static byte[] pack(String version, String... more) throws IOException {
		String[] all = new String[4 + more.length];
		all[0] = "modrinth.index.json"; all[1] = "{\"name\":\"TheClient\",\"versionId\":\"" + version + "\",\"dependencies\":{\"minecraft\":\"26.3\",\"fabric-loader\":\"0.20.1\"}}";
		all[2] = "overrides/mods/theclient.jar"; all[3] = "jar " + version;
		System.arraycopy(more, 0, all, 4, more.length);
		return zip(all);
	}
	private static String sha(byte[] b) throws Exception { return Net.hex(MessageDigest.getInstance("SHA-256").digest(b)); }
	private void feed(String version, byte[] pack, String sum) {
		files.put("/p.mrpack", pack);
		files.put("/versions.json", ("{\"versions\":[{\"version\":\"" + version + "\",\"pack\":\"https://test/p.mrpack\",\"packSha256\":\"" + sum + "\",\"packSize\":" + pack.length + "}]}").getBytes(StandardCharsets.UTF_8));
	}
	private Home home() throws IOException { Home h = new Home(dir); Files.createDirectories(h.packs()); h.look(); return h; }

	@Test void loadsANewerVersion() throws Exception {
		Home h = home();
		byte[] p = pack("99.1.0");
		feed("99.1.0", p, sha(p));
		assertEquals("99.1.0", h.update());
		assertEquals("99.1.0", h.packs.get(0).version());
		assertEquals("", h.update(), "the second time there is nothing new");
	}
	@Test void aNewerLauncherIsReadyOnlyWhenItIsWhole() throws Exception {
		String was = Home.mine; Home.mine = "1.0.0";
		try {
			byte[] jar = zip("a.txt", "new launcher"); files.put("/l.jar", jar);
			for (String version : new String[] {"1.0.0", "0.9", "99.0.1"}) {
				Home h = home();
				files.put("/versions.json", ("{\"versions\":[],\"launcher\":{\"version\":\"" + version + "\",\"jar\":\"https://test/l.jar\",\"sha256\":\"" + sha(jar) + "\",\"size\":" + jar.length + "}}").getBytes(StandardCharsets.UTF_8));
				h.update();
				if (version.equals("99.0.1")) assertArrayEquals(jar, Files.readAllBytes(h.next)); else assertNull(h.next, version);
			}
			files.put("/versions.json", ("{\"versions\":[],\"launcher\":{\"version\":\"99.0.2\",\"jar\":\"https://test/l.jar\",\"sha256\":\"" + "0".repeat(64) + "\",\"size\":" + jar.length + "}}").getBytes(StandardCharsets.UTF_8));
			Home h = home();
			assertThrows(IOException.class, h::update);
			assertNull(h.next);
		} finally { Home.mine = was; }
	}
	@Test void newsComeWithTheList() throws Exception {
		Home h = home();
		int own = h.news.size();
		files.put("/versions.json", "{\"versions\":[{\"version\":\"99.1.0\",\"news\":{\"title\":\"Big one\",\"lines\":[\"First \\\"line\\\"\",\"Second\"]}},{\"version\":\"0.15.7\"}]}".getBytes(StandardCharsets.UTF_8));
		h.update();
		assertEquals(new Note("99.1.0", "Big one", java.util.List.of("First \"line\"", "Second")), h.news.get(0));
		assertEquals(own + 1, h.news.size(), "the older news stay");
		assertEquals(h.news, new Home(dir).news, "they are there without internet too");
		Files.writeString(dir.resolve("news.json"), "broken");
		assertEquals(own, new Home(dir).news.size());
	}
	@Test void refusesADamagedVersion() throws Exception {
		Home h = home();
		int before = h.packs.size();
		feed("99.1.0", pack("99.1.0"), "0".repeat(64));
		assertThrows(IOException.class, h::update);
		h.look();
		assertEquals(before, h.packs.size());
		try (var s = Files.list(h.packs())) { assertTrue(s.noneMatch(f -> f.toString().endsWith(".new") || f.toString().endsWith(".part")), "nothing is left behind"); }
	}
	@Test void refusesAVersionWithAnotherNameInside() throws Exception {
		Home h = home();
		byte[] p = pack("99.0.0");
		feed("99.1.0", p, sha(p));
		assertThrows(IOException.class, h::update);
	}
	@Test void olderVersionsAreLeftAlone() throws Exception {
		Home h = home();
		Files.write(h.packs().resolve("TheClient-50.0.0.mrpack"), pack("50.0.0"));
		h.look();
		byte[] p = pack("49.0.0");
		feed("49.0.0", p, sha(p));
		assertEquals("", h.update());
	}
	@Test void newestFirst() {
		assertTrue(Pack.NEWEST.compare("0.15.0", "0.9.0") < 0);
		assertTrue(Pack.NEWEST.compare("1.0.0", "0.99.9") < 0);
		assertEquals(0, Pack.NEWEST.compare("0.14.0", "0.14.0"));
	}
	@Test void aPackStaysInItsFolder() throws Exception {
		Path f = dir.resolve("bad.mrpack");
		Files.write(f, pack("1.0.0", "overrides/../../outside.txt", "bad"));
		Path game = Files.createDirectories(dir.resolve("a/b/game")), mods = Files.createDirectories(dir.resolve("a/b/mods"));
		assertThrows(IOException.class, () -> Pack.read(f).unpack(mods, game));
		assertFalse(Files.exists(dir.resolve("a/outside.txt")));
	}
	@Test void ownSettingsAreKept() throws Exception {
		Path f = dir.resolve("good.mrpack"), game = Files.createDirectories(dir.resolve("game")), mods = Files.createDirectories(dir.resolve("mods"));
		Files.write(f, pack("1.0.0", "overrides/options.txt", "new"));
		Files.writeString(game.resolve("options.txt"), "mine");
		assertEquals(1, Pack.read(f).unpack(mods, game).size());
		assertEquals("mine", Files.readString(game.resolve("options.txt")));
	}
	@Test void otherFilesAreNoVersion() throws Exception {
		Path f = dir.resolve("x.mrpack");
		Files.write(f, zip("hello.txt", "hello"));
		assertThrows(IOException.class, () -> Pack.read(f));
	}
	@Test void onlySafeAddresses() { assertThrows(IOException.class, () -> Net.text("http://example.com/")); }
	@Test void aBrokenDownloadGetsNoName() {
		files.put("/a", "hello".getBytes(StandardCharsets.UTF_8));
		Path to = dir.resolve("a.txt");
		assertThrows(IOException.class, () -> Net.load(new Net.Job("https://test/a", to, "0".repeat(40), 5), new AtomicLong(), new AtomicBoolean()));
		assertFalse(Files.exists(to));
	}
}
