package theclient.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Everything that goes over the internet. A file only gets its name when it is complete and its checksum is right. */
final class Net {
	/** One file that has to be there. The checksum is SHA-1 or SHA-256 by its length, or empty when nobody told us. */
	record Job(String url, Path file, String sum, long size) {}
	/** For the tests: beginnings of addresses that go somewhere else. */
	static final Map<String, String> SWAP = new LinkedHashMap<>();
	private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(15)).build();
	private Net() {}

	private static URI address(String url) throws IOException {
		for (var e : SWAP.entrySet()) if (url.startsWith(e.getKey())) return URI.create(e.getValue() + url.substring(e.getKey().length()));
		if (!url.startsWith("https://")) throw new IOException("This address is not safe: " + url);
		return URI.create(url);
	}
	private static HttpRequest.Builder ask(String url) throws IOException { return HttpRequest.newBuilder(address(url)).timeout(Duration.ofSeconds(60)).header("User-Agent", "TheClient-Launcher"); }
	private static <T> HttpResponse<T> send(HttpRequest r, HttpResponse.BodyHandler<T> how) throws IOException {
		try { return HTTP.send(r, how); }
		catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Stopped"); }
		catch (java.net.ConnectException | java.net.http.HttpTimeoutException e) { throw new IOException("No answer from " + r.uri().getHost() + ". Is the internet working?", e); }
	}
	static String text(String url) throws IOException {
		var a = send(ask(url).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (a.statusCode() != 200) throw new IOException(a.uri().getHost() + " said " + a.statusCode());
		return a.body();
	}
	/** What a service answered. */
	record Answer(int code, String body) {}
	static Answer post(String url, String type, String body) throws IOException {
		var a = send(ask(url).header("Content-Type", type).header("Accept", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		return new Answer(a.statusCode(), a.body());
	}
	static Answer get(String url, String key) throws IOException {
		var a = send(ask(url).header("Authorization", "Bearer " + key).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		return new Answer(a.statusCode(), a.body());
	}

	static String sum(Path file, String kind) throws IOException {
		try (InputStream in = Files.newInputStream(file)) {
			MessageDigest d = MessageDigest.getInstance(kind);
			byte[] b = new byte[1 << 16];
			for (int n; (n = in.read(b)) > 0; ) d.update(b, 0, n);
			return hex(d.digest());
		} catch (NoSuchAlgorithmException e) { throw new IOException(e); }
	}
	static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02x", x)); return s.toString(); }
	private static String kind(String sum) { return sum.length() == 64 ? "SHA-256" : "SHA-1"; }
	/** True when the file is there. Careful also reads it again; otherwise the size is enough, which is fast. */
	static boolean fine(Job j, boolean careful) throws IOException {
		if (!Files.isRegularFile(j.file) || j.size > 0 && Files.size(j.file) != j.size) return false;
		return !careful || j.sum.isEmpty() || sum(j.file, kind(j.sum)).equalsIgnoreCase(j.sum);
	}
	static void load(Job j, AtomicLong done, AtomicBoolean stop) throws IOException {
		IOException why = null;
		for (int round = 0; round < 3; round++) {
			long mine = 0;
			Path half = j.file.resolveSibling(j.file.getFileName() + ".part");
			try {
				Files.createDirectories(j.file.getParent());
				var a = send(ask(j.url).build(), HttpResponse.BodyHandlers.ofInputStream());
				try (InputStream in = a.body(); OutputStream out = Files.newOutputStream(half)) {
					if (a.statusCode() != 200) throw new IOException(a.uri().getHost() + " said " + a.statusCode() + " for " + j.file.getFileName());
					byte[] b = new byte[1 << 16];
					for (int n; (n = in.read(b)) > 0; ) { if (stop.get()) throw new IOException("Stopped"); out.write(b, 0, n); mine += n; done.addAndGet(n); }
				}
				if (!j.sum.isEmpty() && !sum(half, kind(j.sum)).equalsIgnoreCase(j.sum)) throw new IOException(j.file.getFileName() + " arrived broken");
				Files.move(half, j.file, StandardCopyOption.REPLACE_EXISTING);
				return;
			} catch (IOException e) { why = e; done.addAndGet(-mine); Files.deleteIfExists(half); if (stop.get()) break; }
		}
		throw why;
	}
	/** Loads many files at the same time. */
	static void load(List<Job> jobs, AtomicLong done, AtomicBoolean stop) throws IOException {
		ExecutorService many = Executors.newFixedThreadPool(8, r -> { Thread t = new Thread(r, "TheClient download"); t.setDaemon(true); return t; });
		try {
			List<Future<?>> all = new ArrayList<>();
			for (Job j : jobs) all.add(many.submit(() -> { if (!stop.get()) load(j, done, stop); return null; }));
			for (Future<?> f : all) try { f.get(); } catch (ExecutionException e) { stop.set(true); throw e.getCause() instanceof IOException i ? i : new IOException(e.getCause()); }
			if (stop.get()) throw new IOException("Stopped");
		} catch (InterruptedException e) { stop.set(true); throw new IOException("Stopped"); }
		finally { many.shutdown(); }
	}
}