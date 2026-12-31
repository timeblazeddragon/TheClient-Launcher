# AGENTS.md — TheClient Launcher

This repository is the native launcher for the shared TheClient project. Read the [shared product direction](https://github.com/timeblazeddragon/TheClient/blob/main/AGENTS.md) and [contribution audit](https://github.com/timeblazeddragon/TheClient/blob/main/docs/CONTRIBUTION-AUDIT.md) alongside this guide once the paired documentation PR is merged. Until then, this file contains the local engineering guardrails.

## Partnership and priorities

GritzIzGreat leads creative direction, UX, visuals, world-building, product research/specifications and contributes implementation; timeblazeddragon leads existing native architecture and integration. Equal partners, joint decisions, shared reviews. Preserve this working Java launcher; do not bring back the abandoned separate Eclipse/Tauri/Prism launcher architecture, wholesale rewrite the UI or introduce another launch step. Working name remains TheClient until both approve an original new name and a migration plan.

First priority is reliable and validated direct installation/launch/update/authentication plus performance; second, refine the launcher design and version atlas using actual game lobby snapshots; subsequent work supports the modern PvP Academy (sword/crystal/mace first), mods, friends, cosmetics and themed interactive lobby. Primary audience is competitive PvP, but the launcher must remain useful to any Minecraft owner. Native game features belong in the native client repository, not this launcher's UI.

## Architecture map

- `src/main/java/theclient/launcher/Main.java`: CLI entry, normal window startup and diagnostics. Consult actual options before using; test in a dedicated temporary folder.
- `Home.java`, `Game.java`, `Pack.java`, `Net.java`, `Swap.java`: release catalog, selection, installation/repair, launch, download/verification and replacement/rollback. Preserve existing compatibility and user data.
- `View.java`, `Pages.java`, `Scene.java`, `Tones.java`: Swing/Java2D visual and interaction layer, themed scenes and styles. Preserve established API and behavior.
- `Specs.java`, `ModFile.java`, `Other.java`, `Crash.java`: hardware/defaults, mod compatibility, imports and diagnostics. Review current implementation before extending.
- `Friends.java`, `Relays.java`, `src/main/java/theclient/core/`: social features and protocol. TheClient accounts are not Minecraft entitlements. Treat identity, storage, transport and networking as sensitive; review with maintainers. Do not make unverified privacy guarantees.
- `windows/`: C# bootstrap / PowerShell build and smoke tests. `mac/`: app shell/bootstrap and packaging. `.github/workflows/build.yml`: current Windows CI, including Mac ZIP generation.
- `src/test/java/theclient/launcher/LauncherTest.java` and `DesignTest.java`: regression and fixture coverage. Extend the existing tests.
- The public release feed lives in [TheClient](https://github.com/timeblazeddragon/TheClient). Keep feed contract, pack names, checksums and versioning compatible. Separate launcher JAR, wrapper, client mod, pack, and Minecraft versions.

## Build and verification

- Build using Java 21 and checked-in Gradle wrapper: `./gradlew test jar` (Windows: `gradlew.bat test jar`). The source compilation target is Java 17; keep the installed runtime and game's runtime distinct.
- Windows: run `windows/build.ps1` and `windows/test.ps1` on Windows. Mac: follow current workflow/README and test the produced package on Apple Silicon and Intel where actually supported. Linux is a priority for validated support, not a currently guaranteed installer platform. Do not mistake ZIP generation on Windows for a Mac runtime test.
- Latest inspected CI run [52624772893](https://github.com/timeblazeddragon/TheClient-Launcher/actions/runs/52624772893) passed the Windows build/tests and Mac ZIP generation; signing step was skipped. A fresh task must run relevant tests and state limitations honestly.
- Keep test fixtures isolated from real user data. Cover clean install, interruptions, retry, repair, broken downloads, incompatible mods, upgrade/downgrade/rollback, preserved saves/settings, launch failures. Add tests for touched behavior. Use existing screenshot tooling for visual fixtures and capture rendered results at realistic dimensions/HiDPI; verify interactions on actual OSes.
- No hardcoded passwords, private keys, raw OAuth tokens, personal machine paths or secret-bearing logs in code/tests/PRs. Keep `README.md` and release instructions consistent with verified behavior.

## Authentication, release and data

- The current README describes in-game login; audit native integration before changing the flow. Goal: project-authorized Microsoft sign-in and launch for owners, no separate launcher, and legitimate offline operation tied to previously verified entitlement and local installed files. Do not convert demo into unowned full play, use unrelated client AppIDs or circumvent ownership; don't claim sign-in is approved for a different product without confirming authorization scope. Use PKCE, secure session storage, correct refresh/logout, non-secret actionable errors. Coordinate AppID configuration and verify sign-in with a test account after authorized scope is confirmed.
- Preserve downloaded data, worlds, accounts, existing installs, and custom mods. Explicit confirmation/backup for destructive repairs or migrations. Support reversible profiles, dependency-aware compatibility, clearly labeled unavailable versions. No distributing game binaries or unlicensed mods.
- Preserve checksums, retry, safe archive extraction and rollback behavior, improve signed release/manifest verification, provenance, failure tests, and clear status. Keep auto-update optional. Do not publish, sign or deploy releases without both partners' agreed release process. Review privacy documentation and social consent/block/report flows; network tests use consenting test accounts. Discuss sensitive issues privately.

## UI and optimization quality

- A distinctive premium competitive launcher, authentically Minecraft-inspired visuals, rich actual isometric lobby snapshots with variation appropriate to versions/seasons. Existing real user assets and theme art are the starting point. Make version selection, account, settings, download progress and Play immediate and legible. Avoid generic AI-looking UI and cosmetic rebuilds that break functionality.
- Read relevant available Emil/animations.dev skill instructions before design/coding. Research, prototype, approve and implement creative changes in small slices; preserve accepted visual decisions. No decorative animation on frequent keyboard actions. Clear focus/keyboard navigation, readable labels, accessible custom controls, contrast, resilient sizes, reduced-motion and optional low-graphics mode. Profile startup, idle rendering and interaction before tuning; test real before/after captures.
- For optimization, use repeatable scenarios with matching version/workload/settings. Measure FPS, 1% lows, p95/p99 frame times, CPU/GPU/RAM and startup. Treat the client's performance as separate from launcher performance. One-click hardware-aware optimization should preview changes, preserve choices and provide rollback. Do not promise universal FPS increases, or speculative JVM flags with no baseline.
- Keep core UI patterns consistent across launcher, client HUD and website; benchmark and approval first for new heavy graphical dependencies.

## Contribution sequence

1. Verify launcher clean-build baseline and improve cross-platform coverage; obtain native source/testing access so authentication and game integration can be safely coordinated.
2. Separate install/authentication/update safety work from visual rework. Deliver small tested PRs that preserve user data and existing features.
3. Establish performance baselines and reversible preset improvements. Prototype original brand/UI with the existing assets, get approval, then implement the selected design.
4. Integrate tested native feature/version capabilities (Academy, lobby, mod compatibility, friends) rather than reimplementing game functions here.

Always branch from the latest agreed base, read local instructions, plan narrow acceptance criteria, test, collect evidence and submit a reviewable PR. Major dependencies, data migrations, release workflows and brand changes require joint review. Never merge another partner's work or ship a release just because a tool completed successfully. The initial audit is a starting point, not a mandate to rewrite.
