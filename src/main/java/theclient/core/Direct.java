package theclient.core;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The straight way from one computer to another, without the friends server in between. The server only tells a friend where the host can be found,
 * and gives both of them a secret that works once. Both sides prove that they know it without ever sending it, so nobody else gets in,
 * and nobody else can pretend to be the host.
 */
public final class Direct implements Closeable {
	/** Gets a friend who has proved who they are. Closes the socket when it is done with it. */
	public interface Guest { void came(String id, Socket s); }
	private static final byte[] HELLO = "TheClient1".getBytes(StandardCharsets.US_ASCII);
	private static final int PIECE = 16, PROOF = 32, WAIT = 4000, LIFE = 20_000, KNOCKING = 16, PLACES = 8;
	private static final SecureRandom RANDOM = new SecureRandom();

	private final ServerSocket at;
	private final Guest guest;
	/** Who may come in, by the name of their secret. */
	private final Map<String, Pass> passes = new HashMap<>();
	private final AtomicInteger knocking = new AtomicInteger();
	private static final class Pass { final String id; final byte[] secret; final long until; Pass(String id, byte[] secret, long until) { this.id = id; this.secret = secret; this.until = until; } }

	public Direct(Guest guest) throws IOException {
		this.guest = guest;
		at = new ServerSocket(0, 16);
		start("TheClient door", () -> {
			while (!at.isClosed()) try {
				Socket s = at.accept();
				// without an invited friend nobody has a reason to knock
				if (none() || knocking.get() >= KNOCKING) { shut(s); continue; }
				knocking.incrementAndGet();
				start("TheClient guest", () -> meet(s));
			} catch (IOException e) { if (!at.isClosed()) try { Thread.sleep(200); } catch (InterruptedException x) { return; } }
		});
	}
	public int port() { return at.getLocalPort(); }
	@Override public void close() { try { at.close(); } catch (IOException e) { /* gone either way */ } synchronized (passes) { passes.clear(); } }

	/** A secret for one connection of one friend. It is only good for a moment. */
	public String pass(String id) {
		byte[] name = random(PIECE), secret = random(PIECE);
		synchronized (passes) { clean(); passes.put(hex(name), new Pass(id, secret, System.currentTimeMillis() + LIFE)); }
		return hex(name) + hex(secret);
	}
	private boolean none() { synchronized (passes) { clean(); return passes.isEmpty(); } }
	private void clean() { long now = System.currentTimeMillis(); passes.values().removeIf(p -> p.until < now); }

	private void meet(Socket s) {
		String id = null;
		try {
			s.setSoTimeout(WAIT); s.setTcpNoDelay(true);
			DataInputStream in = new DataInputStream(s.getInputStream());
			byte[] hello = new byte[HELLO.length], name = new byte[PIECE], theirs = new byte[PIECE], proof = new byte[PROOF], mine = random(PIECE);
			in.readFully(hello);
			if (!MessageDigest.isEqual(hello, HELLO)) return;
			in.readFully(name); in.readFully(theirs);
			Pass p;
			synchronized (passes) { clean(); p = passes.get(hex(name)); }
			if (p == null) return;
			s.getOutputStream().write(mine);
			s.getOutputStream().write(proof(p.secret, "host", theirs, mine));
			in.readFully(proof);
			if (!MessageDigest.isEqual(proof, proof(p.secret, "guest", theirs, mine))) return;
			// it works once
			synchronized (passes) { if (passes.remove(hex(name)) == null) return; }
			s.getOutputStream().write(1);
			s.setSoTimeout(0);
			id = p.id;
		} catch (IOException e) { /* they went away, or it was somebody else */ }
		finally { knocking.decrementAndGet(); if (id == null) shut(s); }
		if (id != null) guest.came(id, s);
	}

