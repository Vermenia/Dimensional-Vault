# Dimensional Vault

[English documentation](docs/README_en_US.md) | [简体中文文档](docs/README_zh_CN.md) | [GitHub](https://github.com/Vermenia/Dimensional-Vault)

Dimensional Vault is a NeoForge 1.21.1 mod centered on a persistent, high-capacity Storage Ring.

## Current gameplay

- Craft a Storage Ring from obsidian, nether stars, and an Eye of Ender.
- Sneak and right-click to deposit eligible items from the main inventory.
- Right-click normally to open a five-row, paginated storage browser.
- Search by item identifier, display name, or tooltip description; queries are debounced client-side, bounded to 50 characters, validated against the active menu, and filtered server-side.
- Left-click a stored variant to withdraw one stack; right-click it to withdraw one item.
- Shift-click inventory stacks while the browser is open to deposit them directly.
- NeoForge item automation sees one virtual port: insertion accepts any eligible variant and extraction returns the oldest stored variant first.
- Each ring carries a lightweight storage UUID. The actual contents are stored once in world saved data, so large inventories are not copied into item synchronization packets.
- Copied rings with the same UUID intentionally access the same vault.
- The first player to use an unowned vault becomes its owner. Vaults are private by default; owners can switch them to public from the browser, while operators retain recovery access.
- Every newly initialized ring is a Master Ring. An owner holding the Master Ring can run `/dimensionalvault copy` to create a linked Child Ring; copying forces the vault public. Child Rings can store and withdraw while the vault is public, but cannot copy, manage access, or transfer ownership. Setting the Master Ring's vault private revokes all Child Rings at once.

## Architecture

- `RingData` is a persistent data component containing the vault UUID and tooltip statistics.
- Every storage UUID has an independent overworld `SavedData` file, so saving one active ring never serializes unrelated vaults and the contents remain available from every dimension.
- Existing monolithic `dimensionalvault_vaults.dat` worlds migrate lazily and per UUID. A persisted migration marker prevents repeated imports, while the legacy entry remains as a crash-safe backup until the dedicated file has survived a reload.
- `StorageVault` uses item-identity and component-hash indexes, then performs exact component comparison only inside collision buckets. Counts use signed 64-bit integers with an exact total capacity of `9,223,372,036,854,775,807` items per vault.
- The browser uses vanilla menu synchronization and sends only the current 45 visible variants instead of synchronizing the entire vault.
- Localized client tooltips are indexed incrementally with a per-tick time budget. Matching item types are sent as a bounded bitmap, while component-specific tooltip matching remains authoritative on the server.
- Normal browsing uses a dynamic active-rank index to select any requested ordered page without scanning earlier variants; exhausted entries are compacted lazily. Search performs one allocation-bounded scan that counts matches and copies only the requested page.
- Storage Rings and other container-forbidden items cannot be inserted, preventing recursive storage.
- The automation adapter is stateless, resolves world data only on the logical server thread, rejects off-thread mutation conservatively, supports simulation without side effects, and never embeds vault contents in capability instances.
- Ownership and access mode live in the authoritative vault data file rather than individual ring copies. Automation is explicitly authorized by physical possession of a linked ring.

## Administration

Commands operate on a Storage Ring held in either hand:

- `/dimensionalvault info` shows UUID, counts, owner, access mode, and data format.
- `/dimensionalvault copy` creates a Child Ring linked to the held Master Ring and forces public access.
- `/dimensionalvault audit` verifies count and index invariants without changing contents.
- `/dimensionalvault access private|public` changes sharing mode for the owner or an operator.
- `/dimensionalvault transfer <player>` transfers ownership and resets the vault to private.
- `/dimensionalvault migrate export` writes an atomic, portable snapshot of the held Master Ring's vault.
- `/dimensionalvault migrate import <storage_id>` imports that snapshot into an uninitialized held ring in another world.

Migration packages are stored under `dimensionalvault-transfers` in the game/server directory. Exporting is non-destructive. Importing strictly validates every item, refuses to overwrite an existing UUID, requires the source owner or an operator, assigns ownership to the importing player, and resets the vault to private. A crash-safe retry can reattach an unchanged vault that reached disk before its ring was saved. The source and target must use the same Minecraft version and mod set; copy the package directory manually when moving between separate game or server instances.

## Development

Requires Java 21.

```powershell
.\gradlew.bat build
```

`check` runs deterministic storage-core invariants without requiring a graphical client.

`runGameTestServer` exercises real world saved data, compressed atomic disk round trips, crash-safe legacy migration, access control, search, and the registered NeoForge item capability. `storageBenchmark` runs a repeatable 100,000-variant in-memory workload and reports timings without enforcing machine-dependent thresholds.

The project is under active development. A full stop/restart disk-persistence test, interactive client GUI verification, additional profiling, long-duration soak tests, and cross-mod automation compatibility testing are planned before the first production release.
