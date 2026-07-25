# Dimensional Vault

English | [简体中文](README_zh_CN.md)

Project home: https://github.com/Vermenia/Dimensional-Vault

Dimensional Vault is a high-capacity storage mod for Minecraft 1.21.1 on NeoForge. It provides a portable Storage Ring while keeping the actual inventory in world saved data instead of embedding it in the item stack.

## Requirements

- Minecraft 1.21.1
- NeoForge 21.1.241 or a compatible 21.1.x version
- Java 21

The mod must be installed on both the client and server.

## Installation

1. Install NeoForge for Minecraft 1.21.1.
2. Download `dimensionalvault-1.0.0.jar`.
3. Place the JAR in the `mods` directory on both client and server.
4. Start the game.

## Recipe

The Storage Ring uses this shaped recipe:

```text
Obsidian     Nether Star   Obsidian
Nether Star  Eye of Ender  Nether Star
Obsidian     Nether Star   Obsidian
```

A new ring receives its vault UUID only when it is used for the first time. It then becomes that vault's Master Ring, and the first user becomes the owner.

## Basic controls

- Use: open the five-row storage browser with 45 entries per page.
- Sneak + use: deposit all eligible items from the player's main inventory.
- Left-click a stored entry: withdraw up to one full stack.
- Right-click a stored entry: withdraw one item.
- Shift-click an item in the player inventory: deposit it directly.
- Search box: filter by item display name, item identifier, or tooltip description.
- Tooltip descriptions are indexed gradually on the client to avoid a long first-search pause in large mod packs.

Storage Rings and other items that are forbidden inside container items cannot be inserted, preventing recursive storage.

## Master Rings, Child Rings, and sharing

All rings linked to one vault share its vault UUID, but every individual ring also has a role.

### Master Ring

- A newly initialized ring is a Master Ring.
- It can manage private/public access.
- The owner can use it to create Child Rings.
- It can transfer vault ownership.
- Rings from older versions without a role field default to Master Rings for compatibility.

### Child Ring

- It is linked to the same vault UUID as its Master Ring.
- It works only while the vault is public.
- It can deposit, search, and withdraw normally.
- It cannot create further copies.
- It cannot change access or transfer ownership.
- Even the owner must obey the public-only restriction when using a Child Ring.

### Creating a Child Ring

The owner holds an initialized Master Ring and runs:

```text
/dimensionalvault copy
```

This creates one Child Ring linked to the same UUID and immediately forces the vault to public access. If the inventory is full, the Child Ring is dropped near the player.

The Master Ring can later set the vault private again. This revokes every Child Ring at once without requiring the owner to recover each physical copy.

## Private and public access

### Private

- The owner can access the vault with its Master Ring.
- Other players cannot use a linked Master Ring to enter someone else's private vault.
- No Child Ring can access the vault, including one held by the owner.
- Server operators with permission level 2 retain recovery and management access.

### Public

- Any player holding a linked Master or Child Ring can deposit and withdraw.
- Only the owner with a Master Ring, or an operator with a Master Ring, can manage access.
- A player without a linked ring cannot open the vault merely by knowing its UUID.

The access button is enabled only when the menu was opened through a Master Ring. Opening with a Child Ring never grants management controls, even if a Master Ring is also present elsewhere in the inventory.

## Commands

These commands require the relevant Storage Ring in either hand:

```text
/dimensionalvault info
```

Shows the vault UUID, total items, variant count, owner, access mode, and data format.

```text
/dimensionalvault copy
```

Creates a Child Ring from the held Master Ring and forces public access. It requires the owner or an operator to hold the Master Ring.

```text
/dimensionalvault access private
/dimensionalvault access public
```

Changes access mode. Child Rings cannot run these operations.

```text
/dimensionalvault transfer <player>
```

Transfers ownership and resets the vault to private. Child Rings cannot transfer ownership.

```text
/dimensionalvault audit
```

Checks item counts and internal indexes without changing stored contents.

