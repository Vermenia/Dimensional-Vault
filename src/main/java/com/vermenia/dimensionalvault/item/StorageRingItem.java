package com.vermenia.dimensionalvault.item;

import com.vermenia.dimensionalvault.registry.ModDataComponents;
import com.vermenia.dimensionalvault.menu.StorageRingMenu;
import com.vermenia.dimensionalvault.storage.RingData;
import com.vermenia.dimensionalvault.storage.RingOperations;
import com.vermenia.dimensionalvault.storage.VaultSavedData;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

public class StorageRingItem extends Item {
    private final boolean infiniteWithdrawal;

    public StorageRingItem(Properties properties) {
        this(properties, false);
    }

    public StorageRingItem(Properties properties, boolean infiniteWithdrawal) {
        super(properties);
        this.infiniteWithdrawal = infiniteWithdrawal;
    }

    public boolean hasInfiniteWithdrawal() {
        return infiniteWithdrawal;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand usedHand) {
        ItemStack ring = player.getItemInHand(usedHand);
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResultHolder.sidedSuccess(ring, true);
        }

        RingData ringData = ring.get(ModDataComponents.RING_DATA.get());
        if (ringData == null) {
            ringData = RingData.create();
            ring.set(ModDataComponents.RING_DATA.get(), ringData);
        }

        VaultSavedData savedData = VaultSavedData.get(serverLevel, ringData.storageId());
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.fail(ring);
        }
        savedData.claimIfUnowned(serverPlayer.getUUID());
        if (!RingOperations.canAccess(ringData, savedData, serverPlayer.getUUID(), serverPlayer.hasPermissions(2))) {
            serverPlayer.displayClientMessage(Component.translatable("message.dimensionalvault.access_denied"), true);
            return InteractionResultHolder.fail(ring);
        }
        RingData menuData = ringData;
        serverPlayer.openMenu(
                new SimpleMenuProvider(
                        (containerId, inventory, menuPlayer) -> new StorageRingMenu(
                                containerId,
                                inventory,
                                menuData.storageId(),
                                menuData.master(),
                                infiniteWithdrawal
                        ),
                        Component.translatable(infiniteWithdrawal
                                ? "container.dimensionalvault.cheat_storage_ring"
                                : "container.dimensionalvault.storage_ring")
                ),
                buffer -> {
                    buffer.writeUUID(menuData.storageId());
                    buffer.writeBoolean(menuData.master());
                    buffer.writeBoolean(infiniteWithdrawal);
                }
        );
        return InteractionResultHolder.success(ring);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        RingData data = stack.get(ModDataComponents.RING_DATA.get());
        long itemCount = data == null ? 0L : data.itemCount();
        int typeCount = data == null ? 0 : data.typeCount();
        String displayedItemCount = infiniteWithdrawal
                ? StorageRingMenu.INFINITE_AMOUNT_DISPLAY
                : Long.toString(itemCount);
        String displayedTypeCount = infiniteWithdrawal
                ? StorageRingMenu.INFINITE_AMOUNT_DISPLAY
                : Integer.toString(typeCount);
        String roleKey = infiniteWithdrawal
                ? "tooltip.dimensionalvault.role.cheat"
                : data == null || data.master()
                        ? "tooltip.dimensionalvault.role.master"
                        : "tooltip.dimensionalvault.role.child";
        tooltip.add(Component.translatable(roleKey).withStyle(
                infiniteWithdrawal
                        ? ChatFormatting.RED
                        : data == null || data.master() ? ChatFormatting.GOLD : ChatFormatting.LIGHT_PURPLE
        ));
        tooltip.add(Component.translatable("tooltip.dimensionalvault.count", displayedItemCount).withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.dimensionalvault.types", displayedTypeCount).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.dimensionalvault.deposit").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("tooltip.dimensionalvault.withdraw").withStyle(ChatFormatting.DARK_GRAY));
        if (infiniteWithdrawal) {
            tooltip.add(Component.translatable("tooltip.dimensionalvault.infinite").withStyle(ChatFormatting.RED));
        }
        tooltip.add(Component.translatable("tooltip.dimensionalvault.automation").withStyle(ChatFormatting.DARK_GRAY));
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean canFitInsideContainerItems() {
        return false;
    }

}
