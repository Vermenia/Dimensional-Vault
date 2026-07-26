package com.vermenia.dimensionalvault.storage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;

public final class OrderedVariantStore<T, K> {
    private static final int ORDER_COMPACTION_MINIMUM = 1_024;
    private final Map<K, Map<Integer, List<Entry<T>>>> entriesByKey;
    private final List<Entry<T>> orderedEntries = new ArrayList<>();
    private final ActiveRankIndex activeRanks = new ActiveRankIndex();
    private final Function<T, K> keyExtractor;
    private final ToIntFunction<T> variantHasher;
    private final BiPredicate<T, T> matcher;
    private final UnaryOperator<T> copier;
    private long totalAmount;

    public OrderedVariantStore(
            boolean identityKeys,
            Function<T, K> keyExtractor,
            ToIntFunction<T> variantHasher,
            BiPredicate<T, T> matcher,
            UnaryOperator<T> copier
    ) {
        this.entriesByKey = identityKeys ? new IdentityHashMap<>() : new HashMap<>();
        this.keyExtractor = keyExtractor;
        this.variantHasher = variantHasher;
        this.matcher = matcher;
        this.copier = copier;
    }

    public long insert(T variant, long requestedAmount) {
        if (requestedAmount <= 0L) {
            return 0L;
        }
        long totalCapacity = Long.MAX_VALUE - totalAmount;
        if (totalCapacity == 0L) {
            return 0L;
        }
        K key = keyExtractor.apply(variant);
        int variantHash = variantHasher.applyAsInt(variant);
        Map<Integer, List<Entry<T>>> keyBuckets = entriesByKey.computeIfAbsent(key, ignored -> new HashMap<>());
        List<Entry<T>> bucket = keyBuckets.computeIfAbsent(variantHash, ignored -> new ArrayList<>());
        Entry<T> entry = findMatching(bucket, variant);
        long accepted;
        if (entry == null) {
            accepted = Math.min(requestedAmount, totalCapacity);
            entry = new Entry<>(copier.apply(variant), accepted, orderedEntries.size());
            bucket.add(entry);
            orderedEntries.add(entry);
            activeRanks.append();
        } else {
            accepted = Math.min(Math.min(requestedAmount, Long.MAX_VALUE - entry.amount), totalCapacity);
            entry.amount += accepted;
        }
        totalAmount += accepted;
        return accepted;
    }

    public Extraction<T> extract(T variant, long requestedAmount) {
        if (requestedAmount <= 0L) {
            return Extraction.empty();
        }
        K key = keyExtractor.apply(variant);
        int variantHash = variantHasher.applyAsInt(variant);
        Map<Integer, List<Entry<T>>> keyBuckets = entriesByKey.get(key);
        if (keyBuckets == null) {
            return Extraction.empty();
        }
        List<Entry<T>> bucket = keyBuckets.get(variantHash);
        if (bucket == null) {
            return Extraction.empty();
        }
        Entry<T> entry = findMatching(bucket, variant);
        if (entry == null) {
            return Extraction.empty();
        }

        long extracted = Math.min(entry.amount, requestedAmount);
        T result = copier.apply(entry.variant);
        entry.amount -= extracted;
        totalAmount -= extracted;
        if (entry.amount == 0L) {
            removeEntry(key, variantHash, keyBuckets, bucket, entry);
        }
        return new Extraction<>(result, extracted);
    }

    public List<StoredVariant<T>> page(int page, int pageSize) {
        if (page < 0 || pageSize <= 0) {
            return List.of();
        }
        long firstResult = (long) page * pageSize;
        if (firstResult >= activeRanks.total()) {
            return List.of();
        }
        List<StoredVariant<T>> result = new ArrayList<>(pageSize);
        int available = (int) Math.min(pageSize, activeRanks.total() - firstResult);
        for (int offset = 0; offset < available; offset++) {
            int orderIndex = activeRanks.select((int) firstResult + offset);
            Entry<T> entry = orderedEntries.get(orderIndex);
            result.add(new StoredVariant<>(copier.apply(entry.variant), entry.amount));
        }
        return List.copyOf(result);
    }

    public FilteredPage<T> filteredPage(int page, int pageSize, Predicate<T> predicate) {
        return filteredPage(page, pageSize, predicate, null);
    }

