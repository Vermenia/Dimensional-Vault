package com.vermenia.dimensionalvault.storage;

import com.vermenia.dimensionalvault.item.StorageRingItem;
import com.vermenia.dimensionalvault.registry.ModDataComponents;
import java.util.UUID;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

public final class RingOperations {
    private RingOperations() {
    }

    public static long depositMainInventory(Player player, ItemStack activeRing, RingData data, VaultSavedData savedData) {
        Inventory inventory = player.getInventory();
        long deposited = 0L;
        for (int slot = 0; slot < inventory.items.size(); slot++) {
            ItemStack candidate = inventory.items.get(slot);
            if (!canStore(candidate, activeRing)) {
                continue;
            }
            long inserted = savedData.insert(candidate);
            if (inserted <= 0L) {
                continue;
            }
            candidate.shrink((int) inserted);
            if (candidate.isEmpty()) {
                inventory.items.set(slot, ItemStack.EMPTY);
            }
            deposited += inserted;
        }
        inventory.setChanged();
        syncStats(player, data.storageId(), savedData.vault().stats());
        return deposited;
    }

    public static boolean canStore(ItemStack candidate, ItemStack activeRing) {
        return !candidate.isEmpty()
                && candidate != activeRing
                && !(candidate.getItem() instanceof StorageRingItem)
                && candidate.canFitInsideContainerItems();
    }

    public static boolean canAccess(
            RingData ringData,
            VaultSavedData savedData,
            UUID playerId,
            boolean administrator
    ) {
        if (!ringData.master() && savedData.access().mode() != VaultAccess.AccessMode.PUBLIC) {
            return false;
        }
        return savedData.canAccess(playerId, administrator);
    }

    public static boolean canManage(
            RingData ringData,
            VaultSavedData savedData,
            UUID playerId,
            boolean administrator
    ) {
        return ringData.master() && savedData.canManage(playerId, administrator);
    }

    public static void syncStats(Player player, UUID storageId, StorageVault.Stats stats) {
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            RingData ringData = stack.get(ModDataComponents.RING_DATA.get());
            if (ringData != null && ringData.storageId().equals(storageId)) {
                stack.set(ModDataComponents.RING_DATA.get(), ringData.withStats(stats));
            }
        }
        inventory.setChanged();
    }
}
