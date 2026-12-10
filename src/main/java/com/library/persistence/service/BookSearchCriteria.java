package com.library.persistence.service;

/**
 * Optional filter parameters for catalog search queries.
 */
public record BookSearchCriteria(
    String keyword,
    String category,
    Integer minYear,
    Integer maxYear,
    boolean onlyAvailable
) {

    public static BookSearchCriteria empty() {
        return new BookSearchCriteria(null, null, null, null, false);
    }
}
