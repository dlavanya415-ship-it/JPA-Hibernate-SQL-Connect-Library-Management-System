package com.library.persistence.repository;

/**
 * Projection record returned by JPQL aggregate copy queries.
 */
public record InventoryAggregate(long distinctTitles, long totalCopies, long availableCopies) {

    public InventoryAggregate(Long distinctTitles, Long totalCopies, Long availableCopies) {
        this(
            distinctTitles != null ? distinctTitles : 0L,
            totalCopies != null ? totalCopies : 0L,
            availableCopies != null ? availableCopies : 0L
        );
    }

    public static InventoryAggregate empty() {
        return new InventoryAggregate(0L, 0L, 0L);
    }

    public long checkedOutCopies() {
        return Math.max(0L, totalCopies - availableCopies);
    }
}
