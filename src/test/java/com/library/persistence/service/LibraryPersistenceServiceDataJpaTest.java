package com.library.persistence.service;

import com.library.persistence.repository.InventoryAggregate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
@Import(LibraryPersistenceService.class)
class LibraryPersistenceServiceDataJpaTest {

    @Autowired
    private LibraryPersistenceService service;

    @Test
    @DisplayName("Empty database returns safe non-null defaults across all read and delete operations")
    void emptyDatabaseSafeDefaults() {
        assertThat(service.listDistinctCategories()).isEmpty();
        assertThat(service.getInventorySummary(null)).isEqualTo(InventoryAggregate.empty());
        assertThat(service.findByIsbn(null)).isEmpty();
        assertThat(service.findByIsbn("   ")).isEmpty();
        assertThat(service.findByIsbn("9780134685991")).isEmpty();
        assertThat(service.deleteByIsbn("9780134685991")).isFalse();

        Page<BookRecord> page = service.searchBooks(null, null, null, null, null);
        assertThat(page).isNotNull();
        assertThat(page.isEmpty()).isTrue();
    }

    @Test
    @DisplayName("Wrong-type and out-of-range inputs are logged and safely rejected without crashing")
    void wrongTypeAndInvalidInputsDoNotCrash() {
        assertThat(service.saveBook(null)).isEmpty();

        // Wrong-type year ("twenty-twenty"), fractional double, boolean copies, nested map
        assertThat(service.saveBookFromRawInputs(
            "978-0-13-468599-1", "Effective Java", "Joshua Bloch", "Java",
            "twenty-twenty", 5, 5
        )).isEmpty();

        assertThat(service.saveBookFromRawInputs(
            "978-0-13-468599-1", "Effective Java", "Joshua Bloch", "Java",
            2018.5, 5, 5
        )).isEmpty();

        assertThat(service.saveBookFromRawInputs(
            "978-0-13-468599-1", "Effective Java", "Joshua Bloch", "Java",
            2018, Boolean.TRUE, 5
        )).isEmpty();

        assertThat(service.saveBookFromRawInputs(
            Map.of("bad", "type"), "Effective Java", "Joshua Bloch", "Java",
            2018, 5, 5
        )).isEmpty();

        // Numeric overflow and out-of-bounds domain values
        assertThat(service.saveBookFromRawInputs(
            "978-0-13-468599-1", "Effective Java", "Joshua Bloch", "Java",
            2018, Long.MAX_VALUE, 1
        )).isEmpty();

        assertThat(service.saveBook(new BookUpsertCommand(
            "978-0-13-468599-1", "Effective Java", "Joshua Bloch", "Java",
            1200, 5, 3
        ))).isEmpty();

        assertThat(service.saveBook(new BookUpsertCommand(
            "978-0-13-468599-1", "Effective Java", "Joshua Bloch", "Java",
            2018, 2, 10
        ))).isEmpty();

        assertThat(service.getInventorySummary(null)).isEqualTo(InventoryAggregate.empty());
    }

    @Test
    @DisplayName("Negative page numbers, oversized page requests, invalid sort columns, and inverted year ranges clamp safely")
    void paginationAndSortSanitization() {
        Optional<BookRecord> saved = service.saveBookFromRawInputs(
            "978-0-13-468599-1", "Effective Java", "Joshua Bloch", "Java",
            "2018", "10", "7"
        );
        assertThat(saved).isPresent();

        // Negative page, huge size, unsupported SQL-like sort column
        Page<BookRecord> sanitized = service.searchBooks(
            BookSearchCriteria.empty(),
            -5,
            99_999,
            "title; DROP TABLE books--",
            "desc"
        );
        assertThat(sanitized.getNumber()).isZero();
        assertThat(sanitized.getSize()).isEqualTo(200);
        assertThat(sanitized.getTotalElements()).isEqualTo(1L);

        // Inverted year range returns empty page cleanly
        Page<BookRecord> invertedRange = service.searchBooks(
            new BookSearchCriteria(null, null, 2024, 2000, false),
            0, 20, "title", "asc"
        );
        assertThat(invertedRange.isEmpty()).isTrue();
    }

    @Test
    @DisplayName("Bulk batching skips malformed entries and persists thousands of valid books cleanly")
    void bulkBatchingLargeDatasetAndLifecycleOperations() {
        List<BookUpsertCommand> commands = new ArrayList<>(2_205);
        commands.add(null);
        commands.add(new BookUpsertCommand("bad-isbn", "Broken", "Nobody", "Misc", 2020, 1, 1));
        commands.add(new BookUpsertCommand("978-0-00-000001-1", "TooManyAvail", "Auth", "Misc", 2020, 1, 9));

        for (int i = 0; i < 2_200; i++) {
            String isbn = String.format("978-2-%04d-%05d", i / 1000, i);
            commands.add(new BookUpsertCommand(
                isbn,
                String.format("Volume %04d", i),
                String.format("Author %02d", i % 25),
                (i % 2 == 0) ? "Engineering" : "Mathematics",
                1990 + (i % 35),
                5,
                3
            ));
        }

        int savedCount = service.saveAllInBatches(commands);
        assertThat(savedCount).isEqualTo(2_200);

        InventoryAggregate summary = service.getInventorySummary(null);
        assertThat(summary.distinctTitles()).isEqualTo(2_200L);
        assertThat(summary.totalCopies()).isEqualTo(11_000L);
        assertThat(summary.availableCopies()).isEqualTo(6_600L);

        String targetFormattedIsbn = "978-2-0001-01500";
        Optional<BookRecord> borrowed = service.adjustAvailableCopies(targetFormattedIsbn, -2);
        assertThat(borrowed).isPresent();
        assertThat(borrowed.get().availableCopies()).isEqualTo(1);

        // Over-borrowing is rejected cleanly without crashing
        assertThat(service.adjustAvailableCopies(targetFormattedIsbn, -5)).isEmpty();
        // Over-returning past totalCopies is rejected cleanly
        assertThat(service.adjustAvailableCopies(targetFormattedIsbn, 10)).isEmpty();

        assertThat(service.deleteByIsbn(targetFormattedIsbn)).isTrue();
        assertThat(service.findByIsbn(targetFormattedIsbn)).isEmpty();
    }
}
