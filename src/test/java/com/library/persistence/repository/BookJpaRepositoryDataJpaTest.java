package com.library.persistence.repository;

import com.library.persistence.entity.BookEntity;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@ActiveProfiles("test")
class BookJpaRepositoryDataJpaTest {

    @Autowired
    private BookJpaRepository repository;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("Empty database and empty/unknown lookup inputs return safe empty results without errors")
    void emptyDatabaseAndEmptyInputEdgeCases() {
        assertThat(repository.count()).isZero();
        assertThat(repository.findDistinctCategories()).isEmpty();
        assertThat(repository.sumTotalCopies()).isZero();
        assertThat(repository.sumAvailableCopies()).isZero();

        InventoryAggregate emptySummary = repository.aggregateInventoryByCategory(null);
        assertThat(emptySummary).isEqualTo(InventoryAggregate.empty());
        assertThat(emptySummary.distinctTitles()).isZero();
        assertThat(emptySummary.totalCopies()).isZero();
        assertThat(emptySummary.availableCopies()).isZero();

        assertThat(repository.aggregateInventoryByCategory("")).isEqualTo(InventoryAggregate.empty());
        assertThat(repository.findByNormalizedIsbn("")).isEmpty();
        assertThat(repository.findByNormalizedIsbn("9780134685991")).isEmpty();
        assertThat(repository.existsByNormalizedIsbn("9780134685991")).isFalse();

        Page<BookEntity> emptyPage = repository.searchCatalog(
            null, null, null, null, false, PageRequest.of(0, 20)
        );
        assertThat(emptyPage.isEmpty()).isTrue();
        assertThat(emptyPage.getTotalElements()).isZero();
    }

