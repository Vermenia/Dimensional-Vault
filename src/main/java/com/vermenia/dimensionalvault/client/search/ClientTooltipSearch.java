package com.vermenia.dimensionalvault.client.search;

import com.vermenia.dimensionalvault.DimensionalVault;
import com.vermenia.dimensionalvault.storage.StorageSearch;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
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
    private static final long INDEX_BUDGET_NANOS = 2_000_000L;
    private static final Map<Item, String> SEARCHABLE_TEXT = new IdentityHashMap<>();
    private static Language indexedLanguage;
    private static Object indexedLevel;
    private static Iterator<Item> pendingItems;

    private ClientTooltipSearch() {
    }

    public static void tickIndex() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!prepareIndex(minecraft) || pendingItems == null) {
            return;
        }
        long deadline = System.nanoTime() + INDEX_BUDGET_NANOS;
        do {
            indexItem(minecraft, pendingItems.next());
        } while (pendingItems.hasNext() && System.nanoTime() < deadline);
        if (!pendingItems.hasNext()) {
            pendingItems = null;
        }
    }

    public static boolean isIndexReady() {
        Minecraft minecraft = Minecraft.getInstance();
        return prepareIndex(minecraft) && pendingItems == null;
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
        if (!isIndexReady()) {
            return new byte[0];
        }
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

    private static boolean prepareIndex(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null) {
            SEARCHABLE_TEXT.clear();
            indexedLanguage = null;
            indexedLevel = null;
            pendingItems = null;
            return false;
        }
        Language language = Language.getInstance();
        if (indexedLanguage == language && indexedLevel == minecraft.level) {
            return true;
        }
        SEARCHABLE_TEXT.clear();
        indexedLanguage = language;
        indexedLevel = minecraft.level;
        pendingItems = BuiltInRegistries.ITEM.iterator();
        return true;
    }

    private static void indexItem(Minecraft minecraft, Item item) {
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
