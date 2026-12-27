package theclient.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** What changed in every version, newest first. It ships with the client, so it also works offline. */
public final class News {
	public final String version, title;
	/** An item id for the picture and the text, for each line. */
	public final List<String[]> lines;
	private News(String version, String title, String... lines) {
		this.version = version; this.title = title;
		String[][] out = new String[lines.length / 2][];
		for (int i = 0; i < out.length; i++) out[i] = new String[] {lines[i * 2], lines[i * 2 + 1]};
		this.lines = Collections.unmodifiableList(Arrays.asList(out));
	}
	public static final List<News> ALL = Collections.unmodifiableList(Arrays.asList(
		new News("0.15.7", "Hit crystals and D-taps",
			"golden_carrot", "The hunger bar gets a gold outline for your saturation.",
			"end_crystal", "Hit crystal and D-tap are one drill. It says how much damage you did, Popped! or D-tap!",
			"diamond_sword", "The bot of the combo trainer always sprints at you. Easy, Medium, Hard, or choose its reach.",
			"mace", "Stunslams without wind charges, with the spear, and with drops from 20 or 35 blocks. All maces have Wind Burst 3.",
			"totem_of_undying", "Totem swaps wait for a green Go! and measure your time.",
			"chest", "The mod store tells you when TheClient can do the same already."),
		new News("0.15.6", "What will you play?",
			"iron_sword", "The welcome guide asks what you play. PvP players then set up camera, mouse, keys and screen, and everybody else only the basics.",
			"compass", "Extras, How I play opens it again.",
			"clock", "When there is a new version, the lobby asks: update now, on the next launch, or not now.",
			"painting", "The window of the HUD editor can be moved and hidden, so you reach the widgets behind it."),
		new News("0.15.5", "Your account in the lobby",
			"player_head", "New players sign in as the first step of the welcome guide.",
			"name_tag", "Account at the top of the lobby opens the sign-in menu at any time."),
		new News("0.15.4", "Everything in one file",
			"chest", "Fabric API and the sign-in mod Auth Me now travel inside of TheClient, so an update brings them along.",
			"knowledge_book", "The recipe book button now opens our big recipe menu in place of Minecraft's book. The R key is free again."),
		new News("0.15.3", "Sign in from the game",
			"ender_pearl", "The first launch opens the sign-in menu of the mod Auth Me, made by axieum. Back takes you to the lobby."),
		new News("0.15.2", "Key bindings work again",
			"redstone", "Key Bindings in the Controls settings no longer closes the game."),
		new News("0.15.1", "Esc works again",
			"redstone", "The Esc menu in a world or on a server no longer goes wrong, and its Back button works.",
			"spyglass", "Clips and replay videos are real videos on Mac and Linux too, without sound for now. They use the OpenH264 Video Codec provided by Cisco Systems, Inc., which you can switch off under Pictures."),
		new News("0.15.0", "The tidy lobby",
			"oak_sapling", "The lobby is calm again: Mods, Wardrobe, Friends and Settings are at the top, and Play is at the bottom left.",
			"ender_pearl", "The Play card remembers your last world or server. More shows everything else.",
			"book", "Our menus have a clean new font. You can switch it off in Visuals.",
			"clock", "TheClient updates itself. New versions arrive in the background and are there the next time you start."),
		new News("0.14.0", "The visual update",
			"oak_sapling", "The lobby is the menu now. Worlds, servers, games, mods and settings each have their own island. You walk, jump and fly like in the real game.",
			"painting", "Client settings is all new: pick a topic, see how a feature looks, and switch it on. Every page has its own color.",
			"chest", "Change the settings of your downloaded mods in our menu. When a mod does the same as we do, ours takes over, and you can switch back.",
			"mace", "Practice world: lunge and mace, stunslam, crystals, totems, shields and combos against a bot that hits back. Press I to start.",
			"rabbit_foot", "Lobby parkour has 50 levels, and all games can be played with your own eyes.",
			"clock", "Replays: record a game, and fly around in it afterwards.",
			"ender_eye", "Clips save the last moments as a video.",
			"lantern", "Dynamic lights: torches in hands, glowing items and burning mobs light up the ground.",
			"oak_door", "You leave a world at once, and it is saved behind you. After a crash you are often back in the game.",
			"lever", "All key binds are in Settings, Controls."),
		new News("0.13.1", "Small fixes",
			"spyglass", "The FOV slider is back. It is the first setting under Settings, Video.",
			"chest", "TheClient also comes as a modpack file, for launchers like the Modrinth App."),
		new News("0.13.0", "The performance update, part two",
			"clock", "Worlds are drawn faster again, most of all in the shade, in caves and at night. The dark edges of the screen no longer cost a layer of their own.",
			"daylight_detector", "The sky is only painted where you can see it, and the ground far away only where nothing stands in front of it.",
			"water_bucket", "Water behind hills costs the graphics chip less.",
			"elytra", "Fewer long pictures when you fly over new ground: drawing goes first, building new ground second.",
			"comparator", "Two new switches under Performance, Smart: Keep the graphics chip busy, and Pictures before new ground. Both are on."),
		new News("0.12.0", "The performance update",
			"glass_pane", "Fullscreen is much faster with a second monitor on the right. The game made its window one pixel too wide.",
			"spyglass", "The far view is reused on its own now, and costs less. You can change it under Performance, Smart.",
			"brick", "The ground takes little more than half the graphics memory, and the graphics chip reads it faster.",
			"redstone", "Intel graphics chips get the ground with much less work for the processor.",
			"ender_eye", "The graphics chip finds out by itself what is hidden behind hills, so it draws much less, and nothing you can see is ever missing.",
			"grass_block", "New parts of the world are built with half the work, and look exactly the same."),
		new News("0.11.0", "Bigger lobbies to explore",
			"compass", "Every lobby is about three times as big, with a tower, a hidden cave, a hedge maze and more to find.",
			"elytra", "Fly to a second island behind the portals. Every lobby has its own: a pagoda, an ice castle, an end city and others.",
			"nether_star", "Eight stars are hidden in each lobby. Can you find all of them?",
			"wind_charge", "Throw wind charges in first person. Aim at the ground to jump high.",
			"firework_rocket", "You see the item you hold, and the camera watches your elytra for a moment before it moves into first person.",
			"filled_map", "Drag the lobby to move it, drag with the right button to turn it, and scroll to go closer.",
			"chorus_flower", "Chorus plants and all other trees look like the real ones.",
			"spyglass", "Worlds run faster: what is behind hills, faces away from you or stands still costs less."),
		new News("0.10.1", "Even faster worlds",
			"grass_block", "Kept lists: the game no longer searches the whole ground again for every picture. This is on by itself.",
			"chest", "Bundled ground: newer Intel graphics chips can take all the ground at once. Try it under Performance, Smart.",
			"painting", "Pictures that were still being saved no longer stay empty in the album."),
		new News("0.10.0", "A new lobby and faster worlds",
			"spyglass", "See the whole lobby from above. Everything is one connected place now, with hills, trees, paths, shadows and glowing lights.",
			"elytra", "Jump twice to open your elytra in the lobby. Right click lights a rocket, just like in the game.",
			"oak_sapling", "Animals, your pet and your character walk, turn and jump like in Minecraft.",
			"ender_eye", "In first person the mouse is locked, so you can look around freely. F5 changes the view.",
			"filled_map", "Reuse the far view: the ground far away is drawn less often and moved with you in between. Try it under Performance, Smart.",
			"feather", "Turn boost: fewer pixels only while you turn quickly. Also under Performance, Smart."),
		new News("0.9.0", "Your lobby is a home",
			"red_bed", "Furnish the lobby: chairs, tables, a bed, lamps and more. Sit down, or rest at the campfire with calm music.",
			"minecart", "Ride a minecart around the hall, swim in the ocean lobby and glide in the end lobby.",
			"ender_eye", "Look through the eyes of your character with F5, or watch yourself in the mirror.",
			"clock", "A clock, the weather of your city and a notice board with your to-do list hang in the lobby.",
			"wheat", "Every lobby has its own animals. They look at you, step aside and like to be petted.",
			"bricks", "Copy a build from any world and put a small model of it into the lobby.",
			"ender_pearl", "Visit the lobbies of your friends.",
			"knowledge_book", "A new recipe book: the most popular recipes on the first two pages, and a search through every recipe.",
			"bundle", "Bundles show every item in them, however full they are."),
		new News("0.8.0", "Friends, speed and your own style",
			"player_head", "Our own friends list with messages. Open your world to friends with one click. Both need TheClient and the same friends server.",
			"sugar", "Fastest setup: tested performance mods in one click, and automatic tuning that keeps only what helps your PC.",
			"clock", "Lower world resolution with a sharp HUD, less work for what you cannot see, and a list of what is slow.",
			"armor_stand", "Mod sets for PvP or building, codes for your mod list, modpacks from Modrinth and older versions of a mod.",
			"spyglass", "Crash finder: tests half of your mods at a time and names the one that crashes the game.",
			"brush", "Paint any block or item and see it in the world while you paint. Mix the sounds of one pack with the blocks of another.",
			"crafting_table", "Make your own widgets by clicking parts together."),
		new News("0.7.0", "Explore, build and play",
			"filled_map", "A minimap and a big world map that remember what you have seen, with waypoints, drawings, a 3D view and pictures.",
			"knowledge_book", "The guide book: recipes, potions, anvil planner, armor trims, banners, villagers, the wiki and commands.",
			"oak_leaves", "World feel: 20 effects such as footprints, northern lights, echo and falling leaves. Switch on what you like.",
			"redstone", "See what redstone powers, where hoppers send items, and run a test world tick by tick.",
			"bundle", "Matching menus for crafting, furnaces, anvils and chests, with smooth items and rarity colors.",
			"target", "Games in the lobby: parkour, fishing, snake, chess and more. A pet lives there too, and something is hiding.",
			"iron_sword", "A practice world for sword, axe and mace timing."),
		new News("0.6.0", "Even more mods live",
			"painting", "The Mod store shows the picture of every mod. Click a mod to read about it and look through its gallery.",
			"redstone", "Mods that rewrite the game can be tried live too. This is experimental: what does not fit starts with the next game."),
		new News("0.5.0", "Mods without a restart",
			"chest", "The Mod store in the top bar: find, install, update, switch and remove mods while you play.",
			"redstone_torch", "Every mod is checked before you install it, and you see if it works live or needs a restart.",
			"hopper", "Drop a mod file on the window to add it. What a mod needs comes along by itself.",
			"painting", "Resource packs from the store are in use right after the download."),
		new News("0.4.0", "Up and moving",
			"leather_boots", "Walk around the lobby with WASD and jump with Space. You can even jump on the blocks you built.",
			"armor_stand", "Click your character for one of 50 moves, or right-click to pick one.",
			"grass_block", "Making a world is one page of our own, with game rules, flat layers, biomes, data packs and experiments.",
			"name_tag", "Our own menus for players, world options, online options, questions, warnings and lost connections."),
		new News("0.3.0", "One real place",
			"lantern", "The lobby has moonlight, warm lamps and shadows, and your character is a real part of it.",
			"leather_boots", "Your character walks out of the portal to its place when the menu loads.",
			"ender_eye", "Joining a world or server flies you through a tunnel into a black hole.",
			"comparator", "Our own settings, pause, language, resource pack, statistics, advancement and death menus.",
			"player_head", "Your hand shows while you walk into a portal, and O no longer opens the friends popup."),
		new News("0.2.0", "The big one",
			"ender_pearl", "Servers in folders, with notes, tags, icons, uptime and a quick switch.",
			"grass_block", "Worlds with backups, templates, folders, a trash bin and playing with friends in your home network.",
			"campfire", "The lobby has weather, day and night, music, parkour, blocks to build with and walls with your pictures.",
			"clock", "Almost 40 HUD widgets with their own shapes, fonts and groups.",
			"writable_book", "Chat tabs, search, colors, filters, saved messages and calm chat.",
			"spyglass", "Photo mode, 360 degree pictures, a picture editor and clips of the last 30 seconds.",
			"painting", "Color looks, own sky and clouds, fog, waving plants, connected glass and lying items.",
			"leather_chestplate", "A skin library and editor, outfits, poses and an emote wheel.",
			"player_head", "Friend notes, groups, favorites, alerts, a block list and do not disturb.",
			"shield", "Settings profiles, streamer mode, warnings for fake links and a password.",
			"ender_eye", "Colorblind colors, bigger text, a screen keyboard, reading aloud and more.",
			"feather", "Super-potato mode, a target FPS, a benchmark and a list of lag spikes.",
			"redstone", "Add-ons: other people can write mods for TheClient."),
		new News("0.1.0", "The first version",
			"obsidian", "The portal hall: walk through a portal to join a server.",
			"diamond_sword", "The first mods, the HUD editor and the performance modes.",
			"emerald", "Friends, wardrobe, stats, waypoints and pictures.")));

	/** Everything newer than the version that was used last. An empty version means the client is new here. */
	public static List<News> since(String version) {
		if (version.isEmpty()) return Collections.emptyList();
		int n = 0;
		while (n < ALL.size() && newer(ALL.get(n).version, version)) n++;
		return ALL.subList(0, n);
	}
	/** Compares versions such as 0.10.0 and 0.9.2. */
	public static boolean newer(String a, String b) {
		String[] p = a.split("[.+-]"), q = b.split("[.+-]");
		for (int i = 0; i < 3; i++) {
			int x = part(p, i), y = part(q, i);
			if (x != y) return x > y;
		}
		return false;
	}
	private static int part(String[] p, int i) { try { return i < p.length ? Integer.parseInt(p[i]) : 0; } catch (NumberFormatException e) { return 0; } }
}