    @Test
    @DisplayName("Upfront entity validation rejects invalid ranges and ISBNs with clear messages")
    void upfrontValidationRejectsInvalidInputsWithClearMessages() {
        assertThatThrownBy(() -> new BookEntity(
            "invalid-isbn", "Clean Code", "Robert C. Martin", "Software", 2008, 5, 5
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Invalid ISBN format");

        assertThatThrownBy(() -> new BookEntity(
            "978-0-13-235088-4", "   ", "Robert C. Martin", "Software", 2008, 5, 5
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Book title");

        assertThatThrownBy(() -> new BookEntity(
            "978-0-13-235088-4", "Clean Code", "Robert C. Martin", "Software", 1399, 5, 5
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Publication year");

        assertThatThrownBy(() -> new BookEntity(
            "978-0-13-235088-4", "Clean Code", "Robert C. Martin", "Software", 2008, 3, 5
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Available copies (5) cannot exceed total copies (3)");
    }

    @Test
    @DisplayName("Normalized ISBN lookup matches formatted ISBN-10/ISBN-13 and enforces uniqueness")
    void normalizedIsbnLookupAndUniqueness() {
        BookEntity isbn10 = new BookEntity(
            "0-201-63361-x",
            "Design Patterns",
            "Erich Gamma",
            "Architecture",
            1994,
            4,
            2
        );
        repository.saveAndFlush(isbn10);
        entityManager.clear();

        Optional<BookEntity> found = repository.findByNormalizedIsbn("020163361X");
        assertThat(found).isPresent();
        assertThat(found.get().getTitle()).isEqualTo("Design Patterns");
        assertThat(found.get().getIsbnNormalized()).isEqualTo("020163361X");

        BookEntity duplicate = new BookEntity(
            "020163361X",
            "Design Patterns Duplicate",
            "Erich Gamma",
            "Architecture",
            1994,
            1,
            1
        );
        assertThatThrownBy(() -> repository.saveAndFlush(duplicate))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("Large dataset (3,000 rows) supports paged JPQL search, distinct categories, and accurate aggregates")
    void largeDatasetPagedJpqlAndAggregates() {
        final int totalRows = 3_000;
        final List<String> categories = List.of(
            "Algorithms", "Architecture", "Biology", "Databases", "Distributed Systems",
            "Economics", "History", "Mathematics", "Physics", "Security"
        );

        long expectedTotalCopies = 0L;
        long expectedAvailableCopies = 0L;
        long expectedArchitectureCount = 0L;
        long expectedArchitectureTotalCopies = 0L;
        long expectedArchitectureAvailableCopies = 0L;

        List<BookEntity> batch = new ArrayList<>(500);
        for (int i = 0; i < totalRows; i++) {
            String category = categories.get(i % categories.size());
            int year = 1950 + (i % 75);
            int totalCopies = 1 + (i % 10);
            int availableCopies = (i % 5 == 0) ? 0 : (i % totalCopies) + 1;
            if (availableCopies > totalCopies) {
                availableCopies = totalCopies;
            }

            // Generate valid formatted 13-digit ISBNs: 978-1-0000-XXXXX
            String rawIsbn = String.format("978-1-%04d-%05d", (i / 1000), i);
            String title = String.format("%s Compendium %04d", category, i);
            String author = String.format("Author %03d", i % 120);

            batch.add(new BookEntity(rawIsbn, title, author, category, year, totalCopies, availableCopies));

            expectedTotalCopies += totalCopies;
            expectedAvailableCopies += availableCopies;

            if ("Architecture".equals(category)) {
                expectedArchitectureCount++;
                expectedArchitectureTotalCopies += totalCopies;
                expectedArchitectureAvailableCopies += availableCopies;
            }

            if (batch.size() == 500) {
                repository.saveAllAndFlush(batch);
                entityManager.clear();
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            repository.saveAllAndFlush(batch);
            entityManager.clear();
        }

        assertThat(repository.count()).isEqualTo(totalRows);
        assertThat(repository.findDistinctCategories()).containsExactlyElementsOf(categories);
        assertThat(repository.sumTotalCopies()).isEqualTo(expectedTotalCopies);
        assertThat(repository.sumAvailableCopies()).isEqualTo(expectedAvailableCopies);

        InventoryAggregate archSummary = repository.aggregateInventoryByCategory("architecture");
        assertThat(archSummary.distinctTitles()).isEqualTo(expectedArchitectureCount);
        assertThat(archSummary.totalCopies()).isEqualTo(expectedArchitectureTotalCopies);
        assertThat(archSummary.availableCopies()).isEqualTo(expectedArchitectureAvailableCopies);

        // Paged full scan at middle and trailing page boundaries
        Page<BookEntity> pageZero = repository.searchCatalog(
            null, null, null, null, false,
            PageRequest.of(0, 50, Sort.by(Sort.Direction.ASC, "title"))
        );
        assertThat(pageZero.getTotalElements()).isEqualTo(3_000L);
        assertThat(pageZero.getTotalPages()).isEqualTo(60);
        assertThat(pageZero.getContent()).hasSize(50);

        Page<BookEntity> lastPage = repository.searchCatalog(
            null, null, null, null, false,
            PageRequest.of(59, 50, Sort.by(Sort.Direction.ASC, "title"))
        );
        assertThat(lastPage.getContent()).hasSize(50);
        assertThat(lastPage.isLast()).isTrue();

        // Multi-filter JPQL query with availability and year bounds
        Page<BookEntity> filtered = repository.searchCatalog(
            "Compendium",
            "Distributed Systems",
            2000,
            2024,
            true,
            PageRequest.of(0, 25, Sort.by(Sort.Direction.DESC, "publicationYear"))
        );
        assertThat(filtered.getTotalElements()).isPositive();
        assertThat(filtered.getContent()).allSatisfy(book -> {
            assertThat(book.getCategory()).isEqualTo("Distributed Systems");
            assertThat(book.getPublicationYear()).isBetween(2000, 2024);
            assertThat(book.getAvailableCopies()).isPositive();
        });

        // Direct indexed normalized ISBN lookup inside 3,000-row table
        Optional<BookEntity> tailBook = repository.findByNormalizedIsbn("9781000202875");
        assertThat(tailBook).isPresent();
        assertThat(tailBook.get().getTitle()).endsWith("2875");
    }
}
