# Re-Forgematica CurseForge Release Copy

This file is for paste-ready CurseForge text.

Rules for future updates:
- Add a new section for each new version.
- Write for the CurseForge project and release pages first.
- Do not include build paths, Gradle metadata, hashes, or internal engineering notes in the release copy.
- Keep the user-facing release text clean and ready to paste.

## Short Summary

```markdown
Forge 1.18.2 schematic building fork with backpack-aware Easy Place, optional Quark rotation help, server-aware storage, and a native printer.
```

## Project Description Copy

```markdown
# Re-Forgematica

Re-Forgematica is a Forge 1.18.2 fork of Forgematica focused on smoother survival building, especially on multiplayer servers.

This fork keeps the familiar Forgematica/Litematica workflow while adding practical quality-of-life features for players who build from schematics with storage mods, rotation helpers, proxy-style server networks, and rendered-layer printing.

## Main Features

- Adds a normal Minecraft Controls keybind for opening the Forgematica menu
- Improves Easy Place and printer placement matching with exact-NBT checks (allowing clean empty shulker boxes while protecting filled, renamed, or enchanted stacks)
- Improves Easy Place support when using Sophisticated Backpacks, with safe free-slot pre-checks before over-stacked swaps and verified auto-closing
- Avoids swapping away tools when selecting hotbar slots
- Adds optional Quark Rotation Lock support with improved stairs and hoppers orientation mapping and safer lock-clear retries
- Adds a native printer that scans inventory-ready blocks first using eye-centered reach, respects rendered layers, and restores spoofed rotation/sneak state cleanly
- Lets printer speed and range be configured and enforces the interval budget even on rejected attempts
- Improves printer placement for slabs, stairs, rods, ladders, banners, doors, heads, skulls, and directional redstone-style blocks
- Keeps schematic placement data separated across configured backend servers while isolating Singleplayer and Open-to-LAN worlds
- Uses authoritative server-provided backend identity packets when installed server-side, with transfer-command fallback and safe one-time migration
- Hardens schematic saving with temporary-file atomic writes, layer-clamped direct pasting with entity/tick rebasing, and side-effect-free `.mcfunction` export
- Improves client stability during server transfers, chunk rebuilds, and large single-threaded chunk uploads

## Native Printer

The native printer can place nearby missing schematic blocks while you walk through the rendered schematic.

Printer controls are available in the mod config:

- Hold the printer activation key to print temporarily
- Toggle printer mode on or off with the printer toggle key
- Adjust the number of ticks between placements
- Adjust the placement range, defaulting to 4.5 blocks

The printer uses normal placement behavior instead of commands. It scans in two passes from eye position — placing blocks already in your inventory first before opening backpacks — and uses a rotating fairness cursor so candidates are not skipped repeatedly. In creative mode it can use the creative pick-block path, and in survival it uses exact-NBT inventory selection (protecting filled, renamed, and enchanted stacks), including Sophisticated Backpacks when that optional integration is installed.

The printer respects rendered layers, so if you render one layer at a time, it only tries to place blocks from that rendered layer range. Sneak/look-dependent placements defer safely while riding a vehicle, and `printerInterval` applies even when an interaction is rejected.

## Optional Mod Support

### Sophisticated Backpacks

When Sophisticated Backpacks is installed, Re-Forgematica can search carried backpacks for blocks needed by Easy Place or the printer and move them into the hotbar automatically.

It performs a free-slot pre-check before over-stacked swaps, verifies container context and backpack UUID ownership before auto-closing an opened backpack, caches missing items for 10 seconds to reduce repeated scans, and paces content sync requests through a FIFO queue.

### Quark

When Quark is installed on both client and server, Re-Forgematica can use Quark Rotation Lock during Easy Place and printer placement to help place directional blocks — including stairs and hoppers — with the correct orientation. It clears the lock immediately after placement, schedules a confirmation clear, and retries briefly if clearing fails.

Both integrations are optional. The mod still works without them.

## Requirements

- Minecraft Forge 1.18.2 (40.2+)
- MaFgLib (0.1.13+) on clients; dedicated servers do not need MaFgLib for backend identity packets

## Version Highlights

### 1.1.0

- Hardened backend server storage scoping with authoritative server identity packets, dirty-only `forgematica-server.properties` writes, isolated Singleplayer and Open-to-LAN storage, safe one-time unscoped-to-scoped migration, and legacy Singleplayer recovery
- Hardened Easy Place and native printer with exact-NBT matching (protecting filled, renamed, and enchanted stacks), eye-centered reach, two-pass inventory-first scanning, rotation/sneak restoration, vehicle deferral, interval enforcement on rejections, and `250 ms` Easy Place rejection cooldown
- Hardened Sophisticated Backpacks integration with free-slot pre-checks before over-stacked swaps, context and UUID auto-close verification, a 10-second missing-item cache, and a decoupled FIFO content-sync queue
- Hardened Quark Rotation Lock support with accurate stairs and hoppers mapping, confirmation clearing, and up to 3 delayed failure retries
- Hardened schematic saving (atomic temp-file writes where supported), layer-clamped direct paste with entity/tick rebasing, command-task gamerule/feedback restoration, side-effect-free `.mcfunction` export, and a 50 ms per-frame cooperative upload budget under `renderThreadNoTimeout`
- Cleaned up mod metadata so the embedded mod version reports `1.1.0` cleanly

### 1.0.5

- Fixed a client crash when rebuilding schematic preview chunks containing Powah cables
- Cleared schematic-world block entities when schematic chunks are unloaded or replaced so modded block entities can release their client-side state
- Removed existing schematic block entities before installing replacements to avoid duplicate lifecycle registration during preview rebuilds
- Cleared all loaded schematic chunks before discarding the schematic world

### 1.0.4

- Made backend identity packets optional for connection compatibility
- Clients can join servers that do not have Re-Forgematica installed
- Servers with Re-Forgematica installed can still send backend IDs for placement storage scoping
- Improved proxy/server reconnect persistence so loaded schematics stay attached to the correct backend after server-switch commands
- Prevented reconnect timing from falling back to default placement storage

### 1.0.3

- Added optional server-side backend identity packets for proxy/server networks
- Backend servers auto-generate stable UUIDs for client placement storage scoping
- Kept render, GUI, schematic, and hotkey systems client-only on servers
- Dedicated servers no longer require MaFgLib just to run the backend identity packet path

### 1.0.2

- Removed the default `V` and `CAPS_LOCK` printer hotkeys so printer activation and toggle start unbound

### 1.0.1

- Added native schematic printer mode for placing rendered schematic blocks around the player
- Added printer hold and toggle hotkeys, configurable placement delay and range, and rendered-layer filtering
- Added improved placement handling for slabs, stairs, rods, ladders, wall-attached blocks, banners, doors, heads/skulls, and directional redstone-style blocks

## Credits

Re-Forgematica is based on Forgematica / Litematica-Forge, which is based on Litematica by masa.

The native printer was implemented independently for this fork, with behavior informed by Minecraft placement mechanics, Litematica Easy Place handling, and the open-source Forgematica printer ecosystem. Recognition goes to NeoForgematicaPrinter by Reime0 and the original ForgematicaPrinter project credited upstream by NeoForgematicaPrinter.
```

