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
