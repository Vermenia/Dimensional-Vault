package com.vermenia.dimensionalvault.storage;

import java.util.UUID;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

public final class StorageVaultSelfTest {
    private StorageVaultSelfTest() {
    }

    public static void main(String[] arguments) {
        mergesEquivalentVariants();
        separatesVariantsWithinOneKey();
        extractsExactVariantAndAmount();
        paginatesInStableInsertionOrder();
        paginatesDeepAfterHeavyRemoval();
        filtersWithoutCopyingUnmatchedVariants();
        sortsFilteredPagesWithoutChangingInsertionOrder();
        supportsSequentialPipeSearch();
        preservesOldestVariantExtractionOrder();
        supportsCountsBeyondIntegerRange();
        enforcesExactTotalCapacity();
        createsStableIsolatedDataFileNames();
        createsSafeTransferPackageFileNames();
        enforcesOwnerAndPublicAccessRules();
        verifiesHealthyIndexIntegrity();
        handlesVariantHashCollisions();
        matchesRandomizedReferenceModel();
    }

    private static void mergesEquivalentVariants() {
        OrderedVariantStore<Variant, String> store = createStore();
        store.insert(new Variant("stone", "default"), 32L);
        store.insert(new Variant("stone", "default"), 16L);

        require(store.totalAmount() == 48L, "equivalent item counts must merge");
        require(store.variantCount() == 1, "equivalent variants must share one entry");
    }

    private static void separatesVariantsWithinOneKey() {
        OrderedVariantStore<Variant, String> store = createStore();
        store.insert(new Variant("diamond", "default"), 1L);
        store.insert(new Variant("diamond", "named"), 1L);

        require(store.variantCount() == 2, "different components must create distinct variants");
    }

    private static void extractsExactVariantAndAmount() {
        OrderedVariantStore<Variant, String> store = createStore();
        Variant selected = new Variant("iron_ingot", "selected");
        store.insert(new Variant("iron_ingot", "default"), 20L);
        store.insert(selected, 12L);

        OrderedVariantStore.Extraction<Variant> extraction = store.extract(selected, 5L);
        require(extraction.amount() == 5L, "exact extraction must respect requested amount");
        require(extraction.variant().equals(selected), "exact extraction must preserve variant data");
        require(store.totalAmount() == 27L, "extraction must update total count");
    }

    private static void paginatesInStableInsertionOrder() {
        OrderedVariantStore<Variant, String> store = createStore();
        store.insert(new Variant("stone", "default"), 1L);
        store.insert(new Variant("dirt", "default"), 1L);
        store.insert(new Variant("gravel", "default"), 1L);

        require(store.pageCount(2) == 2, "page count must round up");
        require(store.page(0, 2).get(0).variant().item().equals("stone"), "first page must preserve insertion order");
        require(store.page(1, 2).get(0).variant().item().equals("gravel"), "second page must start at the correct offset");
    }

    private static void paginatesDeepAfterHeavyRemoval() {
        OrderedVariantStore<Variant, String> store = createStore();
        int variantCount = 20_000;
        for (int index = 0; index < variantCount; index++) {
            store.insert(new Variant("item_" + index, "default"), 1L);
        }
        for (int index = 0; index < 15_000; index++) {
            store.extract(new Variant("item_" + index, "default"), 1L);
        }

        int pageSize = 37;
        int page = 100;
        var deepPage = store.page(page, pageSize);
        require(deepPage.size() == pageSize, "deep pages must remain full after heavy removal");
        require(
                deepPage.getFirst().variant().item().equals("item_" + (15_000 + page * pageSize)),
                "deep pages must select the correct active insertion rank"
        );
        require(store.verifyIntegrity().valid(), "deep-page rank index must remain internally consistent");
    }

    private static void supportsCountsBeyondIntegerRange() {
        OrderedVariantStore<Variant, String> store = createStore();
        long amount = (long) Integer.MAX_VALUE + 42L;
        store.insert(new Variant("cobblestone", "default"), amount);

        require(store.snapshot().getFirst().amount() == amount, "stored amounts must retain 64-bit precision");
        require(store.totalAmount() == amount, "total count must retain 64-bit precision");
    }

    private static void filtersWithoutCopyingUnmatchedVariants() {
        OrderedVariantStore<Variant, String> store = createStore();
        store.insert(new Variant("stone", "default"), 1L);
        store.insert(new Variant("dirt", "default"), 1L);
        store.insert(new Variant("stone", "named"), 1L);

        OrderedVariantStore.FilteredPage<Variant> result = store.filteredPage(
                1,
                1,
                variant -> variant.item().equals("stone")
        );
        require(result.totalVariants() == 2, "filter must count all matching variants");
        require(result.variants().getFirst().variant().components().equals("named"), "filtered pages must preserve matching order");
    }

