package com.vermenia.dimensionalvault.storage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Iterator;
import java.util.function.BiPredicate;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;

public final class OrderedVariantStore<T, K> {
    private final Map<K, Map<Integer, List<Entry<T>>>> entriesByKey;
    private final LinkedHashSet<Entry<T>> orderedEntries = new LinkedHashSet<>();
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
            entry = new Entry<>(copier.apply(variant), accepted);
            bucket.add(entry);
            orderedEntries.add(entry);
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
        if (firstResult >= orderedEntries.size()) {
            return List.of();
        }
        Iterator<Entry<T>> iterator = orderedEntries.iterator();
        for (int skipped = 0; skipped < (int) firstResult; skipped++) {
            iterator.next();
        }
        List<StoredVariant<T>> result = new ArrayList<>(pageSize);
        while (iterator.hasNext() && result.size() < pageSize) {
            Entry<T> entry = iterator.next();
            result.add(new StoredVariant<>(copier.apply(entry.variant), entry.amount));
        }
        return List.copyOf(result);
    }

    public FilteredPage<T> filteredPage(int page, int pageSize, Predicate<T> predicate) {
        if (page < 0 || pageSize <= 0) {
            return new FilteredPage<>(List.of(), 0);
        }
        long firstResult = (long) page * pageSize;
        int matchingIndex = 0;
        List<StoredVariant<T>> result = new ArrayList<>(pageSize);
        for (Entry<T> entry : orderedEntries) {
            if (!predicate.test(entry.variant)) {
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
        return page(0, orderedEntries.size());
    }

    public void forEach(BiConsumer<T, Long> consumer) {
        for (Entry<T> entry : orderedEntries) {
            consumer.accept(entry.variant, entry.amount);
        }
    }

    public int pageCount(int pageSize) {
        if (pageSize <= 0) {
            throw new IllegalArgumentException("pageSize must be positive");
        }
        return Math.max(1, (int) ((orderedEntries.size() + (long) pageSize - 1L) / pageSize));
    }

    public long totalAmount() {
        return totalAmount;
    }

    public int variantCount() {
        return orderedEntries.size();
    }

    public IntegrityReport verifyIntegrity() {
        long calculatedTotal = 0L;
        int calculatedVariants = 0;
        for (Entry<T> entry : orderedEntries) {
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
                    if (!orderedEntries.contains(entry)) {
                        return IntegrityReport.failure("bucket entry missing from ordered index", calculatedTotal, calculatedVariants);
                    }
                }
            }
        }
        if (calculatedTotal != totalAmount) {
            return IntegrityReport.failure("cached total mismatch", calculatedTotal, calculatedVariants);
        }
        if (calculatedVariants != orderedEntries.size()) {
            return IntegrityReport.failure("cached variant count mismatch", calculatedTotal, calculatedVariants);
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
        orderedEntries.remove(entry);
        bucket.remove(entry);
        if (bucket.isEmpty()) {
            keyBuckets.remove(variantHash);
        }
        if (keyBuckets.isEmpty()) {
            entriesByKey.remove(key);
        }
    }

    private static final class Entry<T> {
        private final T variant;
        private long amount;

        private Entry(T variant, long amount) {
            this.variant = variant;
            this.amount = amount;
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