## 1.1.0

### Release Copy

```markdown
## 1.1.0

Major stability and quality update across server scoping, Easy Place, the native printer, optional integrations, file saving, pasting, and rendering.

- **Server Storage Scoping:** Server-provided identity packets take priority over transfer-command fallback, `forgematica-server.properties` writes only when changed, Singleplayer and Open-to-LAN worlds stay isolated, one-time unscoped-to-scoped migration preserves originals, and legacy Singleplayer files are recovered cleanly.
- **Easy Place & Native Printer:** Exact-NBT placement matching (clean empty shulkers allowed; filled, renamed, and enchanted stacks protected), eye-centered reach, two-pass inventory-first scanning with a rotating fairness cursor, safer spoofed rotation/sneak restoration, vehicle deferral, `printerInterval` enforcement on rejected interactions, and a `250 ms` Easy Place rejection cooldown.
- **Sophisticated Backpacks & Quark:** Safe free-slot pre-check before over-stacked backpack swaps, verified container context and UUID ownership before auto-closing, `10 s` missing-item cache and `250 ms` FIFO sync queue; accurate Quark stairs and hoppers rotation mapping with confirmation clear and up to 3 delayed retries.
- **World, File & Render Safety:** Layer-clamped direct paste with entity and tick rebasing, restored command-task gamerule/feedback state, side-effect-free `.mcfunction` export, temporary-file atomic schematic saves where supported, `50 ms` per-frame cooperative upload budget under `renderThreadNoTimeout`, and safer chunk-cache teardown.
- **Compatibility:** Embedded mod metadata now cleanly reports version `1.1.0` for Minecraft `1.18.2` / Forge `40.2+`. MaFgLib remains client-only so dedicated servers still run without it.

Full changelog: https://github.com/HoYin1600p/Re-Forgematica/releases/tag/v1.1.0
```

