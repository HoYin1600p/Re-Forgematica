# Re-Forgematica

Re-Forgematica is a fork of [Forgematica / Litematica-Forge](https://github.com/ThinkingStudios/Litematica-Forge), the unofficial Forge port of [Litematica](https://github.com/maruohon/litematica).

This fork focuses on survival building workflows on Forge servers, especially Easy Place behavior with backpack storage, orientation helpers, native printing, and proxy-style server networks with backend-aware placement storage.

## Latest Patch

### Unreleased

- Hardened backend server storage scoping: dedicated-server identity packets are used first when present, with configured transfer-command fallback (e.g., `/lobby`, `/survival`), isolated Singleplayer/Open-to-LAN storage, conditional one-time unscoped-to-scoped copying for the first eligible backend, and Singleplayer legacy `_server_<uuid>_` recovery.
- Hardened native printer and Easy Place: exact-NBT placement matching (clean empty shulkers allowed, filled/renamed/enchanted stacks protected), eye-centered reach, two-pass inventory-first scanning, rotation spoof safeguards with vehicle deferral, interval budget enforcement on rejected interactions, `250 ms` Easy Place rejection cooldown, and `hasPendingSpoof()` coordination.
- Hardened optional Quark and Sophisticated Backpacks integrations: accurate stairs and hoppers rotation mapping with 1 confirmation clear (or up to 3 delayed failure retries); safe free-slot pre-checks before over-stacked swaps, complementary `ITEM_BACKPACK` context and UUID ownership checks on auto-close, a `10 s` structural missing-item cache, and a decoupled FIFO content-request queue.
- Hardened world, file, and render safety: temporary-file schematic writes with atomic replace where supported (and guarded fallbacks elsewhere), layer-clamped direct paste with entity/tick rebasing, side-effect-free `.mcfunction` export, dedicated-server loading without MaFgLib (`displayTest = "IGNORE_ALL_VERSION"`), and a `50 ms` per-frame cooperative processing budget for single-threaded chunk uploads when `renderThreadNoTimeout` is enabled.

### 1.0.5

- Fixed a client crash when rebuilding schematic previews that contain Powah cables.
- Cleared schematic-world block entities when preview chunks are unloaded or replaced so modded block entities can release their client-side state.
- Removed existing schematic block entities before installing replacements to help prevent duplicate lifecycle registration during preview rebuilds.
- Cleared all loaded schematic chunks before discarding the schematic world.

## Changes In This Fork

### Forge Controls Keybind

Re-Forgematica adds a normal Minecraft/Forge Controls entry:

- Category: `Re-Forgematica`
- Key: `Open Menu`
- Default: unbound

The original internal Litematica/Forgematica main-menu hotkey no longer has a default key assigned. Bind the Forge Controls entry if you want a standard Minecraft Controls key for opening the menu. The rest of the existing Litematica/Forgematica hotkeys remain configurable from inside the mod's own config screens.

### Sophisticated Backpacks Support

Re-Forgematica adds optional Easy Place integration for [Sophisticated Backpacks](https://www.curseforge.com/minecraft/mc-mods/sophisticated-backpacks).

When Easy Place needs a block that is not already in the player inventory, the mod can:

- Detect Sophisticated Backpacks in the player's inventory.
- Open carried backpacks while Easy Place is trying to pick the required block.
- Search the opened backpack container for the requested placement item.
- Match the required item using block/item identity and NBT where needed.
- Pull the required block into a hotbar slot after running a safe free-slot pre-check before over-stacked swaps.
- Swap the displaced hotbar item back into the backpack where possible.
- Use complementary `ITEM_BACKPACK` container context and backpack UUID ownership checks before auto-closing an opened backpack: explicit mismatches are rejected, auto-close is refused when neither can be verified, a matching UUID alone is accepted if context is unavailable, and verified context alone is accepted if the handler UUID is unavailable.
- Cache structural missing-item lookups for `10 s` (invalidating no-space entries when a free slot appears) and drain content sync requests through a decoupled FIFO queue (`250 ms` pacing).
- Retry patiently while backpack contents sync from the server, falling back through all carried backpacks if cached contents are stale or incomplete.
- Suppress repeated Easy Place prevention warnings while a backpack transfer is still pending.

There is also a Generic config option, `sophisticatedBackpacksAvoidSwappingTools`, enabled by default. When enabled, Re-Forgematica avoids using the currently held tool or damageable item as the hotbar slot to swap into the backpack. It prefers an empty, block, non-tool, or pick-blockable hotbar slot instead.

Sophisticated Backpacks is optional. If it is not installed, this integration is inactive.

### Quark Rotation Lock Support

Re-Forgematica adds optional Easy Place integration for [Quark](https://github.com/VazkiiMods/Quark)'s Rotation Lock feature.

On multiplayer Forge servers where Quark is installed on both client and server, Easy Place can temporarily send Quark a rotation-lock profile matching the schematic block state before placing the block, including accurate stairs and hoppers mapping alongside common facing, axis, slab, and vertical slab cases. After the placement packet is sent, the lock is cleared immediately; when that immediate send succeeds, 1 confirmation clear is scheduled two client ticks later on the same server session, and when it fails, up to 3 delayed failure retries are attempted on subsequent two-tick intervals.

This helps Easy Place respect orientation for blocks supported by Quark's rotation-lock logic and reduces the risk of leaving the player stuck in a locked orientation state.

Quark is optional. Re-Forgematica does not bundle Quark, does not compile against Quark, and uses runtime reflection so the mod still loads normally without Quark.

### Easy Place Behavior

The existing Litematica Easy Place protocols are preserved:

- Single-player v3 handling is left unchanged.
- Carpet-compatible v2 handling is left unchanged.
- Multiplayer without Carpet still keeps the existing slab-only behavior.
- Quark rotation lock is only attempted when the active Easy Place protocol is `Slabs only` or `None`, so it does not compete with Carpet or v3 placement handling.
- Placement item selection uses exact-NBT matching: clean empty shulker boxes are allowed for plain targets, while filled, renamed, or enchanted stacks are protected from accidental placement.
- Easy Place returns handled results with a `250 ms` rejection cooldown to prevent duplicate vanilla click fallthrough, and defers safely while the native printer has an active deferred rotation spoof (`hasPendingSpoof()`).

### Native Schematic Printer

Re-Forgematica includes a native printer mode for placing rendered schematic blocks around the player using normal placement packets.

Printer controls and settings are available in the mod config:

- `printerMode`: toggles automatic printing.
- `printerInterval`: controls how many client ticks to wait between placement attempts.
- `printerRange`: controls the placement scan range, defaulting to `4.5` blocks.
- `printerActivation`: hold key, default unbound, to print while held.
- `printerToggle`: toggle key, default unbound, to turn printer mode on and off.

The printer only scans blocks inside the current rendered layer range, using eye-centered reach and a two-pass scan: Pass 1 checks inventory-ready blocks first without opening backpacks, and Pass 2 handles remaining candidates that require backpack pulls (deduplicated per scan with a rotating fairness cursor). It uses the existing creative pick-block path in creative mode and exact-NBT inventory selection in survival mode (clean empty shulkers allowed; filled, renamed, or enchanted stacks protected), including Sophisticated Backpacks item pulls when that integration is available.

Rotation spoofing safeguards resend/restore player rotation cleanly, defer sneak/look-dependent placements while riding a vehicle, and enforce the `printerInterval` budget even when an interaction is rejected. Easy Place checks `SchematicPrinter.hasPendingSpoof()` to help prevent collisions with an active deferred rotation spoof.

Placement handling has been hardened for common schematic edge cases:

- Top slabs and stair halves use adjusted hit positions so they do not default to bottom placement.
- End rods, rods, ladders, wall banners, wall signs, wall skulls, wall torches, buttons, levers, trapdoors, and other face-sensitive blocks prefer the schematic face instead of any nearby valid face.
- Observers, repeaters, comparators, pistons, dispensers, droppers, and other directional redstone-style blocks use schematic orientation instead of the player's current look direction.
- Standing heads/skulls preserve their 16-step schematic rotation and click the support block below so they place on the top surface instead of becoming wall skulls.
- Double-height blocks such as doors, tall plants, and banner-style blocks are guarded so partially rendered layers do not cause the wrong half to be placed.

The printer was implemented independently for this fork. Its behavior was informed by Minecraft placement mechanics, Litematica Easy Place protocol handling, and the open-source Forgematica printer ecosystem, especially NeoForgematicaPrinter.

### Proxy Server Storage Scoping

Re-Forgematica can separate loaded schematic placement data by backend server alias, not just by Minecraft dimension. This is intended for Velocity/Bungee-style networks where multiple servers use the same dimension names and players transfer between servers with commands.

When Re-Forgematica is also installed on backend servers, each backend sends a stable storage scope ID to clients on login. The server-side portion is intentionally tiny and does not initialize the rendering, GUI, schematic, or hotkey systems. It does not require MaFgLib on dedicated servers; MaFgLib is still required on clients. It only sends an identity packet. Each backend stores its identity in `config/forgematica-server.properties`:

- `serverStorageScopeId`: auto-generated UUID fallback.
- `serverStorageScopeName`: optional stable alias to send instead of the UUID.

The Generic tab includes these options:

- `serverStorageScopeFromCommands`: enables backend storage scoping (`true` by default). When enabled, dedicated-server identity packets are used first when present, with configured transfer-command fallback when no identity packet is sent. Singleplayer and Open-to-LAN worlds remain completely isolated.
- `serverStorageScopeCommands`: comma-separated backend transfer command names (configurable per network). For example, if configured with `lobby, survival`, sending `/lobby` or `/survival` scopes the saved loaded-schematic data to that backend name. Existing default command entries are retained for backward compatibility with older installs.
- `serverStorageScopeInitial`: optional initial backend scope to use before any transfer command has been captured.

On first connection to an eligible scoped backend, Re-Forgematica performs a conditional, one-time copy of unscoped placement files into the active backend scope — keeping the originals intact and skipping a new migration when completion markers or `_server_` files already exist, or when transferring from an already-loaded unscoped world (while allowing an interrupted migration to resume on its originally recorded backend). Singleplayer also recovers legacy `_server_<uuid>_` files if any were previously created, keeping Singleplayer and multiplayer placements separated.

If your network always logs players into a known server first, set `serverStorageScopeInitial` to that server alias, for example `lobby`. If it is left empty, Re-Forgematica stays unscoped until a server identity packet or configured transfer command is received.

During proxy transfers, command aliases are treated as pending transfer hints instead of immediate storage loads. Re-Forgematica saves the current backend first, promotes the pending alias during `onGameJoin` pre-join, loads placement data afterward, and allows a subsequently received authoritative dedicated-server identity packet to supersede that alias and reload. If the client briefly lacks a server/world name during reconnect, the last known scoped server and dimension are reused to help prevent placement storage from falling back to the default JSON file.

### Server Transfer, World, File, and Render Safety

Re-Forgematica includes lifecycle hardening for server transfers, schematic files, pasting, and rendering:

- Saves current placement data immediately before a configured server transfer command is sent.
- Promotes the pending backend scope during `onGameJoin` pre-join before loading placement data; a subsequently received authoritative dedicated-server identity packet can supersede that alias and reload.
- Keeps active scoped storage away from the default JSON file during reconnect timing gaps.
- Recreates the schematic world if the client reconnects before it is available.
- Reloads placement data after transfer recovery.
- Adds null guards around schematic rendering, material lists, ray tracing, and placement helpers while the transfer is in progress.
- Uses temporary-file writes with atomic replace where supported (and guarded fallbacks elsewhere) when saving schematics to reduce the risk of partial or corrupted files.
- Clamps direct paste operations to the active render layer range and rebases pasted entity/tick positions accurately.
- Keeps `.mcfunction` export side-effect-free (does not mutate the live world while writing function files).
- Allows dedicated servers to load the jar without MaFgLib (`displayTest = "IGNORE_ALL_VERSION"`).
- Applies a `50 ms` per-frame cooperative processing budget for single-threaded chunk uploads while `renderThreadNoTimeout` is enabled (`true` by default) to limit accumulated work and help prevent multi-second client freezes (not a hard cap on a single slow task).

This helps prevent loaded schematics from rendering on the wrong backend and reduces the risk of crashes, lost renders, or world/file corruption while building or moving between servers.

## Compatibility Notes

The backpack and Quark integrations are best-effort compatibility layers. They depend on implementation details of the target mods and may need updates if those mods change their internal class names, packet names, or container behavior.

If an optional integration fails to initialize, it disables itself and the base Forgematica behavior remains available.

## Credits

- [Litematica](https://github.com/maruohon/litematica) by masa/maruohon: original schematic mod and Easy Place behavior.
- [Forgematica / Litematica-Forge](https://github.com/ThinkingStudios/Litematica-Forge) by TexTrue and ThinkingStudio: Forge port used as the base for this fork.
- [Sophisticated Backpacks](https://www.curseforge.com/minecraft/mc-mods/sophisticated-backpacks) by P3pp3rF1y: optional backpack integration target.
- [Quark](https://github.com/VazkiiMods/Quark) by Vazkii and contributors: optional rotation-lock integration target.
- [NeoForgematicaPrinter](https://github.com/Reime0/NeoForgematicaPrinter) by Reime0: behavioral reference and inspiration for printer rotation/placement handling.
- Original [ForgematicaPrinter](https://github.com/ThinkingStudio/ForgematicaPrinter) work credited by NeoForgematicaPrinter: prior printer project that NeoForgematicaPrinter was based on.

## Licensing

Re-Forgematica is a fork of LGPLv3-covered Litematica/Forgematica code. The combined mod remains distributed under the GNU Lesser General Public License version 3.0; see [LICENSE](LICENSE).

New Re-Forgematica additions are also offered under an MIT-style permissive grant to the maximum extent they are separable from the upstream LGPLv3 work; see [LICENSE_RE-FORGEMATICA.md](LICENSE_RE-FORGEMATICA.md). That grant does not relicense upstream Litematica, Forgematica, or other third-party code.

Optional integrations do not bundle Sophisticated Backpacks or Quark. Users must install those mods separately if they want the related functionality.

Referenced project licenses:

- Litematica: LGPL-3.0
- Forgematica / Litematica-Forge: LGPL-3.0
- Quark: CC BY-NC-SA 3.0, as listed in Quark's repository license
- Sophisticated Backpacks: All Rights Reserved, as listed for that project
