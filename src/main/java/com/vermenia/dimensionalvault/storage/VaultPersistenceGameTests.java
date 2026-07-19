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
import net.minecraft.network.chat.Component;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.DimensionDataStorage;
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
