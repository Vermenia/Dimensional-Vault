package com.vermenia.dimensionalvault.storage;

import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.BiConsumer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class StorageVault {
    private final OrderedVariantStore<ItemStack, Item> variants = new OrderedVariantStore<>(
            true,
            ItemStack::getItem,
            ItemStack::hashItemAndComponents,
            ItemStack::isSameItemSameComponents,
            stack -> stack.copyWithCount(1)
    );

    public long insert(ItemStack stack) {
        return insert(stack, stack.getCount());
    }

    public long insert(ItemStack stack, long requestedAmount) {
        return stack.isEmpty() ? 0L : variants.insert(stack, requestedAmount);
    }

    public ItemStack peekFirstStack(int requestedAmount) {
        if (requestedAmount <= 0) {
            return ItemStack.EMPTY;
        }
        List<StoredEntry> firstPage = page(0, 1);
        if (firstPage.isEmpty()) {
            return ItemStack.EMPTY;
        }
        StoredEntry first = firstPage.getFirst();
        int amount = (int) Math.min(Math.min(first.amount(), requestedAmount), first.prototype().getMaxStackSize());
        return first.prototype().copyWithCount(amount);
    }

    public long remainingCapacity() {
        return Long.MAX_VALUE - variants.totalAmount();
    }

    public ItemStack extract(ItemStack prototype, long requestedAmount) {
        if (prototype.isEmpty()) {
            return ItemStack.EMPTY;
        }
        OrderedVariantStore.Extraction<ItemStack> extraction = variants.extract(
                prototype,
                Math.min(requestedAmount, Integer.MAX_VALUE)
        );
        return extraction.isEmpty()
                ? ItemStack.EMPTY
                : extraction.variant().copyWithCount((int) extraction.amount());
    }

    public Stats stats() {
        return new Stats(variants.totalAmount(), variants.variantCount());
    }

    public List<StoredEntry> page(int page, int pageSize) {
        return variants.page(page, pageSize).stream()
                .map(entry -> new StoredEntry(entry.variant(), entry.amount()))
                .toList();
    }

    public SearchPage search(int page, int pageSize, Predicate<ItemStack> predicate) {
        OrderedVariantStore.FilteredPage<ItemStack> result = variants.filteredPage(page, pageSize, predicate);
        List<StoredEntry> entries = result.variants().stream()
                .map(entry -> new StoredEntry(entry.variant(), entry.amount()))
                .toList();
        return new SearchPage(entries, result.pageCount(pageSize), result.totalVariants());
    }

    public SearchPage search(
            int page,
            int pageSize,
            Predicate<ItemStack> predicate,
            Comparator<ItemStack> comparator
    ) {
        OrderedVariantStore.FilteredPage<ItemStack> result = variants.filteredPage(page, pageSize, predicate, comparator);
        List<StoredEntry> entries = result.variants().stream()
                .map(entry -> new StoredEntry(entry.variant(), entry.amount()))
                .toList();
        return new SearchPage(entries, result.pageCount(pageSize), result.totalVariants());
    }

    public SearchPage search(int page, int pageSize, String query) {
        return search(page, pageSize, query, Item.TooltipContext.EMPTY, null);
    }

    public SearchPage search(
            int page,
            int pageSize,
            String query,
            Item.TooltipContext tooltipContext,
            Player player
    ) {
        String normalized = StorageSearch.normalize(query);
        if (!normalized.isEmpty()) {
            return search(page, pageSize, StorageSearch.predicate(normalized, tooltipContext, player));
        }
        return new SearchPage(page(page, pageSize), variants.pageCount(pageSize), variants.variantCount());
    }

    public List<StoredEntry> snapshot() {
        return variants.snapshot().stream()
                .map(entry -> new StoredEntry(entry.variant(), entry.amount()))
                .toList();
    }

    void forEachEntry(BiConsumer<ItemStack, Long> consumer) {
        variants.forEach(consumer);
    }

    public IntegrityReport verifyIntegrity() {
        OrderedVariantStore.IntegrityReport report = variants.verifyIntegrity();
        return new IntegrityReport(report.valid(), report.problem(), report.calculatedTotal(), report.calculatedVariants());
    }

    public record StoredEntry(ItemStack prototype, long amount) {
    }

    public record Stats(long itemCount, int typeCount) {
    }

    public record SearchPage(List<StoredEntry> entries, int pageCount, int matchCount) {
    }

    public record IntegrityReport(boolean valid, String problem, long calculatedTotal, int calculatedVariants) {
    }
}
