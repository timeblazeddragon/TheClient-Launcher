# TheClient launcher

A small launcher that installs and starts [TheClient](https://github.com/timeblazeddragon/TheClient), a client mod for Minecraft: Java Edition, on Windows and Mac.

- Shows every version of TheClient and starts the one you pick.
- Gets Java and Minecraft from Mojang, and TheClient from its GitHub page. Every file is checked against its checksum.
- The launcher signs nobody in. The game starts as Minecraft's demo, and you sign in with Microsoft inside of the game. You need your own copy of Minecraft: Java Edition.

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.

## Updates
When it opens, the launcher looks on the GitHub page of [TheClient](https://github.com/timeblazeddragon/TheClient) for new versions of the game and of itself.

- A new launcher is a file called `launcher-VERSION.jar`. It is loaded into `%APPDATA%\TheClient\launcher` (Mac: `~/Library/Application Support/TheClient/launcher`) and only used if its checksum is right.
- The window then changes to the new version by itself, but not while you play, load something or are on another page. If the new one does not open, the old one stays.
- `TheClient.exe` and the Mac app around it never change by themselves. The jar is not signed on its own.
- You can switch this off: Settings in the launcher.

## License
The launcher is free software under the [GNU GPL, version 3](LICENSE). TheClient itself (the mod), Java and Minecraft are not part of this project. They are downloaded when you use the launcher and have their own licenses.

## Build it
Java 21: `./gradlew test jar`, then on Windows `windows/build.ps1`. The result is `build/app/TheClient.exe`.

## What it puts on your computer
On Windows, `TheClient.exe` asks if it should install itself. If you say yes, it does that for your user, without administrator rights: a copy in `%LOCALAPPDATA%\Programs\TheClient`, an entry in the Start menu and one in Settings > Apps. The game, your worlds and your settings are in `%APPDATA%\TheClient` (Mac: `~/Library/Application Support/TheClient`).

## Remove it
Windows: Settings > Apps > TheClient > Uninstall. Mac: delete the app. Your worlds and settings stay. To remove them too, delete the folder of the game, but copy your worlds first.

## Code signing policy
Not signed yet. We are applying for this: free code signing provided by [SignPath.io](https://signpath.io), certificate by [SignPath Foundation](https://signpath.org).

- Author, reviewer and approver: [timeblazeddragon](https://github.com/timeblazeddragon)
- Every release is built by GitHub from the code in this repository and approved by hand.

## Privacy
The launcher collects nothing and has no server of its own. It talks to Mojang to load the game, to Fabric and Modrinth for the files the game needs, and to GitHub to look for new versions. Looking for new versions can be switched off in Settings.