	/** Tries all places of a host at the same time. Returns the first connection to the real host, or null after a while. */
	public static Socket reach(String secret, List<InetSocketAddress> places, int wait) {
		byte[] all = bytes(secret);
		if (all == null || all.length != PIECE * 2 || places.isEmpty()) return null;
		byte[] name = java.util.Arrays.copyOf(all, PIECE), key = java.util.Arrays.copyOfRange(all, PIECE, PIECE * 2);
		BlockingQueue<Socket> open = new LinkedBlockingQueue<>();
		List<Socket> tried = Collections.synchronizedList(new ArrayList<>());
		boolean[] over = new boolean[1];
		for (InetSocketAddress p : places.subList(0, Math.min(PLACES, places.size()))) start("TheClient way", () -> {
			Socket s = new Socket();
			synchronized (over) { if (over[0]) return; tried.add(s); }
			try {
				s.connect(p, wait); s.setSoTimeout(WAIT); s.setTcpNoDelay(true);
				byte[] mine = random(PIECE), theirs = new byte[PIECE], proof = new byte[PROOF];
				OutputStream out = s.getOutputStream();
				out.write(HELLO); out.write(name); out.write(mine);
				DataInputStream in = new DataInputStream(s.getInputStream());
				in.readFully(theirs); in.readFully(proof);
				if (!MessageDigest.isEqual(proof, proof(key, "host", mine, theirs))) { shut(s); return; }
				synchronized (over) {
					// only one of them may use the secret
					if (over[0]) { shut(s); return; }
					out.write(proof(key, "guest", mine, theirs));
					if (in.read() != 1) { shut(s); return; }
					s.setSoTimeout(0); over[0] = true; open.add(s);
				}
			} catch (IOException e) { shut(s); }
		});
		Socket won = null;
		try { won = open.poll(wait + 500L, TimeUnit.MILLISECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
		synchronized (over) { over[0] = true; if (won == null) won = open.poll(); }
		synchronized (tried) { for (Socket s : tried) if (s != won) shut(s); }
		return won;
	}

	// ---------- where a computer can be found ----------

	/** The addresses of this computer at home, and the ones the whole internet can use. */
	public static List<String> here(int port) {
		List<String> four = new ArrayList<>(), six = new ArrayList<>();
		try {
			for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
				if (!n.isUp() || n.isLoopback() || n.isPointToPoint()) continue;
				for (InetAddress a : Collections.list(n.getInetAddresses())) {
					if (!good(a)) continue;
					if (a instanceof Inet4Address) four.add(a.getHostAddress() + ":" + port);
					// the other kind of addresses stays inside of a house
					else if (a instanceof Inet6Address && (a.getAddress()[0] & 0xE0) == 0x20) six.add("[" + a.getHostAddress().replaceAll("%.*", "") + "]:" + port);
				}
			}
		} catch (IOException e) { /* then only the router knows */ }
		List<String> out = new ArrayList<>(four.subList(0, Math.min(3, four.size())));
		out.addAll(six.subList(0, Math.min(3, six.size())));
		return out;
	}
	private static boolean good(InetAddress a) { return !a.isLoopbackAddress() && !a.isAnyLocalAddress() && !a.isLinkLocalAddress() && !a.isMulticastAddress(); }
	/** Reads places from the friends server. Only numbers count, so nothing is ever looked up, and never this computer itself. */
	public static List<InetSocketAddress> places(String text) { return places(text, false); }
	/** near: a test on one computer. */
	static List<InetSocketAddress> places(String text, boolean near) {
		List<InetSocketAddress> out = new ArrayList<>();
		for (String p : text.split(",")) {
			int c = p.lastIndexOf(':');
			if (c < 1 || p.length() > 60 || out.size() == PLACES) continue;
			String host = p.substring(0, c);
			boolean six = host.startsWith("[") && host.endsWith("]");
			if (six) host = host.substring(1, host.length() - 1);
			if (six ? !host.matches("[0-9a-fA-F:]{2,39}") || !host.contains(":") : !host.matches("\\d{1,3}(\\.\\d{1,3}){3}")) continue;
			try {
				int port = Integer.parseInt(p.substring(c + 1));
				InetAddress a = InetAddress.getByName(host);
				if (port >= 1024 && port < 65536 && (near || good(a))) out.add(new InetSocketAddress(a, port));
			} catch (IOException | NumberFormatException e) { /* the others may be good */ }
		}
		return out;
	}

	// ---------- small things ----------

	/** Carries everything between two connections until one of them ends. Closes both. */
	public static void join(Socket a, Socket b) {
		Thread other = start("TheClient way", () -> pour(a, b));
		pour(b, a);
		try { other.join(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
	}
	private static void pour(Socket from, Socket to) {
		byte[] b = new byte[32768];
		try { InputStream in = from.getInputStream(); OutputStream out = to.getOutputStream(); for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n); }
		catch (IOException e) { /* one of them ended */ }
		finally { shut(from); shut(to); }
	}
	private static Thread start(String name, Runnable r) { Thread t = new Thread(r, name); t.setDaemon(true); t.start(); return t; }
	static void shut(Socket s) { try { s.close(); } catch (IOException e) { /* gone either way */ } }
	private static byte[] random(int n) { byte[] b = new byte[n]; RANDOM.nextBytes(b); return b; }
	private static byte[] proof(byte[] key, String who, byte[] guest, byte[] host) throws IOException {
		try { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(key, "HmacSHA256")); m.update(who.getBytes(StandardCharsets.US_ASCII)); m.update(guest); return m.doFinal(host); }
		catch (GeneralSecurityException e) { throw new IOException(e); }
	}
	private static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16)); return s.toString(); }
	private static byte[] bytes(String s) {
		if (s.length() % 2 != 0 || !s.matches("[0-9a-f]*")) return null;
		byte[] b = new byte[s.length() / 2];
		for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
		return b;
	}
}
