package com.vermenia.dimensionalvault.capability;

import com.vermenia.dimensionalvault.registry.ModItems;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

public final class ModCapabilities {
    private ModCapabilities() {
    }

    public static void register(RegisterCapabilitiesEvent event) {
        event.registerItem(
                Capabilities.ItemHandler.ITEM,
                (stack, ignoredContext) -> new StorageRingItemHandler(stack),
                ModItems.STORAGE_RING.get(),
                ModItems.CHEAT_STORAGE_RING.get()
        );
    }
}
