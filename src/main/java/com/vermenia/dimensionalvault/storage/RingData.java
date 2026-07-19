package com.vermenia.dimensionalvault.storage;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;

public record RingData(UUID storageId, long itemCount, int typeCount, boolean master) {
    public static final Codec<RingData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("storage_id").forGetter(RingData::storageId),
            Codec.LONG.optionalFieldOf("item_count", 0L).forGetter(RingData::itemCount),
            Codec.INT.optionalFieldOf("type_count", 0).forGetter(RingData::typeCount),
            Codec.BOOL.optionalFieldOf("master", true).forGetter(RingData::master)
    ).apply(instance, RingData::new));

    public static RingData create() {
        return new RingData(UUID.randomUUID(), 0L, 0, true);
    }

    public RingData asChild() {
        return new RingData(storageId, itemCount, typeCount, false);
    }

    public RingData withStats(StorageVault.Stats stats) {
        return new RingData(storageId, stats.itemCount(), stats.typeCount(), master);
    }
}
