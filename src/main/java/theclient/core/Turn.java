package theclient.core;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * The launcher and the game use the same account, but never at the same time, because both would write the same file and messages would get lost.
 * Whoever holds the lock has the account. The game goes first: it leaves a wish, and the launcher steps back.
 */
public final class Turn {
	private static final long FRESH = 10_000;
	private final Path lock, wish;
	private FileChannel at;
	private FileLock mine;
	public Turn(Path account) { lock = account.resolveSibling(account.getFileName() + ".lock"); wish = account.resolveSibling(account.getFileName() + ".game"); }

	/** Whether the account is ours now. */
	public synchronized boolean take() {
		if (mine != null) return true;
		try {
			at = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
			mine = at.tryLock();
		} catch (IOException | OverlappingFileLockException e) { mine = null; }
		if (mine == null) shut();
		return mine != null;
	}
	public synchronized void release() {
		if (mine != null) try { mine.release(); } catch (IOException e) { /* closing does it too */ }
		mine = null; shut();
	}
	private void shut() { if (at != null) try { at.close(); } catch (IOException e) { /* nothing to do */ } at = null; }
	/** The game asks for the account. */
	public void want() { try { Files.write(wish, new byte[0]); } catch (IOException e) { /* then it waits in vain and starts anyway */ } }
	/** Whether the game has asked a moment ago. */
	public boolean wanted() { try { return Files.exists(wish) && Math.abs(System.currentTimeMillis() - Files.getLastModifiedTime(wish).toMillis()) < FRESH; } catch (IOException e) { return false; } }
}
