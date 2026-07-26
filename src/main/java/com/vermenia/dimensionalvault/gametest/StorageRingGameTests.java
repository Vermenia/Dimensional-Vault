package com.vermenia.dimensionalvault.gametest;

import com.vermenia.dimensionalvault.DimensionalVault;
import com.vermenia.dimensionalvault.menu.StorageRingMenu;
import com.vermenia.dimensionalvault.network.SearchQueryPayload;
import com.vermenia.dimensionalvault.registry.ModDataComponents;
import com.vermenia.dimensionalvault.registry.ModItems;
import com.vermenia.dimensionalvault.storage.RingData;
import com.vermenia.dimensionalvault.storage.StorageVault;
import com.vermenia.dimensionalvault.storage.StorageSearch;
import com.vermenia.dimensionalvault.storage.VaultAccess;
import com.vermenia.dimensionalvault.storage.VaultSavedData;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

@GameTestHolder(DimensionalVault.MODID)
@PrefixGameTestTemplate(false)
public final class StorageRingGameTests {
    private StorageRingGameTests() {
    }

    public static void register(RegisterGameTestsEvent event) {
        event.register(StorageRingGameTests.class);
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void savedDataPreservesVariantsAccessAndSearch(GameTestHelper helper) {
        UUID storageId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID guest = UUID.randomUUID();
        VaultSavedData savedData = VaultSavedData.get(helper.getLevel(), storageId);
        savedData.claimIfUnowned(owner);

        ItemStack namedDiamond = new ItemStack(Items.DIAMOND, 3);
        namedDiamond.set(DataComponents.CUSTOM_NAME, Component.literal("Test Gem"));
        namedDiamond.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("Forged beyond the stars"))));
        helper.assertValueEqual(savedData.insert(new ItemStack(Items.STONE, 64)), 64L, "stone insertion");
        helper.assertValueEqual(savedData.insert(namedDiamond), 3L, "component variant insertion");
        helper.assertTrue(savedData.canAccess(owner, false), "owner should access a private vault");
        helper.assertFalse(savedData.canAccess(guest, false), "guest should not access a private vault");

        StorageVault.SearchPage search = savedData.vault().search(0, 45, "test gem");
        helper.assertValueEqual(search.matchCount(), 1, "search match count");
        helper.assertTrue(search.entries().getFirst().prototype().getHoverName().getString().equals("Test Gem"), "search variant");

        StorageVault.SearchPage descriptionSearch = savedData.vault().search(
                0,
                45,
                "beyond stars",
                Item.TooltipContext.of(helper.getLevel()),
                null
        );
        helper.assertValueEqual(descriptionSearch.matchCount(), 1, "description search match count");

        ItemStack extracted = savedData.extract(namedDiamond, 2L);
        helper.assertValueEqual(extracted.getCount(), 2, "exact extraction count");
        helper.assertValueEqual(savedData.vault().stats().itemCount(), 65L, "post-extraction total");
        helper.assertTrue(savedData.vault().verifyIntegrity().valid(), "vault integrity after game operations");

        helper.assertTrue(savedData.setAccessMode(owner, false, VaultAccess.AccessMode.PUBLIC), "owner should set public access");
        helper.assertTrue(savedData.canAccess(guest, false), "guest should access a public vault");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void searchPayloadBoundsClientMatchesAndNormalizesQuery(GameTestHelper helper) {
        SearchQueryPayload payload = new SearchQueryPayload(
                7,
                "  MIXED Case  ",
                new byte[StorageSearch.MAX_CLIENT_MATCH_BYTES + 32]
        );
        helper.assertValueEqual(payload.query(), "mixed case", "normalized search payload query");
        helper.assertValueEqual(
                payload.clientMatches().length,
                StorageSearch.MAX_CLIENT_MATCH_BYTES,
                "bounded search payload bitmap"
        );
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void pipeSearchAppliesEveryFilter(GameTestHelper helper) {
        String[] filters = StorageSearch.tokens(" 木头 || 哈哈 | ");
        helper.assertValueEqual(filters.length, 2, "pipe search ignores empty filters");
        helper.assertTrue(filters[0].equals("木头"), "first pipe filter");
        helper.assertTrue(filters[1].equals("哈哈"), "second pipe filter");
        helper.assertTrue(
                StorageSearch.containsAllTokens("大木头嘻嘻哈哈", filters),
                "text matching every pipe filter must remain visible"
        );
        helper.assertFalse(
                StorageSearch.containsAllTokens("木头", filters),
                "text missing a later pipe filter must be removed"
        );

        StorageVault vault = new StorageVault();
        ItemStack fullyMatching = new ItemStack(Items.OAK_LOG);
        fullyMatching.set(DataComponents.CUSTOM_NAME, Component.literal("大木头嘻嘻哈哈"));
        ItemStack firstFilterOnly = new ItemStack(Items.OAK_LOG);
        firstFilterOnly.set(DataComponents.CUSTOM_NAME, Component.literal("木头"));
        vault.insert(fullyMatching);
        vault.insert(firstFilterOnly);
        StorageVault.SearchPage results = vault.search(
                0,
                45,
                "木头|哈哈",
                Item.TooltipContext.of(helper.getLevel()),
                null
        );
        helper.assertValueEqual(results.matchCount(), 1, "pipe search intersection size");
        helper.assertTrue(
                results.entries().getFirst().prototype().getHoverName().getString().equals("大木头嘻嘻哈哈"),
                "pipe search must retain only the item matching every filter"
        );
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void itemCapabilitySimulatesWithoutMutation(GameTestHelper helper) {
        ItemStack ring = ModItems.STORAGE_RING.get().getDefaultInstance();
        IItemHandler handler = ring.getCapability(Capabilities.ItemHandler.ITEM);
        helper.assertTrue(handler != null, "storage ring item capability should be registered");

        ItemStack simulatedRemainder = handler.insertItem(0, new ItemStack(Items.COBBLESTONE, 32), true);
        helper.assertTrue(simulatedRemainder.isEmpty(), "simulation should report full acceptance");
        helper.assertTrue(ring.get(ModDataComponents.RING_DATA.get()) == null, "simulation must not initialize the ring");

        ItemStack actualRemainder = handler.insertItem(0, new ItemStack(Items.COBBLESTONE, 32), false);
        helper.assertTrue(actualRemainder.isEmpty(), "actual insertion should accept the stack");
        RingData ringData = ring.get(ModDataComponents.RING_DATA.get());
        helper.assertTrue(ringData != null, "actual insertion should initialize the ring");
        helper.assertValueEqual(handler.getStackInSlot(0).getCount(), 32, "virtual port visible count");

        ItemStack simulatedExtraction = handler.extractItem(0, 8, true);
        helper.assertValueEqual(simulatedExtraction.getCount(), 8, "simulated extraction count");
        helper.assertValueEqual(handler.getStackInSlot(0).getCount(), 32, "simulation must not mutate storage");

        ItemStack actualExtraction = handler.extractItem(0, 8, false);
        helper.assertValueEqual(actualExtraction.getCount(), 8, "actual extraction count");
        VaultSavedData savedData = VaultSavedData.get(helper.getLevel(), ringData.storageId());
        helper.assertValueEqual(savedData.vault().stats().itemCount(), 24L, "capability post-extraction total");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void cheatRingCapabilityExtractsWithoutConsumingStorage(GameTestHelper helper) {
        ItemStack ring = ModItems.CHEAT_STORAGE_RING.get().getDefaultInstance();
        RingData ringData = RingData.create();
        ring.set(ModDataComponents.RING_DATA.get(), ringData);
        VaultSavedData savedData = VaultSavedData.get(helper.getLevel(), ringData.storageId());
        helper.assertValueEqual(savedData.insert(new ItemStack(Items.DIAMOND, 32)), 32L, "cheat seed insertion");

        IItemHandler handler = ring.getCapability(Capabilities.ItemHandler.ITEM);
        helper.assertTrue(handler != null, "cheat ring item capability should be registered");
        ItemStack firstExtraction = handler.extractItem(0, 8, false);
        ItemStack secondExtraction = handler.extractItem(0, 8, false);
        helper.assertValueEqual(firstExtraction.getCount(), 8, "first infinite extraction count");
        helper.assertValueEqual(secondExtraction.getCount(), 8, "second infinite extraction count");
        helper.assertValueEqual(savedData.vault().stats().itemCount(), 32L, "infinite extraction preserves storage");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    @SuppressWarnings("removal")
    public static void cheatRingQuickMoveStopsAfterOneWithdrawal(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ItemStack ring = ModItems.CHEAT_STORAGE_RING.get().getDefaultInstance();
        RingData ringData = RingData.create();
        ring.set(ModDataComponents.RING_DATA.get(), ringData);
        player.getInventory().setItem(0, ring);
        VaultSavedData savedData = VaultSavedData.get(helper.getLevel(), ringData.storageId());
        helper.assertValueEqual(savedData.insert(new ItemStack(Items.DIAMOND, 32)), 32L, "cheat seed insertion");

        StorageRingMenu menu = new StorageRingMenu(0, player.getInventory(), ringData.storageId(), true, true);
        ItemStack quickMoveResult = menu.quickMoveStack(player, 0);

        helper.assertTrue(quickMoveResult.isEmpty(), "cheat quick-move must stop after one withdrawal");
        helper.assertTrue(
                player.getInventory().contains(stack -> stack.is(Items.DIAMOND)),
                "cheat quick-move should still add the withdrawn stack to the player inventory"
        );
        helper.assertValueEqual(savedData.vault().stats().itemCount(), 32L, "cheat quick-move must preserve storage");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    @SuppressWarnings("removal")
    public static void cheatRingCanDepositExistingVariant(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ItemStack ring = ModItems.CHEAT_STORAGE_RING.get().getDefaultInstance();
        RingData ringData = RingData.create();
        ring.set(ModDataComponents.RING_DATA.get(), ringData);
        player.getInventory().setItem(0, ring);
        player.getInventory().setItem(9, new ItemStack(Items.DIAMOND, 16));
        VaultSavedData savedData = VaultSavedData.get(helper.getLevel(), ringData.storageId());
        helper.assertValueEqual(savedData.insert(new ItemStack(Items.DIAMOND, 32)), 32L, "cheat seed insertion");

        StorageRingMenu menu = new StorageRingMenu(1, player.getInventory(), ringData.storageId(), true, true);
        menu.clicked(StorageRingMenu.VAULT_SLOT_COUNT, 0, ClickType.QUICK_MOVE, player);

        helper.assertTrue(player.getInventory().getItem(9).isEmpty(), "duplicate source stack should be deposited");
        helper.assertValueEqual(savedData.vault().stats().itemCount(), 48L, "duplicate deposit should retain its real count");
        helper.assertValueEqual(savedData.vault().stats().typeCount(), 1, "duplicate deposit must keep one variant");
        helper.assertTrue(savedData.vault().verifyIntegrity().valid(), "duplicate cheat deposit must preserve vault integrity");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void itemCapabilityRejectsOffThreadMutation(GameTestHelper helper) {
        ItemStack ring = ModItems.STORAGE_RING.get().getDefaultInstance();
        IItemHandler handler = ring.getCapability(Capabilities.ItemHandler.ITEM);
        helper.assertTrue(handler != null, "storage ring item capability should be registered");
        AtomicReference<ItemStack> remainder = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                remainder.set(handler.insertItem(0, new ItemStack(Items.GOLD_INGOT, 16), false));
            } catch (Throwable throwable) {
                failure.set(throwable);
            }
        }, "dimensionalvault-off-thread-test");
        worker.start();
        try {
            worker.join(5_000L);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for capability test", exception);
        }

        helper.assertFalse(worker.isAlive(), "off-thread capability call must finish");
        helper.assertTrue(failure.get() == null, "off-thread capability call must not throw");
        helper.assertTrue(remainder.get() != null, "off-thread capability call must return a remainder");
        helper.assertValueEqual(remainder.get().getCount(), 16, "off-thread insertion must reject the full stack");
        helper.assertTrue(ring.get(ModDataComponents.RING_DATA.get()) == null, "off-thread insertion must not initialize the ring");
        helper.succeed();
    }
}
