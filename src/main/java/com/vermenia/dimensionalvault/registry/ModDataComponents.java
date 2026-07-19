package com.vermenia.dimensionalvault.registry;

import com.vermenia.dimensionalvault.DimensionalVault;
import com.vermenia.dimensionalvault.storage.RingData;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModDataComponents {
    private static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, DimensionalVault.MODID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<RingData>> RING_DATA =
            COMPONENTS.registerComponentType("ring_data", builder -> builder.persistent(RingData.CODEC).cacheEncoding());

    private ModDataComponents() {
    }

    public static void register(IEventBus eventBus) {
        COMPONENTS.register(eventBus);
    }
}
