package com.library.persistence.service;

/**
 * Command payload for creating or updating a book in the catalog.
 */
public record BookUpsertCommand(
    String isbn,
    String title,
    String author,
    String category,
    Integer publicationYear,
    Integer totalCopies,
    Integer availableCopies
) {
}
