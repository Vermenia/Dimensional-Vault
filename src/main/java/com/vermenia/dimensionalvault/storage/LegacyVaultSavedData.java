package com.vermenia.dimensionalvault.storage;

import com.vermenia.dimensionalvault.DimensionalVault;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

final class LegacyVaultSavedData extends SavedData {
    private static final Factory<LegacyVaultSavedData> FACTORY =
            new Factory<>(LegacyVaultSavedData::new, LegacyVaultSavedData::load);

    private final Map<UUID, StorageVault> vaults = new HashMap<>();

    static LegacyVaultSavedData get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(FACTORY, VaultDataFormat.LEGACY_FILE_NAME);
    }

    StorageVault find(UUID storageId) {
        return vaults.get(storageId);
    }

    boolean remove(UUID storageId) {
        StorageVault vault = vaults.remove(storageId);
        if (vault != null) {
            setDirty();
        }
        return vault != null;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag vaultList = new ListTag();
        vaults.forEach((storageId, vault) -> {
            CompoundTag vaultTag = new CompoundTag();
            vaultTag.putUUID("id", storageId);
            vaultTag.put("entries", VaultNbt.writeEntries(vault, registries));
            vaultList.add(vaultTag);
        });
        tag.put("vaults", vaultList);
        return tag;
    }

    static LegacyVaultSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        LegacyVaultSavedData data = new LegacyVaultSavedData();
        ListTag vaultList = tag.getList("vaults", Tag.TAG_COMPOUND);
        for (int index = 0; index < vaultList.size(); index++) {
            try {
                CompoundTag vaultTag = vaultList.getCompound(index);
                if (!vaultTag.hasUUID("id")) {
                    DimensionalVault.LOGGER.warn("Skipping legacy vault {} without a valid UUID", index);
                    continue;
                }
                UUID storageId = vaultTag.getUUID("id");
                StorageVault loaded = VaultNbt.readEntries(
                        VaultNbt.getEntryList(vaultTag),
                        registries,
                        "legacy vault " + storageId
                );
                StorageVault existing = data.vaults.putIfAbsent(storageId, loaded);
                if (existing != null) {
                    loaded.forEachEntry(existing::insert);
                }
            } catch (RuntimeException exception) {
                DimensionalVault.LOGGER.error("Failed to load legacy vault {}; skipping it", index, exception);
            }
        }
        return data;
    }
}
