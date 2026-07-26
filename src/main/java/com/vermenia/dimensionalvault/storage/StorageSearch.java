package com.vermenia.dimensionalvault.storage;

import com.vermenia.dimensionalvault.DimensionalVault;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

public final class StorageSearch {
    public static final int MAX_QUERY_LENGTH = 50;
    public static final int MAX_CLIENT_MATCH_BYTES = 16_384;
    private static final Set<Item> FAILED_TOOLTIP_ITEMS = ConcurrentHashMap.newKeySet();

    private StorageSearch() {
    }

    public static String normalize(String query) {
        String normalized = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        return normalized.length() <= MAX_QUERY_LENGTH
                ? normalized
                : normalized.substring(0, MAX_QUERY_LENGTH);
    }

    public static Predicate<ItemStack> predicate(String query) {
        return predicate(query, Item.TooltipContext.EMPTY, null);
    }

    public static Predicate<ItemStack> predicate(
            String query,
            Item.TooltipContext tooltipContext,
            Player player
    ) {
        String normalized = normalize(query);
        if (normalized.isEmpty()) {
            return ignored -> true;
        }
        String[] tokens = tokens(normalized);
        return stack -> containsAllTokens(searchableText(stack, tooltipContext, player), tokens);
    }

    public static String[] tokens(String query) {
        return Arrays.stream(normalize(query).split("[\\s|]+"))
                .filter(token -> !token.isEmpty())
                .toArray(String[]::new);
    }

    public static boolean containsAllTokens(String searchableText, String[] tokens) {
        for (String token : tokens) {
            if (!searchableText.contains(token)) {
                return false;
            }
        }
        return true;
    }

    private static String searchableText(ItemStack stack, Item.TooltipContext tooltipContext, Player player) {
        StringBuilder text = new StringBuilder(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        text.append(' ').append(stack.getHoverName().getString());
        try {
            for (Component line : stack.getTooltipLines(tooltipContext, player, TooltipFlag.NORMAL)) {
                text.append(' ').append(line.getString());
            }
        } catch (RuntimeException exception) {
            if (FAILED_TOOLTIP_ITEMS.add(stack.getItem())) {
                DimensionalVault.LOGGER.warn(
                        "Could not index server tooltip for {}; search will use its identifier and name",
                        BuiltInRegistries.ITEM.getKey(stack.getItem()),
                        exception
                );
            }
        }
        return text.toString().toLowerCase(Locale.ROOT);
    }
}
