package com.vermenia.dimensionalvault.storage;

import com.vermenia.dimensionalvault.DimensionalVault;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.IOUtilities;

/** Creates portable, compressed snapshots that can be imported by another world. */
public final class VaultTransferManager {
    private static final String DIRECTORY_NAME = "dimensionalvault-transfers";
    private static final String FILE_PREFIX = "vault-";
    private static final String FILE_SUFFIX = ".dat";
    private static final String TRANSFER_TYPE = "dimensionalvault:vault_transfer";
    private static final int TRANSFER_VERSION = 1;
    private static final long MAX_UNCOMPRESSED_BYTES = 512L * 1024L * 1024L;
    private static final long MAX_COMPRESSED_BYTES = MAX_UNCOMPRESSED_BYTES + 1024L * 1024L;

    private VaultTransferManager() {
    }

    public static ExportedPackage exportVault(
            ServerLevel level,
            UUID storageId,
            VaultSavedData savedData
    ) throws IOException {
        return writePackage(
                transferDirectory(level.getServer()),
                storageId,
                savedData,
                level.registryAccess()
        );
    }

    public static ImportResult importVault(
            ServerLevel level,
            UUID storageId,
            UUID newOwnerId,
            boolean administrator
    ) throws IOException {
        return importVault(level, transferDirectory(level.getServer()), storageId, newOwnerId, administrator);
    }

    static ImportResult importVault(
            ServerLevel level,
            Path directory,
            UUID storageId,
            UUID newOwnerId,
            boolean administrator
    ) throws IOException {
        MinecraftServer server = level.getServer();
        ImportResult readResult = readPackage(
                directory,
                storageId,
                newOwnerId,
                level.registryAccess(),
                administrator
        );
        if (!readResult.success()) {
            return readResult;
        }

        ServerLevel overworld = server.overworld();
        DimensionDataStorage storage = overworld.getDataStorage();
        String dataFileName = VaultDataFormat.dedicatedFileName(storageId);
        Path dataFile = server.getWorldPath(LevelResource.ROOT)
                .resolve("data")
                .resolve(dataFileName + ".dat");
        boolean dedicatedFileExists = Files.exists(dataFile);
        VaultSavedData existing = storage.get(VaultSavedData.FACTORY, dataFileName);
        StorageVault legacyVault = LegacyVaultSavedData.get(overworld).find(storageId);
        if (dedicatedFileExists || existing != null || legacyVault != null) {
            VaultSavedData imported = Objects.requireNonNull(readResult.savedData());
            if (legacyVault == null && existing != null && canResumeImport(existing, imported, newOwnerId)) {
                return new ImportResult(
                        ImportStatus.RECOVERED,
                        existing,
                        existing.vault().stats(),
                        readResult.formatVersion(),
                        readResult.sourceOwnerId()
                );
            }
            return ImportResult.failure(ImportStatus.CONFLICT, readResult.formatVersion());
        }

        VaultSavedData imported = Objects.requireNonNull(readResult.savedData());
        Files.createDirectories(dataFile.getParent());
        CompoundTag diskRoot = new CompoundTag();
        diskRoot.put("data", imported.save(new CompoundTag(), level.registryAccess()));
        NbtUtils.addCurrentDataVersion(diskRoot);
        IOUtilities.writeNbtCompressed(diskRoot, dataFile);

        storage.set(dataFileName, imported);
        imported.setDirty(false);
        return readResult;
    }

    public static String relativePackagePath(UUID storageId) {
        return DIRECTORY_NAME + "/" + packageFileName(storageId);
    }

    static ExportedPackage writePackage(
            Path directory,
            UUID storageId,
            VaultSavedData savedData,
            HolderLookup.Provider registries
    ) throws IOException {
        StorageVault.IntegrityReport integrity = savedData.vault().verifyIntegrity();
        if (!integrity.valid()) {
            throw new IllegalStateException("Cannot export an invalid vault: " + integrity.problem());
        }

        Files.createDirectories(directory);
        StorageVault.Stats stats = savedData.vault().stats();
        CompoundTag root = new CompoundTag();
        root.putString("type", TRANSFER_TYPE);
        root.putInt("transfer_version", TRANSFER_VERSION);
        root.putUUID("storage_id", storageId);
        root.putLong("item_count", stats.itemCount());
        root.putInt("type_count", stats.typeCount());
        root.put("vault", savedData.save(new CompoundTag(), registries));
        NbtUtils.addCurrentDataVersion(root);
        if (root.sizeInBytes() > MAX_UNCOMPRESSED_BYTES) {
            throw new IOException("Vault transfer package exceeds the 512 MiB safety limit");
        }

        Path destination = directory.resolve(packageFileName(storageId));
        IOUtilities.writeNbtCompressed(root, destination);
        return new ExportedPackage(storageId, stats, relativePackagePath(storageId));
    }

    static ImportResult readPackage(
            Path directory,
            UUID expectedStorageId,
            UUID newOwnerId,
            HolderLookup.Provider registries
    ) throws IOException {
        return readPackage(directory, expectedStorageId, newOwnerId, registries, true);
    }

    private static ImportResult readPackage(
            Path directory,
            UUID expectedStorageId,
            UUID newOwnerId,
            HolderLookup.Provider registries,
            boolean administrator
    ) throws IOException {
        Path source = directory.resolve(packageFileName(expectedStorageId));
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            return ImportResult.failure(ImportStatus.NOT_FOUND, 0);
        }
        if (Files.size(source) > MAX_COMPRESSED_BYTES) {
            return ImportResult.failure(ImportStatus.INVALID, 0);
        }