```text
/dimensionalvault migrate export
```

Exports the held Master Ring's complete vault to a portable migration package. Only the owner or an operator can export it, and the source vault is not deleted.

```text
/dimensionalvault migrate import <storage_id>
```

Imports a package into the uninitialized Storage Ring held in either hand. The importing player must be the source owner (matched by player UUID), unless they are an operator. The imported vault becomes private and the importing player becomes its owner.

## Moving a vault to another world

1. In the source world, hold the initialized Master Ring and run `/dimensionalvault migrate export`.
2. Note the UUID printed by the command, then close the source world or stop its server.
3. When the target uses another game/server instance, copy the generated file from the source instance's `dimensionalvault-transfers` directory into the same directory in the target instance.
4. Use the same Minecraft version and mod set in the target world.
5. Craft a new Storage Ring but do not use it. Hold it and run `/dimensionalvault migrate import <storage_id>`.
6. Run `/dimensionalvault info` and `/dimensionalvault audit`, then open the ring and verify its contents.

Export creates a snapshot and deliberately leaves the source untouched. Import validates every stored item and its count before writing anything. It never overwrites a dedicated or legacy vault with the same UUID. A failed import leaves the held ring uninitialized; a successful import preserves the vault UUID, changes its owner to the importing player, and resets access to private.

If the player's UUID changed because the server switched between online and offline mode, an operator must perform the import.

Migration packages are compressed NBT files named `vault-<storage_id>.dat`. Keep a backup until the target vault has been checked. Packages are reusable for recovery or import into a different world. If a crash occurs after the vault reaches disk but before the ring is saved, rerun the same import with an uninitialized ring: it reattaches only when the target owner, private access, every item, count, component, and insertion order still match the package exactly. Any differing vault with the same UUID is rejected without being overwritten.

## Capacity and variants

- The theoretical total capacity of each vault is `9,223,372,036,854,775,807` items.
- The theoretical distinct-variant limit is `2,147,483,647`.
- Different names, enchantments, durability, potion effects, or other data components create separate variants.
- Normal browsing uses an active-rank index, so opening a deep page does not scan every earlier variant.

These are limits of the underlying data types. Practical variant capacity depends on server memory, disk space, and hardware performance; it does not imply that a server can load billions of distinct variants.

## Automation

The NeoForge item capability exposes one virtual slot:

- Insertion accepts every eligible item.
- Extraction returns the oldest stored variant that still has items.
- Simulated operations do not mutate the vault.
- Master Rings support automation in both private and public modes.
- Child Rings support automation only while the vault is public.

Automation calls must run on the logical server thread. Unsafe off-thread mutations are rejected.

## Saved data and backups

- A ring stores only its vault UUID, role, and tooltip statistics.
- Actual contents live in overworld `SavedData`, allowing access from every dimension.
- Every UUID uses an independent data file, so saving one vault does not serialize all vaults.
- Rings with the same UUID always access the same contents.

Back up the complete world directory. Copying only the ring's item data does not copy the vault contents.

## Frequently asked questions

### Do two newly crafted rings share a vault?

No. Each receives a separate UUID on first use. Use `/dimensionalvault copy` with a Master Ring to create an officially linked Child Ring.

### Why did a Child Ring stop working?

Check whether the Master Ring changed the vault to private. Child Rings work only with public vaults.

### Why can a Child Ring not manage access?

This is intentional. A Child Ring is an access key; the Master Ring is the management key.

### How do I see the UUID?

Hold the ring and run `/dimensionalvault info`.

### What if the Master Ring is lost?

The normal survival workflow cannot promote a Child Ring back into a Master Ring. A server administrator must restore a backup or use administrative item-data tools. Keep the Master Ring safe.

## Building from source

```powershell
git clone https://github.com/Vermenia/Dimensional-Vault.git
cd Dimensional-Vault
.\gradlew.bat build
```

Build artifacts are written to `build/libs`.

Report issues at https://github.com/Vermenia/Dimensional-Vault/issues.
