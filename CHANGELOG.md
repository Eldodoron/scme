# Changelog for SCME Mod (Multiplayer Performance Enhancements)

## 2026-11-14 – Multiplayer / Server‑Friendly Fixes

- **Per‑player arena tickets**
  - Replaced the global ticket radius inflation in `ChunkMapMixin` with a per‑player `SCME_ARENA_TICKET` region ticket.
  - Only players with an active arena lock now receive the expanded view distance, preventing other players from loading huge areas.
- **Structure scan throttling**
  - Added a per‑player cache `LAST_STRUCTURE_SCAN` with a 4‑tick cooldown in `ArenaDetector`.
  - Scans now run only when a player changes chunk or after the cooldown, dramatically reducing CPU load on busy servers.
- **NPE fix on arena exit**
  - Fixed the null‑pointer exception caused by ordering of `removePlayer`/`addPlayer` in `ChunkMapMixin`.
  - Added null‑guards and ensured removal only occurs when the 2‑D chunk changes.
- **Server shutdown / player logout cleanup**
  - Implemented `clearStructureBoxCache()` and invoked it from common server shutdown events.
  - Added `BayerChunkDissolveController.clear()` on client logout to avoid visual artifacts.
- **Shader uniform warning silencing**
  - Added a dummy reference to uniforms in `energy_barrier.fsh` to suppress startup warnings.
- **Tests**
  - All unit tests pass (`gradlew test`) after the changes.

These changes make SCME safe for multiplayer environments without sacrificing existing functionality such as quick‑lock, visual borders, or debug tools.

---

*Generated automatically by Antigravity on 2026‑11‑14.*