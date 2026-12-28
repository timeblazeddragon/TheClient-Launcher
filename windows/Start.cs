// TheClient.exe: installs itself as an app, puts the launcher and Mojang's Java in place, then starts the launcher. Built with the compiler that every Windows has.
using System;
using System.Collections;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.Net;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text.RegularExpressions;
using System.Threading;
using System.Web.Script.Serialization;
using System.Windows.Forms;
using Microsoft.Win32;

[assembly: AssemblyTitle("TheClient")]
[assembly: AssemblyProduct("TheClient")]
[assembly: AssemblyVersion("1.1.2.0")]
[assembly: AssemblyFileVersion("1.1.2.0")]
[assembly: AssemblyInformationalVersion("1.1.2")]

static class Start {
	const string PART = "java-runtime-epsilon", LIST = "https://launchermeta.mojang.com/v1/products/java-runtime/2ec0cc96c44e5a76b9c8b7c39df7210883d12871/all.json";
	static long done, all; static string what = "Getting ready"; static Exception wrong; static bool quiet; static volatile bool stop;

	[STAThread] static int Main(string[] args) {
		string root = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "TheClient"); bool own = false;
		// from the Store, Windows would hide that folder and delete it with the app, worlds and all
		if (FromStore()) root = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "TheClient");
		for (int i = 0; i < args.Length; i++) { if (args[i] == "--folder" && i + 1 < args.Length) { root = Path.GetFullPath(args[i + 1]); own = true; } if (args[i] == "--quiet") quiet = true; }
		if (Array.IndexOf(args, "--uninstall") >= 0) return App.Remove(quiet);
		if (!FromStore()) { try { App.SetCurrentProcessExplicitAppUserModelID(App.ID); if (Array.IndexOf(args, "--install") >= 0) { App.Install(); return 0; } if (!own && !quiet && !App.Ask()) return 1; } catch (Exception e) { if (quiet) { Console.Error.WriteLine(e); return 1; } } }
		ServicePointManager.SecurityProtocol = SecurityProtocolType.Tls12; ServicePointManager.DefaultConnectionLimit = 12;
		Application.EnableVisualStyles();
		var work = new Thread(delegate() { try { Prepare(root); } catch (Exception e) { wrong = e; } }); work.IsBackground = true; work.Start();
		if (!work.Join(400) && !quiet) { using (var f = new Wait(work)) { Application.Run(f); if (f.Closed_) { stop = true; return 1; } } } else work.Join();
		if (wrong != null) { if (quiet) Console.Error.WriteLine(wrong); else MessageBox.Show("TheClient could not get ready.\n\n" + wrong.Message + "\n\nIs the internet working? Then try again.", "TheClient"); return 1; }
		string jar = Newest(root), java = Path.Combine(root, "java", PART, "bin", "javaw.exe");
		string with = "-Xmx512m -jar \"" + jar + "\" --folder \"" + root.TrimEnd('\\') + "\"" + (quiet ? " --check" : "");
		if (!quiet && !FromStore() && App.Run(java, with, root)) return 0;
		var s = new ProcessStartInfo(java, with); s.UseShellExecute = false; s.WorkingDirectory = root;
		var p = Process.Start(s); if (quiet) { p.WaitForExit(); return p.ExitCode; } return 0;
	}
	[System.Runtime.InteropServices.DllImport("kernel32.dll", CharSet = System.Runtime.InteropServices.CharSet.Unicode)] static extern int GetCurrentPackageFullName(ref int length, System.Text.StringBuilder name);
	static bool FromStore() { try { int n = 0; return GetCurrentPackageFullName(ref n, null) != 15700; } catch (EntryPointNotFoundException) { return false; } }
	static int[] Numbers(string name) { var o = new int[4]; int i = 0; foreach (Match m in Regex.Matches(name, "[0-9]+")) if (i < 4) o[i++] = int.Parse(m.Value); return o; }
	/// The launcher keeps itself new, so a newer one may lie beside the one that came with this file.
	static string Newest(string root) {
		string best = null;
		foreach (var f in Directory.GetFiles(Path.Combine(root, "launcher"), "launcher-*.jar")) { if (best == null) { best = f; continue; } int[] a = Numbers(Path.GetFileName(f)), b = Numbers(Path.GetFileName(best)); for (int i = 0; i < 4; i++) if (a[i] != b[i]) { if (a[i] > b[i]) best = f; break; } }
		return best;
	}
	static string Sum(string file) { using (var h = SHA1.Create()) using (var s = File.OpenRead(file)) return BitConverter.ToString(h.ComputeHash(s)).Replace("-", "").ToLower(); }
	static void Prepare(string root) {
		Directory.CreateDirectory(Path.Combine(root, "launcher"));
		var me = Assembly.GetExecutingAssembly();
		foreach (var n in me.GetManifestResourceNames()) if (n.StartsWith("launcher-")) using (var s = me.GetManifestResourceStream(n)) {
			string to = Path.Combine(root, "launcher", n);
			if (File.Exists(to) && new FileInfo(to).Length == s.Length) continue;
			using (var o = File.Create(to + ".part")) s.CopyTo(o); File.Delete(to); File.Move(to + ".part", to);
		}
		string home = Path.Combine(root, "java", PART), list = home + ".json", ready = home + ".ready";
		if (File.Exists(ready) && File.Exists(Path.Combine(home, "bin", "javaw.exe"))) return;
		what = "Getting Java from Mojang (only once)";
		var json = new JavaScriptSerializer(); json.MaxJsonLength = int.MaxValue;
		if (!File.Exists(list)) {
			var about = (IDictionary)json.DeserializeObject(new WebClient().DownloadString(LIST));
			var one = (IDictionary)((IDictionary)((object[])((IDictionary)about[Environment.GetEnvironmentVariable("PROCESSOR_ARCHITECTURE") == "ARM64" ? "windows-arm64" : "windows-x64"])[PART])[0])["manifest"];
			Load((string)one["url"], list, (string)one["sha1"], false);
		}
		var files = (IDictionary)((IDictionary)json.DeserializeObject(File.ReadAllText(list)))["files"];
		var todo = new Queue<string[]>(); string inside = Path.GetFullPath(home) + "\\";
		foreach (DictionaryEntry e in files) {
			var f = (IDictionary)e.Value; string to = Path.GetFullPath(Path.Combine(home, (string)e.Key));
			if (!to.StartsWith(inside)) throw new IOException("The list of files is broken.");
			if ((string)f["type"] == "directory") { Directory.CreateDirectory(to); continue; }
			if ((string)f["type"] != "file") continue;
			var raw = (IDictionary)((IDictionary)f["downloads"])["raw"]; long size = Convert.ToInt64(raw["size"]);
			if (File.Exists(to) && new FileInfo(to).Length == size) continue;
			all += size; todo.Enqueue(new string[] {(string)raw["url"], to, (string)raw["sha1"]});
		}
		var some = new List<Thread>(); Exception bad = null;
		for (int i = 0; i < 8; i++) { var t = new Thread(delegate() { while (!stop && bad == null) { string[] x; lock (todo) { if (todo.Count == 0) return; x = todo.Dequeue(); } try { Load(x[0], x[1], x[2], true); } catch (Exception e) { bad = e; } } }); t.IsBackground = true; t.Start(); some.Add(t); }
		foreach (var t in some) t.Join();
		if (bad != null) throw bad;
		File.WriteAllText(ready, "");
	}
	static void Load(string url, string to, string sum, bool count) {
		if (!url.StartsWith("https://")) throw new IOException("This address is not safe.");
		Directory.CreateDirectory(Path.GetDirectoryName(to));
		for (int round = 0; ; round++) {
			long mine = 0;
			try {
				var ask = (HttpWebRequest)WebRequest.Create(url); ask.Timeout = 30000; ask.ReadWriteTimeout = 30000;
				using (var a = ask.GetResponse()) using (var i = a.GetResponseStream()) using (var o = File.Create(to + ".part")) { var b = new byte[65536]; int n; while ((n = i.Read(b, 0, b.Length)) > 0) { o.Write(b, 0, n); mine += n; if (count) Interlocked.Add(ref done, n); } }
				if (Sum(to + ".part") != sum) throw new IOException(Path.GetFileName(to) + " arrived broken.");
				File.Delete(to); File.Move(to + ".part", to); return;
			} catch (Exception) { if (count) Interlocked.Add(ref done, -mine); if (round == 2) throw; Thread.Sleep(500); }
		}
	}

	/// The app on this computer: its own place, the entry in the Start menu, the one in Settings > Apps, and one name for the taskbar.
	static class App {
		public const string ID = "TimeBlazedDragon.TheClient"; const string ENTRY = @"Software\Microsoft\Windows\CurrentVersion\Uninstall\TheClient";
		static string Folder { get { return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Programs", "TheClient"); } }
		static string Exe { get { return Path.Combine(Folder, "TheClient.exe"); } }
		static string Link { get { return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Programs), "TheClient.lnk"); } }
		static bool Same(string a, string b) { return string.Equals(Path.GetFullPath(a), Path.GetFullPath(b), StringComparison.OrdinalIgnoreCase); }

		/// Runs when a downloaded file is opened. Nothing is installed before the player says yes. False: the player wants to stop.
		public static bool Ask() {
			if (Same(Application.ExecutablePath, Exe)) return true;
			if (!File.Exists(Exe)) {
				var a = MessageBox.Show("Install TheClient as an app?\n\nYes: it gets a place in the Start menu and in Settings > Apps, where you can remove it again. Only for you, not for other users of this computer.\nNo: just start it this time.\n\nBoth ways, Java and the game are loaded from the internet into\n" + Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "TheClient") + "\n\nPrivacy: TheClient Launcher collects nothing. It talks to Mojang, Fabric, Modrinth and GitHub to load files and to look for new versions. More: github.com/timeblazeddragon/TheClient-Launcher#privacy", "TheClient", MessageBoxButtons.YesNoCancel, MessageBoxIcon.Question);
				if (a == DialogResult.Cancel) return false; if (a != DialogResult.Yes) return true;
			}
			Install(); return true;
		}
		public static void Install() {
			string me = Application.ExecutablePath; if (Same(me, Exe)) return;
			var mine = Assembly.GetExecutingAssembly().GetName().Version;
			if (File.Exists(Exe) && new Version(FileVersionInfo.GetVersionInfo(Exe).FileVersion) > mine) return;
			Directory.CreateDirectory(Folder); File.Copy(me, Exe, true);
			Shortcut(Link, Exe);
			using (var k = Registry.CurrentUser.CreateSubKey(ENTRY)) {
				k.SetValue("DisplayName", "TheClient"); k.SetValue("DisplayVersion", mine.ToString(3)); k.SetValue("DisplayIcon", Exe); k.SetValue("Publisher", "TimeBlazedDragon");
				k.SetValue("InstallLocation", Folder); k.SetValue("URLInfoAbout", "https://github.com/timeblazeddragon/TheClient");
				k.SetValue("UninstallString", "\"" + Exe + "\" --uninstall"); k.SetValue("QuietUninstallString", "\"" + Exe + "\" --uninstall --quiet");
				k.SetValue("EstimatedSize", (int)(new FileInfo(Exe).Length >> 10), RegistryValueKind.DWord); k.SetValue("NoModify", 1, RegistryValueKind.DWord); k.SetValue("NoRepair", 1, RegistryValueKind.DWord);
			}
		}
		/// Takes away only what Install made. Worlds, settings and the game stay.
		public static int Remove(bool quiet) {
			string data = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "TheClient");
			if (!quiet && MessageBox.Show("Remove TheClient from this computer?\n\nYour worlds and settings stay in\n" + data, "TheClient", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) return 1;
			try {
				File.Delete(Link); Registry.CurrentUser.DeleteSubKey(ENTRY, false);
				if (!Same(Application.ExecutablePath, Exe)) { File.Delete(Exe); if (Directory.Exists(Folder) && Directory.GetFileSystemEntries(Folder).Length == 0) Directory.Delete(Folder); return 0; }
				// a running file cannot delete itself, so Windows does it a moment later; rd without /s only takes an empty folder
				var s = new ProcessStartInfo(Path.Combine(Environment.SystemDirectory, "cmd.exe"), "/d /c ping -n 3 127.0.0.1 >nul & del \"" + Exe + "\" & rd \"" + Folder + "\""); s.UseShellExecute = false; s.CreateNoWindow = true; s.WorkingDirectory = Environment.SystemDirectory; Process.Start(s);
			} catch (Exception e) { if (!quiet) MessageBox.Show("TheClient could not be removed.\n\n" + e.Message, "TheClient"); return 1; }
			return 0;
		}

		/// Starts Java under our name. Otherwise the taskbar shows and pins Java.
		public static bool Run(string exe, string with, string folder) {
			var s = new Startup(); s.size = Marshal.SizeOf(typeof(Startup)); s.title = ID; s.flags = 0x1000; Started p;
			if (!CreateProcess(exe, new System.Text.StringBuilder("\"" + exe + "\" " + with), IntPtr.Zero, IntPtr.Zero, false, 0, IntPtr.Zero, folder, ref s, out p)) return false;
			CloseHandle(p.process); CloseHandle(p.thread); return true;
		}
		static void Shortcut(string file, string exe) {
			var l = (IShellLink)new ShellLink(); l.SetPath(exe); l.SetWorkingDirectory(Path.GetDirectoryName(exe)); l.SetIconLocation(exe, 0); l.SetDescription("Minecraft with TheClient");
			var key = new Key { group = new Guid("9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3"), id = 5 }; var v = new Value { kind = 31, text = Marshal.StringToCoTaskMemUni(ID) };
			try { var store = (IPropertyStore)l; store.SetValue(ref key, ref v); store.Commit(); } finally { Marshal.FreeCoTaskMem(v.text); }
			((IPersistFile)l).Save(file, true);
		}
		[DllImport("shell32.dll", CharSet = CharSet.Unicode, PreserveSig = false)] public static extern void SetCurrentProcessExplicitAppUserModelID(string id);
		[DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)] static extern bool CreateProcess(string exe, System.Text.StringBuilder line, IntPtr a, IntPtr b, bool inherit, int flags, IntPtr env, string folder, ref Startup s, out Started p);
		[DllImport("kernel32.dll")] static extern bool CloseHandle(IntPtr h);
		[StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)] struct Startup { public int size; public string reserved, desktop, title; public int x, y, w, h, cw, ch, fill, flags; public short show, extra; public IntPtr more, i, o, e; }
		[StructLayout(LayoutKind.Sequential)] struct Started { public IntPtr process, thread; public int pid, tid; }
		[StructLayout(LayoutKind.Sequential, Pack = 4)] struct Key { public Guid group; public int id; }
		[StructLayout(LayoutKind.Sequential)] struct Value { public short kind, a, b, c; public IntPtr text, more; }
		[ComImport, Guid("00021401-0000-0000-C000-000000000046")] class ShellLink { }
		[ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("000214F9-0000-0000-C000-000000000046")] interface IShellLink {
			void GetPath(IntPtr a, int b, IntPtr c, int d); void GetIDList(out IntPtr a); void SetIDList(IntPtr a); void GetDescription(IntPtr a, int b); void SetDescription([MarshalAs(UnmanagedType.LPWStr)] string a);
			void GetWorkingDirectory(IntPtr a, int b); void SetWorkingDirectory([MarshalAs(UnmanagedType.LPWStr)] string a); void GetArguments(IntPtr a, int b); void SetArguments([MarshalAs(UnmanagedType.LPWStr)] string a);
			void GetHotkey(out short a); void SetHotkey(short a); void GetShowCmd(out int a); void SetShowCmd(int a); void GetIconLocation(IntPtr a, int b, out int c); void SetIconLocation([MarshalAs(UnmanagedType.LPWStr)] string a, int b);
			void SetRelativePath([MarshalAs(UnmanagedType.LPWStr)] string a, int b); void Resolve(IntPtr a, int b); void SetPath([MarshalAs(UnmanagedType.LPWStr)] string a);
		}
		[ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99")] interface IPropertyStore { void GetCount(out int a); void GetAt(int a, out Key b); void GetValue(ref Key a, out Value b); void SetValue(ref Key a, ref Value b); void Commit(); }
		[ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("0000010B-0000-0000-C000-000000000046")] interface IPersistFile { void GetClassID(out Guid a); [PreserveSig] int IsDirty(); void Load([MarshalAs(UnmanagedType.LPWStr)] string a, int b); void Save([MarshalAs(UnmanagedType.LPWStr)] string a, [MarshalAs(UnmanagedType.Bool)] bool b); }
	}

	/// A small window while Java is on its way.
	class Wait : Form {
		public bool Closed_; readonly Thread work; int time; readonly System.Windows.Forms.Timer clock = new System.Windows.Forms.Timer();
		public Wait(Thread t) {
			work = t; Text = "TheClient"; ClientSize = new Size(460, 220); FormBorderStyle = FormBorderStyle.FixedSingle; MaximizeBox = false; StartPosition = FormStartPosition.CenterScreen; DoubleBuffered = true; BackColor = Color.FromArgb(21, 20, 45);
			try { Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch (Exception) { }
			clock.Interval = 60; clock.Tick += delegate { time++; if (!work.IsAlive) { clock.Stop(); Close(); } else Invalidate(); }; clock.Start();
			FormClosing += delegate { if (work.IsAlive) Closed_ = true; };
		}
		static void Box(Graphics g, int c, int x, int y, int w, int h) { using (var b = new SolidBrush(Color.FromArgb(c >> 16 & 255, c >> 8 & 255, c & 255))) g.FillRectangle(b, x, y, w, h); }
		protected override void OnPaint(PaintEventArgs e) {
			var g = e.Graphics; double part = all <= 0 ? 0 : Math.Min(1, Interlocked.Read(ref done) / (double)all);
			for (int i = 0; i < 40; i++) Box(g, 0x8A7FC4, i * 97 % 460, i * 53 % 150, 2, 2);
			for (int y = 0; y < 9; y++) for (int x = 0; x < 7; x++) { bool f = x == 0 || x == 6 || y == 0; int k = (x * 7 + y * 13 + time / 6) % 4; Box(g, f ? (x + y) % 2 == 0 ? 0x565B88 : 0x3F4368 : 9 - y <= part * 8 + .01 ? 0xFFD65C : new int[] {0x4A2F9A, 0x5A3AB4, 0x6B48CC, 0x7D58E0}[k], 28 + x * 12, 34 + y * 12, 12, 12); }
			Box(g, 0xFFD98A, 26, 24, 16, 10); Box(g, 0xFFD98A, 98, 24, 16, 10);
			using (var a = new Font("Segoe UI", 20, FontStyle.Bold)) using (var b = new Font("Segoe UI", 10)) { g.DrawString("TheClient", a, Brushes.White, 138, 40); g.DrawString(what, b, Brushes.Lavender, 142, 84); if (all > 0) g.DrawString((Interlocked.Read(ref done) >> 20) + " of " + (all >> 20) + " MB", b, Brushes.Lavender, 142, 106); }
			Box(g, 0x2B3354, 28, 172, 404, 14); Box(g, 0xFFD65C, 28, 172, (int)(404 * part), 14);
		}
	}
}