package com.vermenia.dimensionalvault.network;

import com.vermenia.dimensionalvault.menu.StorageRingMenu;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class ModNetwork {
    private static final String PROTOCOL_VERSION = "2";

    private ModNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(PROTOCOL_VERSION).playToServer(
                SearchQueryPayload.TYPE,
                SearchQueryPayload.STREAM_CODEC,
                ModNetwork::handleSearchQuery
        );
    }

    private static void handleSearchQuery(SearchQueryPayload payload, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player
                && player.containerMenu.containerId == payload.containerId()
                && player.containerMenu instanceof StorageRingMenu menu) {
            menu.setSearchQuery(payload.query(), payload.clientMatches(), player);
        }
    }
}
