![Acropolis before and after SCME](https://media.forgecdn.net/attachments/2166/109/scme_comparison_cyan-png.png)

SCME moves chunk loading, simulation distance, entity tracking, and the client render grid off the player and anchors them to a structure or fixed location in the world.

**Modpack developers and mod authors:** scroll down to the **For Modpack & Mod Developers** section at the bottom for the wiki, datapack formats, KubeJS 7.2 docs, Java API reference, and GitHub source.

## How it works

Normally, everything chunk-related follows you around. Every time you cross a 16x16 chunk line, the server moves your chunk tickets, loads new chunks ahead, unloads chunks behind, and the client drops and rebuilds terrain meshes. To see across a large island or dungeon from one edge to the other, you end up cranking Render Distance way higher than needed.

When you enter a configured structure, island, or saved spot, SCME pins the center of chunk loading, simulation, entity tracking, and your client chunk grid to that location until you leave. Chunks inside the area stay loaded and ticking while you move around, far-side terrain meshes stay put, and you can see the whole area without raising global Render Distance.

Once you leave the area, everything goes back to normal vanilla behavior.

## Screenshots

![Naga Courtyard square outline](https://media.forgecdn.net/attachments/2166/103/screenshot_20261106_110421_710_keybind_f8-png.png)

*Naga Courtyard (Twilight Forest) locked to a square footprint.*

![Chaos Island circle outline](https://media.forgecdn.net/attachments/2166/104/screenshot_20261107_235125_949_keybind_f8-png.png)

*Chaos Island (Draconic Evolution) locked to a circular footprint.*

![Kraken's Rise](https://media.forgecdn.net/attachments/2168/30/krakenrise-png.png)

*Kraken's Rise (Bosses' Rise).*

## What's included

By default, SCME stays quiet and only activates during active boss fights (boss-only mode). You can change that globally, per mod, or per structure in Cloth Config or the built-in config menu. Individual players can also dismiss or restore a specific structure instance in one world without affecting anything else.

Areas can use circle, square, diamond, or rectangle footprints with full 3D height bounds, so underground structures won't activate from the surface above. Entry and exit chunk wave transitions, shaped border fog, and optional perimeter borders are all configurable, with optional compatibility for Sodium, Iris, Cloth Config, Distant Horizons, and Atmospherics.

Default profiles are included for Vanilla (Main End Island, Ocean Monument, Ancient City, Trial Chambers, Nether Fortress, Bastion, Stronghold, Woodland Mansion, and more), Draconic Evolution, L_Ender's Cataclysm, The Twilight Forest, Bosses' Rise, Bosses of Mass Destruction, IDAS, Mowzie's Mobs, Alex's Caves, and Blue Skies.

Press F9 to toggle a personal lock around your current chunk. Commands (`/scme`) and debug tools (F7 outline, F8 snapshot) are turned off by default and can be enabled in the config.

## For Modpack & Mod Developers

SCME exposes its spatial locking system so packs and other mods can add their own structures, fixed-coordinate zones, entity-bound zones, boss state callbacks, and client hooks without modifying SCME itself.

- **Wiki & Docs:** https://eldodoron.github.io/scme/
- **Datapack Guide** (live `/reload` JSON profiles, static zones, and tags): https://eldodoron.github.io/scme/datapacks
- **KubeJS 7.2 Guide** (optional, built in via kubejs.plugins.txt): https://eldodoron.github.io/scme/kubejs
- **Java API 1.0.0** (compileOnly, dedicated-server-safe client API): https://eldodoron.github.io/scme/java-api
- **GitHub Source:** https://github.com/Eldodoron/scme
- **Issues:** https://github.com/Eldodoron/scme/issues
