package theclient.launcher;

/** Who starts the game. The launcher signs nobody in: the game starts as the demo, and the player signs in inside of it. */
final class Account {
	final String name, id, key;
	private Account(String name, String id, String key) { this.name = name; this.id = id; this.key = key; }

	static final Account NOBODY = new Account("Nobody", "00000000000000000000000000000000", "none");
}