package com.library.persistence.dto;

import java.time.Instant;

/**
 * Service/API DTO representing a cataloged book without exposing JPA entities.
 */
public record BookDto(
    Long id,
    String isbnRaw,
    String isbnNormalized,
    String title,
    String author,
    String category,
    int publicationYear,
    int totalCopies,
    int availableCopies,
    int checkedOutCopies,
    boolean available,
    Instant createdAt,
    Instant updatedAt
) {
}
