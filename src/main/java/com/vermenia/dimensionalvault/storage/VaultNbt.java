package com.vermenia.dimensionalvault.storage;

import com.vermenia.dimensionalvault.DimensionalVault;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

final class VaultNbt {
    private VaultNbt() {
    }

    static ListTag writeEntries(StorageVault vault, HolderLookup.Provider registries) {
        ListTag entries = new ListTag();
        vault.forEachEntry((prototype, amount) -> {
            CompoundTag entryTag = new CompoundTag();
            entryTag.put("stack", prototype.save(registries));
            entryTag.putLong("amount", amount);
            entries.add(entryTag);
        });
        return entries;
    }

    static StorageVault readEntries(ListTag entries, HolderLookup.Provider registries, String sourceName) {
        StorageVault vault = new StorageVault();
        for (int index = 0; index < entries.size(); index++) {
            try {
                CompoundTag entryTag = entries.getCompound(index);
                long amount = entryTag.getLong("amount");
                ItemStack prototype = ItemStack.parseOptional(registries, entryTag.getCompound("stack"));
                if (amount <= 0L || prototype.isEmpty()) {
                    DimensionalVault.LOGGER.warn("Skipping invalid vault entry {} in {}", index, sourceName);
                    continue;
                }
                long inserted = vault.insert(prototype, amount);
                if (inserted != amount) {
                    DimensionalVault.LOGGER.warn(
                            "Vault {} reached its total capacity while loading entry {}; discarded {} items",
                            sourceName,
                            index,
                            amount - inserted
                    );
                }
            } catch (RuntimeException exception) {
                DimensionalVault.LOGGER.error("Failed to load vault entry {} from {}; skipping it", index, sourceName, exception);
            }
        }
        return vault;
    }

    static StorageVault readEntriesStrict(
            ListTag entries,
            HolderLookup.Provider registries,
            String sourceName
    ) {
        StorageVault vault = new StorageVault();
        for (int index = 0; index < entries.size(); index++) {
            CompoundTag entryTag = entries.getCompound(index);
            if (!entryTag.contains("stack", Tag.TAG_COMPOUND)
                    || !entryTag.contains("amount", Tag.TAG_LONG)) {
                throw new IllegalArgumentException("Invalid entry " + index + " in " + sourceName);
            }
            long amount = entryTag.getLong("amount");
            ItemStack prototype = ItemStack.parseOptional(registries, entryTag.getCompound("stack"));
            if (amount <= 0L || prototype.isEmpty()) {
                throw new IllegalArgumentException("Invalid entry " + index + " in " + sourceName);
            }
            int previousVariantCount = vault.stats().typeCount();
            long inserted = vault.insert(prototype, amount);
            if (inserted != amount) {
                throw new IllegalArgumentException("Vault capacity exceeded in " + sourceName);
            }
            if (vault.stats().typeCount() != previousVariantCount + 1) {
                throw new IllegalArgumentException("Duplicate entry " + index + " in " + sourceName);
            }
        }
        return vault;
    }

    static ListTag getEntryList(CompoundTag tag) {
        return tag.getList("entries", Tag.TAG_COMPOUND);
    }
}
