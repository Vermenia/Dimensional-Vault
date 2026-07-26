package com.vermenia.dimensionalvault.registry;

import com.vermenia.dimensionalvault.DimensionalVault;
import com.vermenia.dimensionalvault.item.StorageRingItem;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(DimensionalVault.MODID);

    public static final DeferredItem<StorageRingItem> STORAGE_RING = ITEMS.registerItem(
            "storage_ring",
            StorageRingItem::new,
            new net.minecraft.world.item.Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant()
    );

    public static final DeferredItem<StorageRingItem> CHEAT_STORAGE_RING = ITEMS.registerItem(
            "cheat_storage_ring",
            properties -> new StorageRingItem(properties, true),
            new net.minecraft.world.item.Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant()
    );

    private ModItems() {
    }

    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }
}
