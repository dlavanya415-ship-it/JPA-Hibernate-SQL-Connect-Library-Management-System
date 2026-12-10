package com.library.persistence.dto;

/**
 * Service/API DTO summarizing catalog inventory and utilization.
 */
public record CatalogInventoryDto(
    String categoryFilter,
    long distinctTitles,
    long totalCopies,
    long availableCopies,
    long checkedOutCopies,
    double availabilityRatePercent
) {

    public static CatalogInventoryDto empty(String categoryFilter) {
        return new CatalogInventoryDto(categoryFilter, 0L, 0L, 0L, 0L, 0.0);
    }
}
