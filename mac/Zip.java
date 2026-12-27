import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

/** Packs the Mac app into a zip, with the starter marked as a program, which Windows cannot do by itself. Zip.java MAC_FOLDER LAUNCHER_JAR OUT_ZIP */
class Zip {
	public static void main(String[] a) throws Exception {
		Path from = Path.of(a[0]), jar = Path.of(a[1]), out = Path.of(a[2]);
		Files.deleteIfExists(out);
		try (var z = FileSystems.newFileSystem(out, Map.of("create", "true", "enablePosixFileAttributes", "true"))) {
			put(from.resolve("Info.plist"), z.getPath("TheClient.app/Contents/Info.plist"), "rw-r--r--");
			put(from.resolve("TheClient"), z.getPath("TheClient.app/Contents/MacOS/TheClient"), "rwxr-xr-x");
			put(from.resolve("icon.icns"), z.getPath("TheClient.app/Contents/Resources/icon.icns"), "rw-r--r--");
			put(jar, z.getPath("TheClient.app/Contents/Resources").resolve(jar.getFileName().toString()), "rw-r--r--");
		}
	}
	private static void put(Path from, Path to, String how) throws Exception {
		Files.createDirectories(to.getParent());
		Files.copy(from, to);
		Files.setPosixFilePermissions(to, PosixFilePermissions.fromString(how));
	}
}