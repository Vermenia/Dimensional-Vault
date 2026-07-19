package com.vermenia.dimensionalvault.storage;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

public final class StorageSearch {
    public static final int MAX_QUERY_LENGTH = 50;

    private StorageSearch() {
    }

    public static String normalize(String query) {
        String normalized = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        return normalized.length() <= MAX_QUERY_LENGTH
                ? normalized
                : normalized.substring(0, MAX_QUERY_LENGTH);
    }

    public static Predicate<ItemStack> predicate(String query) {
        String normalized = normalize(query);
        if (normalized.isEmpty()) {
            return ignored -> true;
        }
        String[] tokens = Arrays.stream(normalized.split("\\s+"))
                .filter(token -> !token.isEmpty())
                .toArray(String[]::new);
        return stack -> {
            String haystack = (BuiltInRegistries.ITEM.getKey(stack.getItem()) + " " + stack.getHoverName().getString())
                    .toLowerCase(Locale.ROOT);
            for (String token : tokens) {
                if (!haystack.contains(token)) {
                    return false;
                }
            }
            return true;
        };
    }
}