## 1.0.5

### Release Copy

```markdown
## 1.0.5

- Fixed a client crash when rebuilding schematic previews that contain Powah cables
- Improved schematic-world block entity cleanup when preview chunks are unloaded or replaced
- Prevented duplicate client-side block entity lifecycle registration during schematic preview rebuilds
- Cleared loaded schematic chunks before removing the schematic world
```

## 1.0.4

### Release Copy

```markdown
## 1.0.4

- Made the backend identity packet channel optional
- Re-Forgematica clients can now join servers that do not have Re-Forgematica installed
- Servers with Re-Forgematica installed still send stable backend IDs for placement storage scoping
- Servers without Re-Forgematica use the existing client-side command fallback
- Improved schematic placement persistence when switching between proxy/backend servers
- Fixed reconnect timing where loaded schematics could be saved or loaded from the default storage file instead of the active backend scope
- Backend command aliases are now handled as transfer hints, so placements are saved before the switch and loaded after the destination world is ready
```

## 1.0.3

### Dev Copy

```markdown
## 1.0.3

- Added optional server-side backend identity packets for proxy/server networks
- Each backend server can auto-generate a stable UUID in `config/forgematica-server.properties`
- Clients use the server-provided identity to load the correct schematic placements on login
- Command-based backend scoping remains available as a fallback
- Server-side loading is intentionally minimal and does not initialize rendering, GUI, hotkey, or schematic systems
- MaFgLib is a client-only dependency; dedicated servers can run this jar without MaFgLib installed
- Fixed unbound printer activation being treated as always held
```

## 1.0.2

### Release Copy

```markdown
## 1.0.2

- Removed the default `V` and `CAPS_LOCK` printer hotkeys
- Printer activation and printer toggle now start unbound by default
- Printer controls remain configurable from the mod config
```

## 1.0.1

### Release Copy

```markdown
## 1.0.1

- Added native schematic printer mode for placing rendered schematic blocks around the player
- Added printer hold and toggle hotkeys
- Added configurable printer placement delay and placement range
- Made printer placement respect the current rendered schematic layer range
- Added creative-safe printer item selection through the creative pick-block path
- Added survival printer item selection through the existing inventory path, including Sophisticated Backpacks item pulls when available
- Improved printer handling for slabs, stairs, end rods, rod-style blocks, ladders, wall banners, wall signs, wall skulls, wall torches, buttons, levers, trapdoors, heads, skulls, and directional redstone-style blocks
- Added stricter support-face placement so face-attached blocks wait for the intended support block and attach to the schematic face
- Improved observer and other directional redstone placement so schematic orientation is used instead of the player's current look direction
- Improved standing head/skull placement so 16-step rotation is preserved and floor skulls place on the top surface instead of becoming wall skulls
- Added safeguards for layered double-height blocks such as doors, tall plants, and banner-style blocks
- Updated Re-Forgematica README and CurseForge copy with printer feature details and attribution
```
