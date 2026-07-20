package com.vermenia.dimensionalvault.client.search;

import com.vermenia.dimensionalvault.DimensionalVault;
import com.vermenia.dimensionalvault.storage.StorageSearch;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class ClientTooltipSearch {
    private static final Map<Item, String> SEARCHABLE_TEXT = new IdentityHashMap<>();
    private static Language indexedLanguage;
    private static Object indexedLevel;

    private ClientTooltipSearch() {
    }

    public static byte[] findMatchingItemIds(String query) {
        String normalized = StorageSearch.normalize(query);
        if (normalized.isEmpty()) {
            return new byte[0];
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return new byte[0];
        }
        rebuildIfNeeded(minecraft);
        String[] tokens = StorageSearch.tokens(normalized);
        BitSet matches = new BitSet(BuiltInRegistries.ITEM.size());
        for (Item item : BuiltInRegistries.ITEM) {
            if (StorageSearch.containsAllTokens(SEARCHABLE_TEXT.getOrDefault(item, ""), tokens)) {
                matches.set(BuiltInRegistries.ITEM.getId(item));
            }
        }
        byte[] encoded = matches.toByteArray();
        return encoded.length <= StorageSearch.MAX_CLIENT_MATCH_BYTES ? encoded : new byte[0];
    }

    private static void rebuildIfNeeded(Minecraft minecraft) {
        Language language = Language.getInstance();
        if (indexedLanguage == language && indexedLevel == minecraft.level && !SEARCHABLE_TEXT.isEmpty()) {
            return;
        }
        SEARCHABLE_TEXT.clear();
        indexedLanguage = language;
        indexedLevel = minecraft.level;
        for (Item item : BuiltInRegistries.ITEM) {
            ItemStack stack = item.getDefaultInstance();
            StringBuilder text = new StringBuilder(BuiltInRegistries.ITEM.getKey(item).toString());
            try {
                for (Component line : Screen.getTooltipFromItem(minecraft, stack)) {
                    text.append(' ').append(line.getString());
                }
            } catch (RuntimeException exception) {
                DimensionalVault.LOGGER.warn("Could not index tooltip for {}", BuiltInRegistries.ITEM.getKey(item), exception);
            }
            SEARCHABLE_TEXT.put(item, text.toString().toLowerCase(Locale.ROOT));
        }
    }
}
