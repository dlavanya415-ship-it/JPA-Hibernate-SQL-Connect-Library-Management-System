package com.library.persistence.service;

import com.library.persistence.entity.BookEntity;

import java.time.Instant;

/**
 * Immutable read projection returned by {@link LibraryPersistenceService}.
 */
public record BookRecord(
    Long id,
    String isbnRaw,
    String isbnNormalized,
    String title,
    String author,
    String category,
    int publicationYear,
    int totalCopies,
    int availableCopies,
    Instant createdAt,
    Instant updatedAt
) {

    public static BookRecord fromEntity(BookEntity entity) {
        return new BookRecord(
            entity.getId(),
            entity.getIsbnRaw(),
            entity.getIsbnNormalized(),
            entity.getTitle(),
            entity.getAuthor(),
            entity.getCategory(),
            entity.getPublicationYear(),
            entity.getTotalCopies(),
            entity.getAvailableCopies(),
            entity.getCreatedAt(),
            entity.getUpdatedAt()
        );
    }
}
