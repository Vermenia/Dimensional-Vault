package com.vermenia.dimensionalvault.menu;

import com.vermenia.dimensionalvault.item.StorageRingItem;
import com.vermenia.dimensionalvault.registry.ModDataComponents;
import com.vermenia.dimensionalvault.registry.ModMenus;
import com.vermenia.dimensionalvault.storage.RingData;
import com.vermenia.dimensionalvault.storage.RingOperations;
import com.vermenia.dimensionalvault.storage.StorageVault;
import com.vermenia.dimensionalvault.storage.StorageSearch;
import com.vermenia.dimensionalvault.storage.VaultSavedData;
import com.vermenia.dimensionalvault.storage.VaultAccess;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.common.CreativeModeTabRegistry;

public final class StorageRingMenu extends AbstractContainerMenu {
    private static final long MIN_SEARCH_INTERVAL_TICKS = 4L;
    public static final int COLUMN_COUNT = 9;
    public static final int ROW_COUNT = 5;
    public static final int VAULT_SLOT_COUNT = COLUMN_COUNT * ROW_COUNT;
    public static final int BUTTON_PREVIOUS = 0;
    public static final int BUTTON_NEXT = 1;
    public static final int BUTTON_ACCESS = 2;
    public static final int BUTTON_DEPOSIT_ALL = 3;
    public static final int BUTTON_SORT = 4;
    public static final String DISPLAY_AMOUNT_KEY = "dimensionalvault_display_amount";
    public static final String INFINITE_AMOUNT_DISPLAY = "\u221E";
    private static final int SORT_ORDER_INSERTION = 0;
    private static final int SORT_ORDER_NAME = 1;
    private static final int SORT_ORDER_CREATIVE_TAB = 2;
    private static final Comparator<ItemStack> NAME_ORDER = Comparator
            .comparing(
                    (ItemStack stack) -> stack.getHoverName().getString(),
                    String.CASE_INSENSITIVE_ORDER
            )
            .thenComparing(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());

    private final SimpleContainer display = new SimpleContainer(VAULT_SLOT_COUNT);
    private final Inventory playerInventory;
    private final UUID storageId;
    private final boolean openedWithMaster;
    private final boolean openedWithInfiniteWithdrawal;
    private final DataSlot page = DataSlot.standalone();
    private final DataSlot pageCount = DataSlot.standalone();
    private final DataSlot accessMode = DataSlot.standalone();
    private final DataSlot canManage = DataSlot.standalone();
    private final DataSlot sortOrder = DataSlot.standalone();
    private List<StorageVault.StoredEntry> visibleEntries = List.of();
    private String searchQuery = "";
    private BitSet clientMatches = new BitSet();
    private long lastSearchTick = Long.MIN_VALUE;

