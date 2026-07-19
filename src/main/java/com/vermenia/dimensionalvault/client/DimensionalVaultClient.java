package com.vermenia.dimensionalvault.client;

import com.vermenia.dimensionalvault.DimensionalVault;
import com.vermenia.dimensionalvault.client.screen.StorageRingScreen;
import com.vermenia.dimensionalvault.registry.ModMenus;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid = DimensionalVault.MODID, value = Dist.CLIENT)
public final class DimensionalVaultClient {
    private DimensionalVaultClient() {
    }

    @SubscribeEvent
    public static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(ModMenus.STORAGE_RING.get(), StorageRingScreen::new);
    }
}