    public FilteredPage<T> filteredPage(int page, int pageSize, Predicate<T> predicate, Comparator<T> comparator) {
        if (page < 0 || pageSize <= 0) {
            return new FilteredPage<>(List.of(), 0);
        }
        if (comparator != null) {
            List<Entry<T>> matchingEntries = new ArrayList<>();
            for (Entry<T> entry : orderedEntries) {
                if (entry.active && predicate.test(entry.variant)) {
                    matchingEntries.add(entry);
                }
            }
            matchingEntries.sort((left, right) -> comparator.compare(left.variant, right.variant));
            long firstResult = (long) page * pageSize;
            if (firstResult >= matchingEntries.size()) {
                return new FilteredPage<>(List.of(), matchingEntries.size());
            }
            int available = (int) Math.min(pageSize, matchingEntries.size() - firstResult);
            List<StoredVariant<T>> result = new ArrayList<>(available);
            for (int offset = 0; offset < available; offset++) {
                Entry<T> entry = matchingEntries.get((int) firstResult + offset);
                result.add(new StoredVariant<>(copier.apply(entry.variant), entry.amount));
            }
            return new FilteredPage<>(List.copyOf(result), matchingEntries.size());
        }
        long firstResult = (long) page * pageSize;
        int matchingIndex = 0;
        List<StoredVariant<T>> result = new ArrayList<>(pageSize);
        for (Entry<T> entry : orderedEntries) {
            if (!entry.active || !predicate.test(entry.variant)) {
                continue;
            }
            if (matchingIndex >= firstResult && result.size() < pageSize) {
                result.add(new StoredVariant<>(copier.apply(entry.variant), entry.amount));
            }
            matchingIndex++;
        }
        return new FilteredPage<>(List.copyOf(result), matchingIndex);
    }

    public List<StoredVariant<T>> snapshot() {
        List<StoredVariant<T>> result = new ArrayList<>(activeRanks.total());
        for (Entry<T> entry : orderedEntries) {
            if (entry.active) {
                result.add(new StoredVariant<>(copier.apply(entry.variant), entry.amount));
            }
        }
        return List.copyOf(result);
    }

    public void forEach(BiConsumer<T, Long> consumer) {
        for (Entry<T> entry : orderedEntries) {
            if (entry.active) {
                consumer.accept(entry.variant, entry.amount);
            }
        }
    }

    public int pageCount(int pageSize) {
        if (pageSize <= 0) {
            throw new IllegalArgumentException("pageSize must be positive");
        }
        return Math.max(1, (int) ((activeRanks.total() + (long) pageSize - 1L) / pageSize));
    }

    public long totalAmount() {
        return totalAmount;
    }

    public int variantCount() {
        return activeRanks.total();
    }

    public IntegrityReport verifyIntegrity() {
        long calculatedTotal = 0L;
        int calculatedVariants = 0;
        for (Entry<T> entry : orderedEntries) {
            if (!entry.active) {
                continue;
            }
            if (entry.amount <= 0L) {
                return IntegrityReport.failure("non-positive entry amount", calculatedTotal, calculatedVariants);
            }
            if (calculatedTotal > Long.MAX_VALUE - entry.amount) {
                return IntegrityReport.failure("total amount overflow", calculatedTotal, calculatedVariants);
            }
            K key = keyExtractor.apply(entry.variant);
            Map<Integer, List<Entry<T>>> keyBuckets = entriesByKey.get(key);
            int variantHash = variantHasher.applyAsInt(entry.variant);
            List<Entry<T>> bucket = keyBuckets == null ? null : keyBuckets.get(variantHash);
            if (bucket == null || !bucket.contains(entry)) {
                return IntegrityReport.failure("ordered entry missing from key bucket", calculatedTotal, calculatedVariants);
            }
            int equivalentEntries = 0;
            for (Entry<T> candidate : bucket) {
                if (matcher.test(entry.variant, candidate.variant)) {
                    equivalentEntries++;
                }
            }
            if (equivalentEntries != 1) {
                return IntegrityReport.failure("duplicate equivalent variants", calculatedTotal, calculatedVariants);
            }
            calculatedTotal += entry.amount;
            calculatedVariants++;
        }

        for (Map<Integer, List<Entry<T>>> keyBuckets : entriesByKey.values()) {
            if (keyBuckets.isEmpty()) {
                return IntegrityReport.failure("empty key bucket index", calculatedTotal, calculatedVariants);
            }
            for (List<Entry<T>> bucket : keyBuckets.values()) {
                if (bucket.isEmpty()) {
                    return IntegrityReport.failure("empty variant hash bucket", calculatedTotal, calculatedVariants);
                }
                for (Entry<T> entry : bucket) {
                    if (!entry.active
                            || entry.orderIndex < 0
                            || entry.orderIndex >= orderedEntries.size()
                            || orderedEntries.get(entry.orderIndex) != entry) {
                        return IntegrityReport.failure("bucket entry missing from ordered index", calculatedTotal, calculatedVariants);
                    }
                }
            }
        }
        if (calculatedTotal != totalAmount) {
            return IntegrityReport.failure("cached total mismatch", calculatedTotal, calculatedVariants);
        }
        if (calculatedVariants != activeRanks.total()) {
            return IntegrityReport.failure("cached variant count mismatch", calculatedTotal, calculatedVariants);
        }
        if (activeRanks.total() != activeRanks.calculatedTotal()) {
            return IntegrityReport.failure("active rank index mismatch", calculatedTotal, calculatedVariants);
        }
        return IntegrityReport.success(calculatedTotal, calculatedVariants);
    }