        CompoundTag root;
        try {
            root = NbtIo.readCompressed(source, NbtAccounter.create(MAX_UNCOMPRESSED_BYTES));
        } catch (RuntimeException exception) {
            DimensionalVault.LOGGER.error("Failed to read vault transfer package {}", source, exception);
            return ImportResult.failure(ImportStatus.INVALID, 0);
        }
        int transferVersion = root.getInt("transfer_version");
        if (!TRANSFER_TYPE.equals(root.getString("type"))
                || transferVersion <= 0
                || !root.hasUUID("storage_id")
                || !expectedStorageId.equals(root.getUUID("storage_id"))
                || !root.contains("vault", Tag.TAG_COMPOUND)
                || !root.contains("item_count", Tag.TAG_LONG)
                || !root.contains("type_count", Tag.TAG_INT)) {
            return ImportResult.failure(ImportStatus.INVALID, transferVersion);
        }
        if (transferVersion > TRANSFER_VERSION) {
            return ImportResult.failure(ImportStatus.UNSUPPORTED_VERSION, transferVersion);
        }
        int currentDataVersion = SharedConstants.getCurrentVersion().getDataVersion().getVersion();
        if (NbtUtils.getDataVersion(root, -1) != currentDataVersion) {
            return ImportResult.failure(ImportStatus.UNSUPPORTED_VERSION, transferVersion);
        }

        CompoundTag vaultTag = root.getCompound("vault");
        int vaultVersion = vaultTag.getInt("version");
        if (vaultVersion <= 0 || vaultVersion > VaultDataFormat.CURRENT_VERSION) {
            return ImportResult.failure(ImportStatus.UNSUPPORTED_VERSION, transferVersion);
        }
        Tag entriesTag = vaultTag.get("entries");
        if (!(entriesTag instanceof ListTag entries)
                || (!entries.isEmpty() && entries.getElementType() != Tag.TAG_COMPOUND)) {
            return ImportResult.failure(ImportStatus.INVALID, transferVersion);
        }
        if (!vaultTag.hasUUID("owner")) {
            return ImportResult.failure(ImportStatus.INVALID, transferVersion);
        }
        UUID sourceOwnerId = vaultTag.getUUID("owner");
        if (!administrator && !newOwnerId.equals(sourceOwnerId)) {
            return ImportResult.failure(ImportStatus.OWNER_MISMATCH, transferVersion);
        }

        long expectedItemCount = root.getLong("item_count");
        int expectedTypeCount = root.getInt("type_count");
        if (expectedItemCount < 0L || expectedTypeCount < 0) {
            return ImportResult.failure(ImportStatus.INVALID, transferVersion);
        }

        VaultSavedData imported;
        try {
            imported = VaultSavedData.loadTransferred(vaultTag, registries, newOwnerId);
        } catch (RuntimeException exception) {
            DimensionalVault.LOGGER.error("Failed to decode vault transfer package {}", source, exception);
            return ImportResult.failure(ImportStatus.INVALID, transferVersion);
        }
        StorageVault.Stats actualStats = imported.vault().stats();
        StorageVault.IntegrityReport integrity = imported.vault().verifyIntegrity();
        if (!integrity.valid()
                || actualStats.itemCount() != expectedItemCount
                || actualStats.typeCount() != expectedTypeCount) {
            return ImportResult.failure(ImportStatus.INCOMPATIBLE_CONTENT, transferVersion);
        }
        return new ImportResult(
                ImportStatus.SUCCESS,
                imported,
                actualStats,
                transferVersion,
                sourceOwnerId
        );
    }

    static String packageFileName(UUID storageId) {
        return FILE_PREFIX + storageId + FILE_SUFFIX;
    }

    private static Path transferDirectory(MinecraftServer server) {
        return server.getServerDirectory().resolve(DIRECTORY_NAME);
    }

    private static boolean canResumeImport(
            VaultSavedData existing,
            VaultSavedData imported,
            UUID importingPlayerId
    ) {
        return importingPlayerId.equals(existing.access().ownerId())
                && existing.access().mode() == VaultAccess.AccessMode.PRIVATE
                && existing.vault().verifyIntegrity().valid()
                && sameContents(existing.vault(), imported.vault());
    }

    private static boolean sameContents(StorageVault first, StorageVault second) {
        if (!first.stats().equals(second.stats())) {
            return false;
        }
        List<StorageVault.StoredEntry> firstEntries = first.snapshot();
        List<StorageVault.StoredEntry> secondEntries = second.snapshot();
        if (firstEntries.size() != secondEntries.size()) {
            return false;
        }
        for (int index = 0; index < firstEntries.size(); index++) {
            StorageVault.StoredEntry firstEntry = firstEntries.get(index);
            StorageVault.StoredEntry secondEntry = secondEntries.get(index);
            if (firstEntry.amount() != secondEntry.amount()
                    || !ItemStack.isSameItemSameComponents(firstEntry.prototype(), secondEntry.prototype())) {
                return false;
            }
        }
        return true;
    }

    public enum ImportStatus {
        SUCCESS,
        RECOVERED,
        NOT_FOUND,
        INVALID,
        UNSUPPORTED_VERSION,
        INCOMPATIBLE_CONTENT,
        CONFLICT,
        OWNER_MISMATCH
    }

    public record ExportedPackage(UUID storageId, StorageVault.Stats stats, String relativePath) {
    }

    public record ImportResult(
            ImportStatus status,
            VaultSavedData savedData,
            StorageVault.Stats stats,
            int formatVersion,
            UUID sourceOwnerId
    ) {
        static ImportResult failure(ImportStatus status, int formatVersion) {
            return new ImportResult(status, null, null, formatVersion, null);
        }

        public boolean success() {
            return status == ImportStatus.SUCCESS || status == ImportStatus.RECOVERED;
        }
    }
}
