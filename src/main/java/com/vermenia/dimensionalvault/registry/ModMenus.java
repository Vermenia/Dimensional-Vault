package com.vermenia.dimensionalvault.registry;

import com.vermenia.dimensionalvault.DimensionalVault;
import com.vermenia.dimensionalvault.menu.StorageRingMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModMenus {
    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, DimensionalVault.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<StorageRingMenu>> STORAGE_RING = MENUS.register(
            "storage_ring",
            () -> IMenuTypeExtension.create(StorageRingMenu::new)
    );

    private ModMenus() {
    }

    public static void register(IEventBus eventBus) {
        MENUS.register(eventBus);
    }
}