    private Entry<T> findMatching(List<Entry<T>> entries, T candidate) {
        for (Entry<T> entry : entries) {
            if (matcher.test(entry.variant, candidate)) {
                return entry;
            }
        }
        return null;
    }

    private void removeEntry(
            K key,
            int variantHash,
            Map<Integer, List<Entry<T>>> keyBuckets,
            List<Entry<T>> bucket,
            Entry<T> entry
    ) {
        entry.active = false;
        activeRanks.deactivate(entry.orderIndex);
        bucket.remove(entry);
        if (bucket.isEmpty()) {
            keyBuckets.remove(variantHash);
        }
        if (keyBuckets.isEmpty()) {
            entriesByKey.remove(key);
        }
        compactOrderIndexIfNeeded();
    }

    private void compactOrderIndexIfNeeded() {
        int activeCount = activeRanks.total();
        if (activeCount == 0) {
            orderedEntries.clear();
            activeRanks.clear();
            return;
        }
        if (orderedEntries.size() < ORDER_COMPACTION_MINIMUM
                || orderedEntries.size() <= (long) activeCount * 2L) {
            return;
        }
        List<Entry<T>> compacted = new ArrayList<>(activeCount);
        for (Entry<T> entry : orderedEntries) {
            if (entry.active) {
                entry.orderIndex = compacted.size();
                compacted.add(entry);
            }
        }
        orderedEntries.clear();
        orderedEntries.addAll(compacted);
        activeRanks.rebuild(activeCount);
    }

    private static final class Entry<T> {
        private final T variant;
        private long amount;
        private int orderIndex;
        private boolean active = true;

        private Entry(T variant, long amount, int orderIndex) {
            this.variant = variant;
            this.amount = amount;
            this.orderIndex = orderIndex;
        }
    }

    private static final class ActiveRankIndex {
        private int[] tree = new int[16];
        private int size;
        private int total;

        private void append() {
            ensureCapacity(size + 1);
            size++;
            int rangeStart = size - Integer.lowestOneBit(size) + 1;
            tree[size] = 1 + prefixSum(size - 1) - prefixSum(rangeStart - 1);
            total++;
        }

        private void deactivate(int orderIndex) {
            for (int index = orderIndex + 1; index <= size; index += Integer.lowestOneBit(index)) {
                tree[index]--;
            }
            total--;
        }

        private int select(int rank) {
            if (rank < 0 || rank >= total) {
                throw new IndexOutOfBoundsException("active rank " + rank + " out of bounds for " + total);
            }
            int target = rank + 1;
            int index = 0;
            int accumulated = 0;
            for (int bit = Integer.highestOneBit(size); bit != 0; bit >>= 1) {
                int next = index + bit;
                if (next <= size && accumulated + tree[next] < target) {
                    index = next;
                    accumulated += tree[next];
                }
            }
            return index;
        }

        private int total() {
            return total;
        }

        private int calculatedTotal() {
            return prefixSum(size);
        }

        private void rebuild(int activeCount) {
            clear();
            ensureCapacity(activeCount);
            size = activeCount;
            total = activeCount;
            for (int index = 1; index <= activeCount; index++) {
                tree[index] = Integer.lowestOneBit(index);
            }
        }

        private void clear() {
            Arrays.fill(tree, 0);
            size = 0;
            total = 0;
        }

        private int prefixSum(int index) {
            int result = 0;
            for (int current = index; current > 0; current -= Integer.lowestOneBit(current)) {
                result += tree[current];
            }
            return result;
        }

        private void ensureCapacity(int requiredSize) {
            if (requiredSize < tree.length) {
                return;
            }
            int newLength = tree.length;
            while (newLength <= requiredSize) {
                newLength = Math.multiplyExact(newLength, 2);
            }
            tree = Arrays.copyOf(tree, newLength);
        }
    }

    public record StoredVariant<T>(T variant, long amount) {
    }

    public record FilteredPage<T>(List<StoredVariant<T>> variants, int totalVariants) {
        public int pageCount(int pageSize) {
            return Math.max(1, (int) ((totalVariants + (long) pageSize - 1L) / pageSize));
        }
    }

    public record Extraction<T>(T variant, long amount) {
        private static <T> Extraction<T> empty() {
            return new Extraction<>(null, 0L);
        }

        public boolean isEmpty() {
            return amount == 0L;
        }
    }

    public record IntegrityReport(boolean valid, String problem, long calculatedTotal, int calculatedVariants) {
        private static IntegrityReport success(long total, int variants) {
            return new IntegrityReport(true, "", total, variants);
        }

        private static IntegrityReport failure(String problem, long total, int variants) {
            return new IntegrityReport(false, problem, total, variants);
        }
    }
}
