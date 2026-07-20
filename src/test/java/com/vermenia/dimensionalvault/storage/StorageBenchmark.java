package com.vermenia.dimensionalvault.storage;

public final class StorageBenchmark {
    private static final int VARIANT_COUNT = 100_000;
    private static final int ITEM_BUCKETS = 1;

    private StorageBenchmark() {
    }

    public static void main(String[] arguments) {
        OrderedVariantStore<Variant, Integer> store = new OrderedVariantStore<>(
                false,
                Variant::item,
                Variant::hashCode,
                Variant::equals,
                variant -> variant
        );

        long insertStart = System.nanoTime();
        for (int index = 0; index < VARIANT_COUNT; index++) {
            store.insert(new Variant(index % ITEM_BUCKETS, index), 64L);
        }
        long insertNanos = System.nanoTime() - insertStart;

        long browseStart = System.nanoTime();
        long browseChecksum = 0L;
        int lastPage = (VARIANT_COUNT - 1) / 45;
        for (int sample = 0; sample < 200; sample++) {
            int page = (int) ((long) sample * lastPage / 199L);
            browseChecksum += store.page(page, 45).size();
        }
        long browseNanos = System.nanoTime() - browseStart;

        long pageStart = System.nanoTime();
        long pageChecksum = 0L;
        for (int page = 0; page < 200; page++) {
            OrderedVariantStore.FilteredPage<Variant> result = store.filteredPage(
                    page,
                    45,
                    variant -> (variant.components() & 1) == 0
            );
            pageChecksum += result.variants().size() + result.totalVariants();
        }
        long pageNanos = System.nanoTime() - pageStart;

        long extractStart = System.nanoTime();
        for (int index = 0; index < VARIANT_COUNT; index += 2) {
            store.extract(new Variant(index % ITEM_BUCKETS, index), 32L);
        }
        long extractNanos = System.nanoTime() - extractStart;

        OrderedVariantStore.IntegrityReport report = store.verifyIntegrity();
        if (!report.valid() || browseChecksum == 0L || pageChecksum == 0L) {
            throw new AssertionError("benchmark detected an invalid store: " + report.problem());
        }
        System.out.printf(
                "Storage benchmark: %,d same-item variants | insert %.2f ms | 200 spread pages %.2f ms | 200 filtered pages %.2f ms | %,d extracts %.2f ms%n",
                VARIANT_COUNT,
                insertNanos / 1_000_000.0,
                browseNanos / 1_000_000.0,
                pageNanos / 1_000_000.0,
                VARIANT_COUNT / 2,
                extractNanos / 1_000_000.0
        );
    }

    private record Variant(int item, int components) {
    }
}
