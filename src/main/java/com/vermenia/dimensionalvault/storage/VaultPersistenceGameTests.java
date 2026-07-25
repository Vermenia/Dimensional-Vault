package com.vermenia.dimensionalvault.storage;

import com.vermenia.dimensionalvault.DimensionalVault;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.IOUtilities;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(DimensionalVault.MODID)
@PrefixGameTestTemplate(false)
public final class VaultPersistenceGameTests {
    private VaultPersistenceGameTests() {
    }

    public static void register(RegisterGameTestsEvent event) {
        event.register(VaultPersistenceGameTests.class);
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void dedicatedDataRoundTripsContentsAndAccess(GameTestHelper helper) {
        UUID storageId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        VaultSavedData original = VaultSavedData.get(helper.getLevel(), storageId);
        original.claimIfUnowned(ownerId);
        original.setAccessMode(ownerId, false, VaultAccess.AccessMode.PUBLIC);

        ItemStack namedDiamond = new ItemStack(Items.DIAMOND, 1);
        namedDiamond.set(DataComponents.CUSTOM_NAME, Component.literal("Persistent Gem"));
        original.insert(new ItemStack(Items.STONE, 64));
        original.insert(namedDiamond);

        CompoundTag serialized = original.save(new CompoundTag(), helper.getLevel().registryAccess());
        VaultSavedData restored = VaultSavedData.load(serialized, helper.getLevel().registryAccess());

        helper.assertValueEqual(restored.vault().stats().itemCount(), 65L, "round-trip item count");
        helper.assertValueEqual(restored.vault().stats().typeCount(), 2, "round-trip variant count");
        helper.assertTrue(restored.access().ownerId().equals(ownerId), "round-trip owner");
        helper.assertTrue(restored.access().mode() == VaultAccess.AccessMode.PUBLIC, "round-trip access mode");
        StorageVault.SearchPage search = restored.vault().search(0, 45, "persistent gem");
        helper.assertValueEqual(search.matchCount(), 1, "round-trip component variant");
        helper.assertTrue(serialized.getBoolean("migration_checked"), "migration marker must persist");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void legacyDataMigratesExactlyOnce(GameTestHelper helper) {
        UUID storageId = UUID.randomUUID();
        StorageVault legacyVault = new StorageVault();
        legacyVault.insert(new ItemStack(Items.IRON_INGOT, 48));

        CompoundTag legacyVaultTag = new CompoundTag();
        legacyVaultTag.putUUID("id", storageId);
        legacyVaultTag.put("entries", VaultNbt.writeEntries(legacyVault, helper.getLevel().registryAccess()));
        ListTag vaults = new ListTag();
        vaults.add(legacyVaultTag);
        CompoundTag legacyRoot = new CompoundTag();
        legacyRoot.put("vaults", vaults);

        DimensionDataStorage storage = helper.getLevel().getServer().overworld().getDataStorage();
        LegacyVaultSavedData legacyData = LegacyVaultSavedData.load(legacyRoot, helper.getLevel().registryAccess());
        storage.set(VaultDataFormat.LEGACY_FILE_NAME, legacyData);

        VaultSavedData migrated = VaultSavedData.get(helper.getLevel(), storageId);
        helper.assertValueEqual(migrated.vault().stats().itemCount(), 48L, "migrated item count");
        helper.assertValueEqual(migrated.vault().stats().typeCount(), 1, "migrated variant count");
        helper.assertTrue(legacyData.find(storageId) != null, "legacy backup must remain until dedicated data is durable");

        VaultSavedData reopened = VaultSavedData.get(helper.getLevel(), storageId);
        helper.assertValueEqual(reopened.vault().stats().itemCount(), 48L, "reopening must not duplicate migration");
        CompoundTag serialized = reopened.save(new CompoundTag(), helper.getLevel().registryAccess());
        helper.assertTrue(serialized.getBoolean("migration_checked"), "migrated vault must persist its marker");

        VaultSavedData reloaded = VaultSavedData.load(serialized, helper.getLevel().registryAccess());
        storage.set(VaultDataFormat.dedicatedFileName(storageId), reloaded);
        VaultSavedData afterRestart = VaultSavedData.get(helper.getLevel(), storageId);
        helper.assertValueEqual(afterRestart.vault().stats().itemCount(), 48L, "post-restart item count");
        helper.assertTrue(legacyData.find(storageId) == null, "durable migration must clean its legacy backup");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void dedicatedDataSurvivesCompressedDiskReload(GameTestHelper helper) {
        Path dataDirectory;
        try {
            dataDirectory = Files.createTempDirectory("dimensionalvault-disk-test-");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }

        try {
            UUID storageId = UUID.randomUUID();
            UUID ownerId = UUID.randomUUID();
            String fileName = VaultDataFormat.dedicatedFileName(storageId);
            DimensionDataStorage writer = new DimensionDataStorage(
                    dataDirectory.toFile(),
                    DataFixers.getDataFixer(),
                    helper.getLevel().registryAccess()
            );
            VaultSavedData original = VaultSavedData.get(helper.getLevel(), storageId);
            original.claimIfUnowned(ownerId);
            ItemStack namedEmerald = new ItemStack(Items.EMERALD, 7);
            namedEmerald.set(DataComponents.CUSTOM_NAME, Component.literal("Disk Gem"));
            original.insert(new ItemStack(Items.DEEPSLATE, 96));
            original.insert(namedEmerald);
            writer.set(fileName, original);
            writer.save();
            IOUtilities.waitUntilIOWorkerComplete();

            Path dataFile = dataDirectory.resolve(fileName + ".dat");
            helper.assertTrue(Files.isRegularFile(dataFile), "dedicated data file must be written");
            helper.assertTrue(fileSize(dataFile) > 0L, "dedicated data file must not be empty");

            DimensionDataStorage reader = new DimensionDataStorage(
                    dataDirectory.toFile(),
                    DataFixers.getDataFixer(),
                    helper.getLevel().registryAccess()
            );
            VaultSavedData restored = reader.get(VaultSavedData.FACTORY, fileName);
            helper.assertTrue(restored != null, "dedicated data file must reload");
            helper.assertValueEqual(restored.vault().stats().itemCount(), 103L, "disk reload item count");
            helper.assertValueEqual(restored.vault().stats().typeCount(), 2, "disk reload variant count");
            helper.assertTrue(restored.access().ownerId().equals(ownerId), "disk reload owner");
            StorageVault.SearchPage search = restored.vault().search(0, 45, "disk gem");
            helper.assertValueEqual(search.matchCount(), 1, "disk reload component variant");
            helper.succeed();
        } finally {
            IOUtilities.waitUntilIOWorkerComplete();
            deleteRecursively(dataDirectory);
        }
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void portableTransferRoundTripsStrictlyAndResetsAccess(GameTestHelper helper) {
        Path transferDirectory;
        try {
            transferDirectory = Files.createTempDirectory("dimensionalvault-transfer-test-");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }

        try {
            UUID storageId = UUID.randomUUID();
            UUID sourceOwnerId = UUID.randomUUID();
            UUID targetOwnerId = UUID.randomUUID();
            VaultSavedData original = VaultSavedData.get(helper.getLevel(), storageId);
            original.claimIfUnowned(sourceOwnerId);
            original.setAccessMode(sourceOwnerId, false, VaultAccess.AccessMode.PUBLIC);

            long largeAmount = (long) Integer.MAX_VALUE + 37L;
            ItemStack namedDiamond = new ItemStack(Items.DIAMOND);
            namedDiamond.set(DataComponents.CUSTOM_NAME, Component.literal("Portable Gem"));
            original.vault().insert(namedDiamond, largeAmount);
            original.insert(new ItemStack(Items.OBSIDIAN, 13));

            VaultTransferManager.ExportedPackage exported = VaultTransferManager.writePackage(
                    transferDirectory,
                    storageId,
                    original,
                    helper.getLevel().registryAccess()
            );
            Path packageFile = transferDirectory.resolve(VaultTransferManager.packageFileName(storageId));
            helper.assertTrue(Files.isRegularFile(packageFile), "transfer package must be written");
            helper.assertTrue(fileSize(packageFile) > 0L, "transfer package must not be empty");
            helper.assertValueEqual(exported.stats().itemCount(), largeAmount + 13L, "exported item count");

            VaultTransferManager.ImportResult imported = VaultTransferManager.readPackage(
                    transferDirectory,
                    storageId,
                    targetOwnerId,
                    helper.getLevel().registryAccess()
            );
            helper.assertTrue(imported.success(), "valid transfer package must import");
            helper.assertValueEqual(imported.stats().itemCount(), largeAmount + 13L, "imported item count");
            helper.assertValueEqual(imported.stats().typeCount(), 2, "imported variant count");
            helper.assertTrue(imported.savedData().access().ownerId().equals(targetOwnerId), "import must rebind owner");
            helper.assertTrue(
                    imported.savedData().access().mode() == VaultAccess.AccessMode.PRIVATE,
                    "import must reset access to private"
            );
            StorageVault.SearchPage search = imported.savedData().vault().search(0, 45, "portable gem");
            helper.assertValueEqual(search.matchCount(), 1, "import must retain item components");
            helper.assertTrue(original.access().ownerId().equals(sourceOwnerId), "export must not change source owner");
            helper.assertTrue(
                    original.access().mode() == VaultAccess.AccessMode.PUBLIC,
                    "export must not change source access"
            );
            helper.succeed();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        } finally {
            deleteRecursively(transferDirectory);
        }
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void portableTransferRejectsTamperingAndFutureFormats(GameTestHelper helper) {
        Path transferDirectory;
        try {
            transferDirectory = Files.createTempDirectory("dimensionalvault-transfer-invalid-test-");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }

        try {
            UUID storageId = UUID.randomUUID();
            VaultSavedData original = VaultSavedData.get(helper.getLevel(), storageId);
            original.claimIfUnowned(UUID.randomUUID());
            original.insert(new ItemStack(Items.GOLD_INGOT, 21));
            VaultTransferManager.writePackage(
                    transferDirectory,
                    storageId,
                    original,
                    helper.getLevel().registryAccess()
            );

            Path packageFile = transferDirectory.resolve(VaultTransferManager.packageFileName(storageId));
            CompoundTag root = NbtIo.readCompressed(packageFile, NbtAccounter.create(16L * 1024L * 1024L));
            root.putLong("item_count", 22L);
            IOUtilities.writeNbtCompressed(root, packageFile);
            VaultTransferManager.ImportResult mismatched = VaultTransferManager.readPackage(
                    transferDirectory,
                    storageId,
                    UUID.randomUUID(),
                    helper.getLevel().registryAccess()
            );
            helper.assertTrue(
                    mismatched.status() == VaultTransferManager.ImportStatus.INCOMPATIBLE_CONTENT,
                    "count mismatch must reject the complete transfer"
            );

            root.putLong("item_count", 21L);
            root.putInt("transfer_version", Integer.MAX_VALUE);
            IOUtilities.writeNbtCompressed(root, packageFile);
            VaultTransferManager.ImportResult future = VaultTransferManager.readPackage(
                    transferDirectory,
                    storageId,
                    UUID.randomUUID(),
                    helper.getLevel().registryAccess()
            );
            helper.assertTrue(
                    future.status() == VaultTransferManager.ImportStatus.UNSUPPORTED_VERSION,
                    "future transfer format must be rejected"
            );

            root.putInt("transfer_version", 1);
            CompoundTag firstStack = root.getCompound("vault")
                    .getList("entries", Tag.TAG_COMPOUND)
                    .getCompound(0)
                    .getCompound("stack");
            firstStack.putString("id", "missing_mod:missing_item");
            IOUtilities.writeNbtCompressed(root, packageFile);
            VaultTransferManager.ImportResult missingItem = VaultTransferManager.readPackage(
                    transferDirectory,
                    storageId,
                    UUID.randomUUID(),
                    helper.getLevel().registryAccess()
            );
            helper.assertTrue(
                    missingItem.status() == VaultTransferManager.ImportStatus.INVALID,
                    "unknown item must reject the complete transfer"
            );
            helper.succeed();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        } finally {
            deleteRecursively(transferDirectory);
        }
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void portableTransferInstallsDurablyAndRejectsDuplicateImport(GameTestHelper helper) {
        Path transferDirectory;
        try {
            transferDirectory = Files.createTempDirectory("dimensionalvault-transfer-install-test-");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }

        Path installedDataFile = null;
        try {
            UUID sourceStorageId = UUID.randomUUID();
            UUID targetStorageId = UUID.randomUUID();
            UUID targetOwnerId = UUID.randomUUID();
            VaultSavedData sourceData = VaultSavedData.get(helper.getLevel(), sourceStorageId);
            sourceData.claimIfUnowned(targetOwnerId);
            sourceData.insert(new ItemStack(Items.NETHER_STAR, 9));
            VaultTransferManager.writePackage(
                    transferDirectory,
                    targetStorageId,
                    sourceData,
                    helper.getLevel().registryAccess()
            );

            VaultTransferManager.ImportResult denied = VaultTransferManager.importVault(
                    helper.getLevel(),
                    transferDirectory,
                    targetStorageId,
                    UUID.randomUUID(),
                    false
            );
            helper.assertTrue(
                    denied.status() == VaultTransferManager.ImportStatus.OWNER_MISMATCH,
                    "a different non-operator must not import the source owner's package"
            );

            VaultTransferManager.ImportResult imported = VaultTransferManager.importVault(
                    helper.getLevel(),
                    transferDirectory,
                    targetStorageId,
                    targetOwnerId,
                    false
            );
            helper.assertTrue(imported.success(), "validated transfer must install into an unused UUID");
            helper.assertTrue(
                    imported.savedData().access().ownerId().equals(targetOwnerId),
                    "installed transfer must belong to the importing player"
            );

            String dataFileName = VaultDataFormat.dedicatedFileName(targetStorageId);
            installedDataFile = helper.getLevel().getServer().getWorldPath(LevelResource.ROOT)
                    .resolve("data")
                    .resolve(dataFileName + ".dat");
            helper.assertTrue(Files.isRegularFile(installedDataFile), "import must reach disk before reporting success");

            DimensionDataStorage reader = new DimensionDataStorage(
                    installedDataFile.getParent().toFile(),
                    DataFixers.getDataFixer(),
                    helper.getLevel().registryAccess()
            );
            VaultSavedData reloaded = reader.get(VaultSavedData.FACTORY, dataFileName);
            helper.assertTrue(reloaded != null, "installed transfer must reload from its dedicated file");
            helper.assertValueEqual(reloaded.vault().stats().itemCount(), 9L, "reloaded transfer item count");
            helper.assertTrue(reloaded.access().ownerId().equals(targetOwnerId), "reloaded transfer owner");
            helper.assertTrue(
                    reloaded.access().mode() == VaultAccess.AccessMode.PRIVATE,
                    "reloaded transfer access mode"
            );

            VaultTransferManager.ImportResult recovered = VaultTransferManager.importVault(
                    helper.getLevel(),
                    transferDirectory,
                    targetStorageId,
                    targetOwnerId,
                    false
            );
            helper.assertTrue(
                    recovered.status() == VaultTransferManager.ImportStatus.RECOVERED,
                    "an unchanged durable import must allow a lost ring to reattach"
            );

            imported.savedData().vault().insert(new ItemStack(Items.COBBLESTONE, 1));
            VaultTransferManager.ImportResult changedConflict = VaultTransferManager.importVault(
                    helper.getLevel(),
                    transferDirectory,
                    targetStorageId,
                    targetOwnerId,
                    false
            );
            helper.assertTrue(
                    changedConflict.status() == VaultTransferManager.ImportStatus.CONFLICT,
                    "a changed vault with the same UUID must never be overwritten or reattached"
            );
            helper.succeed();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        } finally {
            if (installedDataFile != null) {
                try {
                    Files.deleteIfExists(installedDataFile);
                } catch (IOException exception) {
                    DimensionalVault.LOGGER.warn("Failed to clean imported GameTest data file {}", installedDataFile, exception);
                }
            }
            deleteRecursively(transferDirectory);
        }
    }

    private static long fileSize(Path path) {
        try {
            return Files.size(path);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static void deleteRecursively(Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException exception) {
            DimensionalVault.LOGGER.warn("Failed to clean GameTest data directory {}", root, exception);
        }
    }
}