    private static void sortsFilteredPagesWithoutChangingInsertionOrder() {
        OrderedVariantStore<Variant, String> store = createStore();
        Variant firstAlpha = new Variant("alpha", "first");
        Variant secondAlpha = new Variant("alpha", "second");
        store.insert(new Variant("zinc", "default"), 1L);
        store.insert(firstAlpha, 1L);
        store.insert(new Variant("mango", "default"), 1L);
        store.insert(secondAlpha, 1L);
        store.insert(new Variant("banana", "default"), 1L);

        var firstPage = store.filteredPage(0, 2, ignored -> true, Comparator.comparing(Variant::item));
        var secondPage = store.filteredPage(1, 2, ignored -> true, Comparator.comparing(Variant::item));
        var thirdPage = store.filteredPage(2, 2, ignored -> true, Comparator.comparing(Variant::item));

        require(firstPage.pageCount(2) == 3, "sorted filtering must retain the complete page count");
        require(firstPage.variants().get(0).variant().equals(firstAlpha), "sorted entries must begin with the first name");
        require(firstPage.variants().get(1).variant().equals(secondAlpha), "equal names must retain insertion order");
        require(secondPage.variants().get(0).variant().item().equals("banana"), "sorted pages must continue globally");
        require(thirdPage.variants().getFirst().variant().item().equals("zinc"), "sorted last page must contain the final name");
        require(store.page(0, 1).getFirst().variant().item().equals("zinc"), "sorting a view must not change insertion order");
    }

    private static void supportsSequentialPipeSearch() {
        String[] filters = StorageSearch.tokens(" wood || haha | ");
        require(filters.length == 2, "pipe search must ignore empty filters");
        require(filters[0].equals("wood") && filters[1].equals("haha"), "pipe search must preserve filter order");
        require(
                StorageSearch.containsAllTokens("large wood haha", filters),
                "text containing every pipe filter must match"
        );
        require(
                !StorageSearch.containsAllTokens("wood", filters),
                "text missing a later pipe filter must not match"
        );
    }

    private static void enforcesExactTotalCapacity() {
        OrderedVariantStore<Variant, String> store = createStore();
        long firstAccepted = store.insert(new Variant("stone", "default"), Long.MAX_VALUE - 5L);
        long secondAccepted = store.insert(new Variant("dirt", "default"), 10L);
        long rejected = store.insert(new Variant("gravel", "default"), 1L);

        require(firstAccepted == Long.MAX_VALUE - 5L, "initial large insertion must remain exact");
        require(secondAccepted == 5L, "final insertion must be capped by total capacity");
        require(rejected == 0L, "full stores must reject additional items");
        require(store.totalAmount() == Long.MAX_VALUE, "total amount must never overflow");
    }

    private static void preservesOldestVariantExtractionOrder() {
        OrderedVariantStore<Variant, String> store = createStore();
        Variant first = new Variant("stone", "default");
        Variant second = new Variant("dirt", "default");
        store.insert(first, 2L);
        store.insert(second, 1L);

        store.extract(first, 1L);
        require(store.page(0, 1).getFirst().variant().equals(first), "partially extracted variants must keep their order");
        store.extract(first, 1L);
        require(store.page(0, 1).getFirst().variant().equals(second), "exhausted variants must reveal the next oldest entry");
    }

    private static void createsStableIsolatedDataFileNames() {
        UUID first = UUID.fromString("00112233-4455-6677-8899-aabbccddeeff");
        UUID second = UUID.fromString("00112233-4455-6677-8899-aabbccddee00");
        String firstName = VaultDataFormat.dedicatedFileName(first);

        require(firstName.equals("dimensionalvault_vault_00112233445566778899aabbccddeeff"), "vault file names must be stable");
        require(!firstName.equals(VaultDataFormat.dedicatedFileName(second)), "different UUIDs must use isolated files");
        require(!firstName.contains("-"), "vault file names must avoid path-significant separators");
    }

    private static void createsSafeTransferPackageFileNames() {
        UUID storageId = UUID.fromString("00112233-4455-6677-8899-aabbccddeeff");
        String fileName = VaultTransferManager.packageFileName(storageId);

        require(
                fileName.equals("vault-00112233-4455-6677-8899-aabbccddeeff.dat"),
                "transfer package file names must be stable"
        );
        require(!fileName.contains("..") && !fileName.contains("/") && !fileName.contains("\\"),
                "transfer package file names must remain one safe path segment");
    }

