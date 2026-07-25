package com.vermenia.dimensionalvault.storage;

import com.vermenia.dimensionalvault.DimensionalVault;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;

public final class VaultSavedData extends SavedData {
    static final Factory<VaultSavedData> FACTORY = new Factory<>(VaultSavedData::new, VaultSavedData::load);

    private final StorageVault vault;
    private boolean migrationChecked;
    private boolean legacyCleanupPending;
    private VaultAccess access;

    private VaultSavedData() {
        this(new StorageVault(), false, false, VaultAccess.unowned());
    }

    private VaultSavedData(
            StorageVault vault,
            boolean migrationChecked,
            boolean legacyCleanupPending,
            VaultAccess access
    ) {
        this.vault = vault;
        this.migrationChecked = migrationChecked;
        this.legacyCleanupPending = legacyCleanupPending;
        this.access = access;
    }

    public static VaultSavedData get(ServerLevel level, UUID storageId) {
        ServerLevel overworld = level.getServer().overworld();
        DimensionDataStorage storage = overworld.getDataStorage();
        VaultSavedData data = storage.computeIfAbsent(FACTORY, VaultDataFormat.dedicatedFileName(storageId));
        if (!data.migrationChecked) {
            StorageVault legacyVault = LegacyVaultSavedData.get(overworld).find(storageId);
            if (legacyVault != null) {
                legacyVault.forEachEntry(data.vault::insert);
                DimensionalVault.LOGGER.info("Migrated dimensional vault {} to its dedicated data file", storageId);
            }
            data.migrationChecked = true;
            data.setDirty();
        } else if (data.legacyCleanupPending) {
            if (LegacyVaultSavedData.get(overworld).remove(storageId)) {
                DimensionalVault.LOGGER.info("Cleaned durable legacy backup for dimensional vault {}", storageId);
            }
            data.legacyCleanupPending = false;
        }
        return data;
    }

    public StorageVault vault() {
        return vault;
    }

    public VaultAccess access() {
        return access;
    }

    public void claimIfUnowned(UUID playerId) {
        VaultAccess claimed = access.claim(playerId);
        if (!claimed.equals(access)) {
            access = claimed;
            setDirty();
        }
    }

    public boolean canAccess(UUID playerId, boolean administrator) {
        return administrator || access.canAccess(playerId);
    }

    public boolean canManage(UUID playerId, boolean administrator) {
        return administrator || access.canManage(playerId);
    }

    public boolean toggleAccessMode(UUID playerId, boolean administrator) {
        if (!canManage(playerId, administrator)) {
            return false;
        }
        access = access.withMode(access.mode().toggled());
        setDirty();
        return true;
    }

    public boolean setAccessMode(UUID playerId, boolean administrator, VaultAccess.AccessMode mode) {
        if (!canManage(playerId, administrator)) {
            return false;
        }
        if (access.mode() != mode) {
            access = access.withMode(mode);
            setDirty();
        }
        return true;
    }

    public boolean transferOwnership(UUID playerId, boolean administrator, UUID newOwnerId) {
        if (!canManage(playerId, administrator)) {
            return false;
        }
        access = access.transferTo(newOwnerId);
        setDirty();
        return true;
    }

    public long insert(ItemStack stack) {
        long inserted = vault.insert(stack);
        if (inserted > 0L) {
            setDirty();
        }
        return inserted;
    }

    public ItemStack extract(ItemStack prototype, long requestedAmount) {
        ItemStack extracted = vault.extract(prototype, requestedAmount);
        if (!extracted.isEmpty()) {
            setDirty();
        }
        return extracted;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("version", VaultDataFormat.CURRENT_VERSION);
        tag.putBoolean("migration_checked", migrationChecked);
        if (access.ownerId() != null) {
            tag.putUUID("owner", access.ownerId());
        }
        tag.putByte("access_mode", (byte) access.mode().id());
        tag.put("entries", VaultNbt.writeEntries(vault, registries));
        return tag;
    }

    static VaultSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        int version = tag.getInt("version");
        if (version > VaultDataFormat.CURRENT_VERSION) {
            DimensionalVault.LOGGER.warn(
                    "Loading dimensional vault data version {} with reader version {}; unknown fields may be ignored",
                    version,
                    VaultDataFormat.CURRENT_VERSION
            );
        }
        StorageVault vault = VaultNbt.readEntries(VaultNbt.getEntryList(tag), registries, "dedicated vault file");
        boolean migrationChecked = !tag.contains("migration_checked") || tag.getBoolean("migration_checked");
        UUID ownerId = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
        VaultAccess.AccessMode accessMode = VaultAccess.AccessMode.fromId(tag.getByte("access_mode"));
        return new VaultSavedData(
                vault,
                migrationChecked,
                migrationChecked,
                new VaultAccess(ownerId, accessMode)
        );
    }

    static VaultSavedData loadTransferred(
            CompoundTag tag,
            HolderLookup.Provider registries,
            UUID newOwnerId
    ) {
        return new VaultSavedData(
                VaultNbt.readEntriesStrict(
                        VaultNbt.getEntryList(tag),
                        registries,
                        "vault transfer package"
                ),
                true,
                false,
                new VaultAccess(newOwnerId, VaultAccess.AccessMode.PRIVATE)
        );
    }
}
