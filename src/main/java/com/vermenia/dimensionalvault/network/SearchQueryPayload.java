package com.vermenia.dimensionalvault.network;

import com.vermenia.dimensionalvault.DimensionalVault;
import com.vermenia.dimensionalvault.storage.StorageSearch;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SearchQueryPayload(int containerId, String query) implements CustomPacketPayload {
    public static final Type<SearchQueryPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimensionalVault.MODID, "search_query")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, SearchQueryPayload> STREAM_CODEC =
            CustomPacketPayload.codec(SearchQueryPayload::write, SearchQueryPayload::new);

    public SearchQueryPayload {
        query = StorageSearch.normalize(query);
    }

    private SearchQueryPayload(RegistryFriendlyByteBuf buffer) {
        this(buffer.readVarInt(), buffer.readUtf(StorageSearch.MAX_QUERY_LENGTH));
    }

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(containerId);
        buffer.writeUtf(query, StorageSearch.MAX_QUERY_LENGTH);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
