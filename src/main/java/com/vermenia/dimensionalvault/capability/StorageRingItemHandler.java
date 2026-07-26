package com.vermenia.dimensionalvault.capability;

import com.vermenia.dimensionalvault.registry.ModDataComponents;
import com.vermenia.dimensionalvault.item.StorageRingItem;
import com.vermenia.dimensionalvault.storage.RingData;
import com.vermenia.dimensionalvault.storage.RingOperations;
import com.vermenia.dimensionalvault.storage.StorageVault;
import com.vermenia.dimensionalvault.storage.VaultAccess;
import com.vermenia.dimensionalvault.storage.VaultSavedData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

public final class StorageRingItemHandler implements IItemHandler {
    private static final int PORT_SLOT = 0;
    private final ItemStack ring;

    public StorageRingItemHandler(ItemStack ring) {
        this.ring = ring;
    }

    @Override
    public int getSlots() {
        return 1;
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        if (slot != PORT_SLOT) {
            return ItemStack.EMPTY;
        }
        Context context = resolve(false);
        return context == null ? ItemStack.EMPTY : context.vault().peekFirstStack(Integer.MAX_VALUE);
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (!isItemValid(slot, stack)) {
            return stack;
        }
        MinecraftServer server = currentServerThread();
        if (server == null) {
            return stack;
        }
        Context context = resolve(server, !simulate);
        if (context == null && !simulate) {
            return stack;
        }
        long available = context == null ? Long.MAX_VALUE : context.vault().remainingCapacity();
        int accepted = (int) Math.min(stack.getCount(), available);
        if (accepted <= 0 || simulate) {
            return remainder(stack, accepted);
        }

        long inserted = context.savedData().insert(stack.copyWithCount(accepted));
        refreshRingStats(context);
        return remainder(stack, (int) inserted);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (slot != PORT_SLOT || amount <= 0) {
            return ItemStack.EMPTY;
        }
        Context context = resolve(false);
        if (context == null) {
            return ItemStack.EMPTY;
        }
        ItemStack available = context.vault().peekFirstStack(amount);
        if (available.isEmpty() || simulate) {
            return available;
        }

        if (context.infiniteWithdrawal()) {
            return available;
        }
        ItemStack extracted = context.savedData().extract(available, amount);
        refreshRingStats(context);
        return extracted;
    }

    @Override
    public int getSlotLimit(int slot) {
        return slot == PORT_SLOT ? Item.ABSOLUTE_MAX_STACK_SIZE : 0;
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        return slot == PORT_SLOT && RingOperations.canStore(stack, ring);
    }

    @Nullable
    private Context resolve(boolean createStorageId) {
        MinecraftServer server = currentServerThread();
        return server == null ? null : resolve(server, createStorageId);
    }

    @Nullable
    private Context resolve(MinecraftServer server, boolean createStorageId) {
        RingData ringData = ring.get(ModDataComponents.RING_DATA.get());
        if (ringData == null && createStorageId) {
            ringData = RingData.create();
            ring.set(ModDataComponents.RING_DATA.get(), ringData);
        }
        if (ringData == null) {
            return null;
        }
        VaultSavedData savedData = VaultSavedData.get(server.overworld(), ringData.storageId());
        if (!ringData.master() && savedData.access().mode() != VaultAccess.AccessMode.PUBLIC) {
            return null;
        }
        boolean infiniteWithdrawal = ring.getItem() instanceof StorageRingItem storageRing
                && storageRing.hasInfiniteWithdrawal();
        return new Context(ringData, savedData, savedData.vault(), infiniteWithdrawal);
    }

    @Nullable
    private static MinecraftServer currentServerThread() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread() ? server : null;
    }

    private void refreshRingStats(Context context) {
        ring.set(ModDataComponents.RING_DATA.get(), context.ringData().withStats(context.vault().stats()));
    }

    private static ItemStack remainder(ItemStack source, int accepted) {
        if (accepted >= source.getCount()) {
            return ItemStack.EMPTY;
        }
        ItemStack remainder = source.copy();
        remainder.shrink(Math.max(0, accepted));
        return remainder;
    }

    private record Context(
            RingData ringData,
            VaultSavedData savedData,
            StorageVault vault,
            boolean infiniteWithdrawal
    ) {
    }
}
