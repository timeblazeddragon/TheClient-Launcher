package theclient.launcher;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import theclient.core.Mail;
import theclient.core.Nostr;

/**
 * The public Nostr relays that carry the closed notes between friends. Everything goes to all of them, so one that is gone does not matter.
 * Everything here happens on one thread.
 */
final class Relays implements Mail.Board {
	private static final List<String> PLACES = List.of("wss://nos.lol", "wss://relay.primal.net", "wss://offchain.pub", "wss://nostr.oxtr.dev");
	private static final int BIGGEST = 400_000;
	private final ScheduledExecutorService own = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "TheClient relays"); t.setDaemon(true); return t; });
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
	private final List<Relay> relays = new ArrayList<>();
	/** Every place is written to in another name, so nobody can see which notes belong to the same player. */
	private final Map<String, Nostr> names = new HashMap<>();
	private static final class Sent { Consumer<String> done; long at; int left; String why = ""; }
	private final Map<String, Sent> sent = new HashMap<>();
	private Set<String> topics = Set.of();
	private BiConsumer<String, String> heard;
	private volatile int open;
	private boolean over;

	public Relays() { this(PLACES); }
	public Relays(List<String> places) {
		for (String s : places) relays.add(new Relay(s));
		own.scheduleWithFixedDelay(() -> { try { tick(); } catch (RuntimeException e) { System.err.println("A relay made trouble: " + e); } }, 0, 1, TimeUnit.SECONDS);
	}
	@Override public boolean ready() { return open > 0; }
	@Override public void listen(Set<String> t, BiConsumer<String, String> h) { Set<String> now = new HashSet<>(t); own.execute(() -> { topics = now; heard = h; for (Relay r : relays) r.ask(true); }); }
	/** The last words, like the goodbye to friends, still go out. When the whole game ends, it waits for them, but never long. */
	@Override public void close() {
		var out = new CompletableFuture<Void>();
		own.execute(() -> {
			over = true; heard = null;
			CompletableFuture.allOf(relays.stream().map(Relay::end).toArray(CompletableFuture[]::new)).completeOnTimeout(null, 1500, TimeUnit.MILLISECONDS).whenComplete((x, e) -> {
				for (Relay r : relays) if (r.on != null) r.on.abort();
				own.shutdown(); out.complete(null);
			});
		});
		try { out.get(2, TimeUnit.SECONDS); } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) { /* then without */ } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
	}
	@Override public void post(int kind, String topic, String text, Consumer<String> done) {
		own.execute(() -> {
			long now = System.currentTimeMillis();
			String[] e = names.computeIfAbsent(topic, x -> Nostr.any()).event(kind, topic, text, now, now + (kind == Nostr.WORD ? 120_000 : kind == Nostr.ACCOUNT ? 104 * Mail.STAY : kind == Nostr.CARD ? 3 * Mail.STAY : Mail.STAY));
			Sent s = new Sent();
			s.done = done; s.at = now;
			for (Relay r : relays) if (r.on != null) { s.left++; r.send(e[1]); }
			if (s.left == 0) done.accept("There is no connection right now. It is tried again."); else sent.put(e[0], s);
		});
	}
	private void tick() {
		if (over) return;
		long now = System.currentTimeMillis();
		for (Relay r : relays) r.tick(now);
		for (var i = sent.values().iterator(); i.hasNext(); ) { Sent s = i.next(); if (now - s.at > 12_000) { i.remove(); s.done.accept("The notes cannot get out right now. They are tried again."); } }
	}

	private final class Relay implements WebSocket.Listener {
		private final String at;
		private WebSocket on;
		private boolean busy, asked;
		private long next, wait = 4000, ping, since;
		private CompletableFuture<?> last = CompletableFuture.completedFuture(null);
		private final StringBuilder text = new StringBuilder();
		Relay(String at) { this.at = at; }
		void tick(long now) {
			if (on != null) { if (now - ping > 40_000) { ping = now; WebSocket w = on; last = last.handle((x, e) -> 0).thenCompose(x -> w.sendPing(ByteBuffer.allocate(0))); } return; }
			// without anything to listen to there is no reason to be there
			if (busy || now < next || topics.isEmpty()) return;
			busy = true;
			http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10)).buildAsync(URI.create(at), this).whenComplete((w, e) -> own.execute(() -> {
				busy = false;
				if (e != null) { gone(null); return; }
				if (over) { w.abort(); return; }
				on = w; open++; ping = System.currentTimeMillis(); last = CompletableFuture.completedFuture(null);
				ask(false);
			}));
		}
		CompletableFuture<?> end() { WebSocket w = on; return w == null ? last.handle((x, e) -> 0) : last.handle((x, e) -> 0).thenCompose(x -> w.sendClose(WebSocket.NORMAL_CLOSURE, "")).handle((x, e) -> 0); }
		void send(String s) { WebSocket w = on; if (w != null) last = last.handle((x, e) -> 0).thenCompose(x -> w.sendText(s, true)); }
		/** The relay tells everything about new places. About known ones it only tells what this game may have missed. */
		void ask(boolean fresh) {
			if (fresh) since = 0;
			if (on == null || topics.isEmpty()) return;
			long now = System.currentTimeMillis();
			send(Nostr.ask(topics, since == 0 ? now - 3 * Mail.STAY : since - 3_600_000));
			since = now;
		}
		void gone(WebSocket w) {
			if (w != on) return;
			if (on != null) { on = null; open--; for (Sent s : List.copyOf(sent.values())) if (--s.left == 0) s.at = 0; }
			next = System.currentTimeMillis() + (long) (wait * (.7 + Math.random() * .6));
			wait = Math.min(600_000, wait * 2);
		}
		@Override public CompletionStage<?> onText(WebSocket w, CharSequence d, boolean end) {
			if (text.length() + d.length() > BIGGEST) { w.abort(); own.execute(() -> gone(w)); return null; }
			text.append(d);
			if (end) { String s = text.toString(); text.setLength(0); own.execute(() -> said(s)); }
			w.request(1);
			return null;
		}
		private void said(String s) {
			wait = 4000;
			String[] e = Nostr.event(s);
			if (e != null) { if (heard != null && topics.contains(e[0])) heard.accept(e[0], e[1]); return; }
			String[] a = Nostr.answer(s);
			Sent o = a == null ? null : sent.get(a[0]);
			if (o == null) return;
			if (a[1].equals("true")) { sent.remove(a[0]); o.done.accept(""); return; }
			if (--o.left <= 0) o.at = 0;
		}
		@Override public CompletionStage<?> onClose(WebSocket w, int code, String why) { own.execute(() -> gone(w)); return null; }
		@Override public void onError(WebSocket w, Throwable e) { own.execute(() -> gone(w)); }
	}
}