    public StorageRingMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, inventory, buffer.readUUID(), buffer.readBoolean(), buffer.readBoolean());
    }

    public StorageRingMenu(
            int containerId,
            Inventory inventory,
            UUID storageId,
            boolean openedWithMaster,
            boolean openedWithInfiniteWithdrawal
    ) {
        super(ModMenus.STORAGE_RING.get(), containerId);
        this.playerInventory = inventory;
        this.storageId = storageId;
        this.openedWithMaster = openedWithMaster;
        this.openedWithInfiniteWithdrawal = openedWithInfiniteWithdrawal;
        pageCount.set(1);
        addVaultSlots();
        addPlayerSlots();
        addDataSlot(page);
        addDataSlot(pageCount);
        addDataSlot(accessMode);
        addDataSlot(canManage);
        addDataSlot(sortOrder);
        if (inventory.player instanceof ServerPlayer) {
            reloadPage();
        }
    }

    public int page() {
        return page.get();
    }

    public int pageCount() {
        return pageCount.get();
    }

    public VaultAccess.AccessMode accessMode() {
        return VaultAccess.AccessMode.fromId(accessMode.get());
    }

    public boolean canManage() {
        return canManage.get() != 0;
    }

    public boolean sortsByName() {
        return sortOrder.get() == SORT_ORDER_NAME;
    }

    public boolean sortsByCreativeTab() {
        return sortOrder.get() == SORT_ORDER_CREATIVE_TAB;
    }

    public boolean displaysInfiniteAmounts() {
        return openedWithInfiniteWithdrawal;
    }

    public void setSearchQuery(String query, byte[] encodedClientMatches, ServerPlayer player) {
        if (!stillValid(player)) {
            return;
        }
        long currentTick = player.level().getGameTime();
        if (lastSearchTick != Long.MIN_VALUE && currentTick - lastSearchTick < MIN_SEARCH_INTERVAL_TICKS) {
            return;
        }
        String normalized = StorageSearch.normalize(query);
        int expectedMatchBytes = (BuiltInRegistries.ITEM.size() + Byte.SIZE - 1) / Byte.SIZE;
        byte[] boundedClientMatches = encodedClientMatches.length <= expectedMatchBytes
                ? encodedClientMatches
                : Arrays.copyOf(encodedClientMatches, expectedMatchBytes);
        BitSet decodedClientMatches = BitSet.valueOf(boundedClientMatches);
        if (normalized.equals(searchQuery) && decodedClientMatches.equals(clientMatches)) {
            return;
        }
        lastSearchTick = currentTick;
        searchQuery = normalized;
        clientMatches = decodedClientMatches;
        page.set(0);
        reloadPage();
    }

    @Override
    public boolean stillValid(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return hasLinkedRing(player, null, false);
        }
        VaultSavedData savedData = VaultSavedData.get(serverPlayer.serverLevel(), storageId);
        boolean administrator = serverPlayer.hasPermissions(2);
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            RingData data = player.getInventory().getItem(slot).get(ModDataComponents.RING_DATA.get());
            if (data != null
                    && data.storageId().equals(storageId)
                    && RingOperations.canAccess(data, savedData, serverPlayer.getUUID(), administrator)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean clickMenuButton(Player player, int buttonId) {
        if (!(player instanceof ServerPlayer)) {
            return buttonId == BUTTON_PREVIOUS
                    || buttonId == BUTTON_NEXT
                    || buttonId == BUTTON_ACCESS
                    || buttonId == BUTTON_DEPOSIT_ALL
                    || buttonId == BUTTON_SORT;
        }
        ServerPlayer serverPlayer = (ServerPlayer) player;
        if (!stillValid(serverPlayer)) {
            return false;
        }
        if (buttonId == BUTTON_PREVIOUS && page.get() > 0) {
            page.set(page.get() - 1);
            reloadPage();
            return true;
        }
        if (buttonId == BUTTON_NEXT && page.get() + 1 < pageCount.get()) {
            page.set(page.get() + 1);
            reloadPage();
            return true;
        }
        if (buttonId == BUTTON_ACCESS) {
            VaultSavedData savedData = VaultSavedData.get(serverPlayer.serverLevel(), storageId);
            if (openedWithMaster
                    && hasLinkedRing(serverPlayer, savedData, true)
                    && savedData.toggleAccessMode(serverPlayer.getUUID(), serverPlayer.hasPermissions(2))) {
                updateAccessData(savedData, serverPlayer);
                broadcastChanges();
                return true;
            }
        }
        if (buttonId == BUTTON_SORT) {
            sortOrder.set(nextSortOrder());
            page.set(0);
            reloadPage();
            return true;
        }
        if (buttonId == BUTTON_DEPOSIT_ALL) {
            VaultSavedData savedData = VaultSavedData.get(serverPlayer.serverLevel(), storageId);
            long deposited = RingOperations.depositMainInventory(serverPlayer, storageId, savedData);
            serverPlayer.displayClientMessage(
                    Component.translatable("message.dimensionalvault.deposited", deposited),
                    true
            );
            reloadPage();
            return true;
        }
        return false;
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (player instanceof ServerPlayer && !stillValid(player)) {
            return;
        }
        if (slotId >= 0 && slotId < VAULT_SLOT_COUNT && player instanceof ServerPlayer serverPlayer) {
            withdrawVisible(serverPlayer, slotId, button == 1 ? 1 : Integer.MAX_VALUE);
            return;
        }
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slotId) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return ItemStack.EMPTY;
        }
        if (!stillValid(serverPlayer)) {
            return ItemStack.EMPTY;
        }
        if (slotId < VAULT_SLOT_COUNT) {
            // Virtual vault slots are refreshed instead of being depleted in-place.
            // Returning the withdrawn stack would make AbstractContainerMenu repeat
            // QUICK_MOVE while this slot still contains the same item. That is
            // infinite for cheat rings and can also loop when a player inventory
            // cannot accept the full withdrawal.
            withdrawVisible(serverPlayer, slotId, Integer.MAX_VALUE);
            return ItemStack.EMPTY;
        }

        Slot slot = slots.get(slotId);
        ItemStack source = slot.getItem();
        if (!RingOperations.canStore(source, ItemStack.EMPTY)) {
            return ItemStack.EMPTY;
        }
        ItemStack original = source.copy();
        VaultSavedData savedData = VaultSavedData.get(serverPlayer.serverLevel(), storageId);
        long inserted = savedData.insert(source);
        source.shrink((int) inserted);
        slot.setChanged();
        RingOperations.syncStats(player, storageId, savedData.vault().stats());
        reloadPage();
        return inserted > 0L ? original : ItemStack.EMPTY;
    }

    private ItemStack withdrawVisible(ServerPlayer player, int visibleSlot, int requestedAmount) {
        if (visibleSlot >= visibleEntries.size()) {
            return ItemStack.EMPTY;
        }
        ItemStack prototype = visibleEntries.get(visibleSlot).prototype();
        VaultSavedData savedData = VaultSavedData.get(player.serverLevel(), storageId);
        long amount = Math.min(requestedAmount, prototype.getMaxStackSize());
        boolean infiniteWithdrawal = openedWithInfiniteWithdrawal
                && hasLinkedRing(player, savedData, false, true);
        ItemStack extracted = infiniteWithdrawal
                ? prototype.copyWithCount((int) amount)
                : savedData.extract(prototype, amount);
        if (extracted.isEmpty()) {
            reloadPage();
            return ItemStack.EMPTY;
        }
        ItemStack result = extracted.copy();
        player.getInventory().add(extracted);
        if (!infiniteWithdrawal && !extracted.isEmpty()) {
            savedData.insert(extracted);
        }
        if (!infiniteWithdrawal) {
            RingOperations.syncStats(player, storageId, savedData.vault().stats());
        }
        reloadPage();
        return result;
    }

    private void reloadPage() {
        ServerPlayer player = (ServerPlayer) playerInventory.player;
        VaultSavedData savedData = VaultSavedData.get(player.serverLevel(), storageId);
        updateAccessData(savedData, player);
        StorageVault vault = savedData.vault();
        StorageVault.SearchPage results = search(vault, player, page.get());
        int pages = results.pageCount();
        pageCount.set(pages);
        if (page.get() >= pages) {
            page.set(pages - 1);
            results = search(vault, player, page.get());
        }
        visibleEntries = results.entries();
        display.clearContent();
        for (int slot = 0; slot < visibleEntries.size(); slot++) {
            StorageVault.StoredEntry entry = visibleEntries.get(slot);
            ItemStack view = entry.prototype().copyWithCount(1);
            CustomData.update(
                    DataComponents.CUSTOM_DATA,
                    view,
                    tag -> tag.putLong(DISPLAY_AMOUNT_KEY, entry.amount())
            );
            String displayedAmount = openedWithInfiniteWithdrawal
                    ? INFINITE_AMOUNT_DISPLAY
                    : Long.toString(entry.amount());
            view.set(DataComponents.CUSTOM_NAME, Component.empty()
                    .append(entry.prototype().getHoverName())
                    .append(Component.literal(" × " + displayedAmount)));
            display.setItem(slot, view);
        }
        broadcastChanges();
    }

    private StorageVault.SearchPage search(StorageVault vault, ServerPlayer player, int requestedPage) {
        Comparator<ItemStack> comparator = sortComparator(player);
        if (searchQuery.isEmpty()) {
            return comparator == null
                    ? vault.search(requestedPage, VAULT_SLOT_COUNT, searchQuery)
                    : vault.search(requestedPage, VAULT_SLOT_COUNT, stack -> true, comparator);
        }
        var serverPredicate = StorageSearch.predicate(
                searchQuery,
                Item.TooltipContext.of(player.level()),
                player
        );
        Predicate<ItemStack> predicate = stack ->
                clientMatches.get(BuiltInRegistries.ITEM.getId(stack.getItem())) || serverPredicate.test(stack);
        return comparator == null
                ? vault.search(requestedPage, VAULT_SLOT_COUNT, predicate)
                : vault.search(requestedPage, VAULT_SLOT_COUNT, predicate, comparator);
    }

    private int nextSortOrder() {
        return switch (sortOrder.get()) {
            case SORT_ORDER_INSERTION -> SORT_ORDER_NAME;
            case SORT_ORDER_NAME -> SORT_ORDER_CREATIVE_TAB;
            default -> SORT_ORDER_INSERTION;
        };
    }

    private Comparator<ItemStack> sortComparator(ServerPlayer player) {
        if (sortsByName()) {
            return NAME_ORDER;
        }
        return sortsByCreativeTab() ? creativeTabOrder(player) : null;
    }

    private static Comparator<ItemStack> creativeTabOrder(ServerPlayer player) {
        CreativeModeTabs.tryRebuildTabContents(
                player.level().enabledFeatures(),
                player.canUseGameMasterBlocks(),
                player.level().registryAccess()
        );
        Map<Item, Integer> itemRanks = new IdentityHashMap<>();
        int nextRank = 0;
        List<CreativeModeTab> tabs = CreativeModeTabRegistry.getSortedCreativeModeTabs();
        if (tabs.isEmpty()) {
            tabs = CreativeModeTabs.tabs();
        }
        for (CreativeModeTab tab : tabs) {
            for (ItemStack stack : tab.getDisplayItems()) {
                if (!itemRanks.containsKey(stack.getItem())) {
                    itemRanks.put(stack.getItem(), nextRank++);
                }
            }
        }
        return Comparator
                .comparingInt((ItemStack stack) -> itemRanks.getOrDefault(stack.getItem(), Integer.MAX_VALUE))
                .thenComparing(NAME_ORDER);
    }

    private void updateAccessData(VaultSavedData savedData, ServerPlayer player) {
        accessMode.set(savedData.access().mode().id());
        canManage.set(openedWithMaster
                && hasLinkedRing(player, savedData, true)
                && savedData.canManage(player.getUUID(), player.hasPermissions(2)) ? 1 : 0);
    }

    private boolean hasLinkedRing(Player player, VaultSavedData savedData, boolean masterOnly) {
        return hasLinkedRing(player, savedData, masterOnly, false);
    }

    private boolean hasLinkedRing(
            Player player,
            VaultSavedData savedData,
            boolean masterOnly,
            boolean infiniteWithdrawalOnly
    ) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack ring = player.getInventory().getItem(slot);
            RingData data = ring.get(ModDataComponents.RING_DATA.get());
            if (data == null || !data.storageId().equals(storageId) || masterOnly && !data.master()) {
                continue;
            }
            if (infiniteWithdrawalOnly
                    && (!(ring.getItem() instanceof StorageRingItem storageRing)
                    || !storageRing.hasInfiniteWithdrawal())) {
                continue;
            }
            if (savedData == null
                    || RingOperations.canAccess(data, savedData, player.getUUID(), player.hasPermissions(2))) {
                return true;
            }
        }
        return false;
    }

    private void addVaultSlots() {
        for (int row = 0; row < ROW_COUNT; row++) {
            for (int column = 0; column < COLUMN_COUNT; column++) {
                int slot = column + row * COLUMN_COUNT;
                addSlot(new Slot(display, slot, 16 + column * 18, 18 + row * 18) {
                    @Override
                    public boolean mayPlace(ItemStack stack) {
                        return false;
                    }
                });
            }
        }
    }

    private void addPlayerSlots() {
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(playerInventory, column + row * 9 + 9, 16 + column * 18, 134 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(playerInventory, column, 16 + column * 18, 192));
        }
    }
}
