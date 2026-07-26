package com.vermenia.dimensionalvault;

import com.mojang.logging.LogUtils;
import com.vermenia.dimensionalvault.registry.ModDataComponents;
import com.vermenia.dimensionalvault.registry.ModItems;
import com.vermenia.dimensionalvault.registry.ModMenus;
import com.vermenia.dimensionalvault.network.ModNetwork;
import com.vermenia.dimensionalvault.capability.ModCapabilities;
import com.vermenia.dimensionalvault.command.VaultCommands;
import com.vermenia.dimensionalvault.gametest.StorageRingGameTests;
import com.vermenia.dimensionalvault.storage.VaultPersistenceGameTests;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

@Mod(DimensionalVault.MODID)
public final class DimensionalVault {
    public static final String MODID = "dimensionalvault";
    public static final Logger LOGGER = LogUtils.getLogger();

    private static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(net.minecraft.core.registries.Registries.CREATIVE_MODE_TAB, MODID);

    private static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN_TAB = CREATIVE_TABS.register(
            "main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.dimensionalvault"))
                    .withTabsBefore(CreativeModeTabs.TOOLS_AND_UTILITIES)
                    .icon(() -> ModItems.STORAGE_RING.get().getDefaultInstance())
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.STORAGE_RING.get());
                        output.accept(ModItems.CHEAT_STORAGE_RING.get());
                    })
                    .build()
    );

    public DimensionalVault(IEventBus modEventBus) {
        NeoForge.EVENT_BUS.addListener(VaultCommands::register);
        modEventBus.addListener(ModNetwork::register);
        modEventBus.addListener(ModCapabilities::register);
        modEventBus.addListener(StorageRingGameTests::register);
        modEventBus.addListener(VaultPersistenceGameTests::register);
        ModDataComponents.register(modEventBus);
        ModItems.register(modEventBus);
        ModMenus.register(modEventBus);
        CREATIVE_TABS.register(modEventBus);
    }
}