    private static void enforcesOwnerAndPublicAccessRules() {
        UUID owner = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID guest = UUID.fromString("22222222-2222-2222-2222-222222222222");
        VaultAccess unowned = VaultAccess.unowned();
        require(unowned.canAccess(guest), "unowned vaults must be claimable");

        VaultAccess claimed = unowned.claim(owner);
        require(claimed.canAccess(owner), "owners must access private vaults");
        require(!claimed.canAccess(guest), "guests must not access private vaults");
        require(claimed.canManage(owner) && !claimed.canManage(guest), "only owners may manage access");
        require(claimed.claim(guest).ownerId().equals(owner), "ownership must be first-claim wins");

        VaultAccess shared = claimed.withMode(VaultAccess.AccessMode.PUBLIC);
        require(shared.canAccess(guest), "public vaults must allow linked-ring guests");
        require(shared.mode().toggled() == VaultAccess.AccessMode.PRIVATE, "access mode toggles must be reversible");
        VaultAccess transferred = shared.transferTo(guest);
        require(transferred.ownerId().equals(guest), "ownership transfer must select the new owner");
        require(transferred.mode() == VaultAccess.AccessMode.PRIVATE, "ownership transfer must reset access to private");
    }

    private static void verifiesHealthyIndexIntegrity() {
        OrderedVariantStore<Variant, String> store = createStore();
        store.insert(new Variant("stone", "default"), 40L);
        store.insert(new Variant("stone", "named"), 2L);
        store.insert(new Variant("dirt", "default"), 3L);
        store.extract(new Variant("stone", "default"), 5L);

        OrderedVariantStore.IntegrityReport report = store.verifyIntegrity();
        require(report.valid(), "normal storage operations must preserve all index invariants");
        require(report.calculatedTotal() == 40L, "integrity audit must calculate the exact total");
        require(report.calculatedVariants() == 3, "integrity audit must calculate the exact variant count");
    }

    private static void handlesVariantHashCollisions() {
        OrderedVariantStore<Variant, String> store = new OrderedVariantStore<>(
                false,
                Variant::item,
                ignored -> 7,
                Variant::equals,
                variant -> variant
        );
        Variant first = new Variant("potion", "healing");
        Variant second = new Variant("potion", "strength");
        store.insert(first, 8L);
        store.insert(second, 5L);

        require(store.extract(second, 3L).amount() == 3L, "hash collisions must still extract the exact variant");
        require(store.snapshot().getFirst().variant().equals(first), "hash collisions must preserve global order");
        require(store.verifyIntegrity().valid(), "hash collisions must preserve all indexes");
    }

    private static void matchesRandomizedReferenceModel() {
        OrderedVariantStore<Variant, String> store = createStore();
        Map<Variant, Long> reference = new LinkedHashMap<>();
        Random random = new Random(0x5EEDC0DEL);
        for (int operation = 0; operation < 50_000; operation++) {
            Variant variant = new Variant("item_" + random.nextInt(8), "component_" + random.nextInt(128));
            long amount = random.nextInt(64) + 1L;
            if (random.nextBoolean()) {
                long inserted = store.insert(variant, amount);
                reference.merge(variant, inserted, Long::sum);
            } else {
                long expected = Math.min(reference.getOrDefault(variant, 0L), amount);
                OrderedVariantStore.Extraction<Variant> extraction = store.extract(variant, amount);
                require(extraction.amount() == expected, "random extraction amount must match reference model");
                if (expected > 0L) {
                    long remaining = reference.get(variant) - expected;
                    if (remaining == 0L) {
                        reference.remove(variant);
                    } else {
                        reference.put(variant, remaining);
                    }
                }
            }
            if (operation % 250 == 0) {
                assertMatchesReference(store, reference);
            }
        }
        assertMatchesReference(store, reference);
    }

    private static void assertMatchesReference(OrderedVariantStore<Variant, String> store, Map<Variant, Long> reference) {
        var snapshot = store.snapshot();
        require(snapshot.size() == reference.size(), "random model variant count must match");
        long expectedTotal = 0L;
        int index = 0;
        for (Map.Entry<Variant, Long> entry : reference.entrySet()) {
            require(snapshot.get(index).variant().equals(entry.getKey()), "random model order must match");
            require(snapshot.get(index).amount() == entry.getValue(), "random model amount must match");
            expectedTotal += entry.getValue();
            index++;
        }
        require(store.totalAmount() == expectedTotal, "random model total must match");
        require(store.verifyIntegrity().valid(), "random operations must preserve all indexes");
    }

    private static OrderedVariantStore<Variant, String> createStore() {
        return new OrderedVariantStore<>(false, Variant::item, Variant::hashCode, Variant::equals, variant -> variant);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private record Variant(String item, String components) {
    }
}
