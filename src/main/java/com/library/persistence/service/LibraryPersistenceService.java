package com.library.persistence.service;

import com.library.persistence.config.LibraryPersistenceProperties;
import com.library.persistence.entity.BookEntity;
import com.library.persistence.repository.BookJpaRepository;
import com.library.persistence.repository.InventoryAggregate;
import jakarta.persistence.PersistenceException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Fault-tolerant service layer wrapping {@link BookJpaRepository}.
 * <p>
 * Performs upfront field/type/range checks using externalized {@link LibraryPersistenceProperties},
 * executes multi-step writes inside explicit {@link TransactionTemplate} boundaries when available,
 * logs validation, type-mismatch, and {@link DataAccessException} failures via SLF4J/Logback,
 * and always returns safe defaults instead of propagating unhandled persistence exceptions.
 */
@Service
public class LibraryPersistenceService {

    private static final Logger log = LoggerFactory.getLogger(LibraryPersistenceService.class);

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
        "id",
        "title",
        "author",
        "category",
        "publicationYear",
        "totalCopies",
        "availableCopies",
        "isbnNormalized"
    );

    private final BookJpaRepository bookRepository;
    private final LibraryPersistenceProperties properties;
    private final TransactionTemplate transactionTemplate;

    public LibraryPersistenceService(
        BookJpaRepository bookRepository,
        LibraryPersistenceProperties properties,
        ObjectProvider<PlatformTransactionManager> transactionManagerProvider
    ) {
        this.bookRepository = Objects.requireNonNull(bookRepository, "bookRepository must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        PlatformTransactionManager txManager = transactionManagerProvider.getIfAvailable();
        this.transactionTemplate = txManager != null ? new TransactionTemplate(txManager) : null;
    }

    /**
     * Upserts a book by normalized ISBN. Validates all fields and configured ranges upfront.
     *
     * @return saved {@link BookRecord}, or {@link Optional#empty()} if invalid or a DB failure occurs
     */
    public Optional<BookRecord> saveBook(BookUpsertCommand command) {
        if (command == null) {
            log.warn("Rejected saveBook request: command payload is null.");
            return Optional.empty();
        }

        BookEntity validatedCandidate;
        try {
            validatedCandidate = validateAndBuildEntity(command);
        } catch (IllegalArgumentException ex) {
            log.warn("Validation failed while preparing book '{}': {}", safeText(command.title()), ex.getMessage());
            return Optional.empty();
        }

        try {
            BookEntity saved = executeInTransaction(() -> upsertValidatedEntity(validatedCandidate));
            return Optional.ofNullable(saved).map(BookRecord::fromEntity);
        } catch (IllegalArgumentException | ConstraintViolationException ex) {
            log.warn("Constraint validation rejected book with ISBN '{}': {}",
                validatedCandidate.getIsbnNormalized(), ex.getMessage());
            return Optional.empty();
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Database failure saving book with ISBN '{}': {}",
                validatedCandidate.getIsbnNormalized(), ex.getMessage(), ex);
            return Optional.empty();
        }
    }

    /**
     * Accepts untyped / loosely-typed inputs (e.g., from raw JSON maps or CSV rows),
     * safely coerces types without throwing {@link ClassCastException} or {@link NumberFormatException},
     * and delegates to {@link #saveBook(BookUpsertCommand)}.
     */
    public Optional<BookRecord> saveBookFromRawInputs(
        Object rawIsbn,
        Object rawTitle,
        Object rawAuthor,
        Object rawCategory,
        Object rawPublicationYear,
        Object rawTotalCopies,
        Object rawAvailableCopies
    ) {
        String isbn = coerceString(rawIsbn, "isbn");
        String title = coerceString(rawTitle, "title");
        String author = coerceString(rawAuthor, "author");
        String category = coerceString(rawCategory, "category");
        Integer publicationYear = coerceInteger(rawPublicationYear, "publicationYear");
        Integer totalCopies = coerceInteger(rawTotalCopies, "totalCopies");
        Integer availableCopies = coerceInteger(rawAvailableCopies, "availableCopies");

        if (isbn == null || title == null || author == null || category == null
            || publicationYear == null || totalCopies == null || availableCopies == null) {
            log.warn("Rejected raw book input due to missing or wrong-type fields.");
            return Optional.empty();
        }

        return saveBook(new BookUpsertCommand(
            isbn,
            title,
            author,
            category,
            publicationYear,
            totalCopies,
            availableCopies
        ));
    }

    /**
     * Persists a list of books in bounded chunks controlled by {@code library.persistence.max-bulk-batch-size}.
     * Invalid entries are skipped and logged; database errors abort gracefully returning the count persisted so far.
     */
    public int saveAllInBatches(List<BookUpsertCommand> commands) {
        if (commands == null || commands.isEmpty()) {
            log.info("Skipping bulk save: command list is empty.");
            return 0;
        }

        List<BookEntity> validEntities = new ArrayList<>(commands.size());
        for (int i = 0; i < commands.size(); i++) {
            BookUpsertCommand cmd = commands.get(i);
            if (cmd == null) {
                log.warn("Skipping null command at bulk index {}.", i);
                continue;
            }
            try {
                validEntities.add(validateAndBuildEntity(cmd));
            } catch (IllegalArgumentException ex) {
                log.warn("Skipping invalid bulk book at index {} (ISBN '{}'): {}",
                    i, safeText(cmd.isbn()), ex.getMessage());
            }
        }

        if (validEntities.isEmpty()) {
            return 0;
        }

        int batchSize = Math.max(1, properties.getMaxBulkBatchSize());
        int totalSaved = 0;

        for (int start = 0; start < validEntities.size(); start += batchSize) {
            int end = Math.min(start + batchSize, validEntities.size());
            List<BookEntity> chunk = validEntities.subList(start, end);
            try {
                List<BookEntity> persisted = executeInTransaction(() -> bookRepository.saveAllAndFlush(chunk));
                if (persisted != null) {
                    totalSaved += persisted.size();
                }
            } catch (ConstraintViolationException | IllegalArgumentException ex) {
                log.warn("Validation failure in bulk chunk [{}, {}): {}", start, end, ex.getMessage());
            } catch (DataAccessException | PersistenceException | TransactionException ex) {
                log.error("Database failure in bulk chunk [{}, {}): {}", start, end, ex.getMessage(), ex);
                break;
            }
        }

        return totalSaved;
    }

    /**
     * Finds a book by raw or formatted ISBN (hyphens/spaces ignored).
     * Returns {@link Optional#empty()} for null, blank, malformed ISBNs, or DB errors.
     */
    public Optional<BookRecord> findByIsbn(String rawIsbn) {
        String normalized = BookEntity.normalizeIsbnOrNull(rawIsbn);
        if (normalized == null) {
            log.warn("Ignored ISBN lookup with blank or malformed ISBN '{}'.", safeText(rawIsbn));
            return Optional.empty();
        }

        try {
            return bookRepository.findByNormalizedIsbn(normalized).map(BookRecord::fromEntity);
        } catch (DataAccessException | PersistenceException ex) {
            log.error("Database failure looking up ISBN '{}': {}", normalized, ex.getMessage(), ex);
            return Optional.empty();
        }
    }

    /**
     * Searches the catalog with sanitized pagination, whitelisted sort field, and optional filters.
     * Never throws on negative page numbers, oversized page requests, invalid sort columns, or DB outages.
     */
    public Page<BookRecord> searchBooks(
        BookSearchCriteria criteria,
        Integer page,
        Integer size,
        String sortBy,
        String sortDirection
    ) {
        BookSearchCriteria safeCriteria = criteria != null ? criteria : BookSearchCriteria.empty();

        int safePage = (page == null || page < 0) ? 0 : page;
        int requestedSize = (size == null || size <= 0) ? properties.getDefaultPageSize() : size;
        int safeSize = Math.min(requestedSize, properties.getMaxPageSize());

        if (page != null && page < 0) {
            log.warn("Negative page index {} clamped to 0.", page);
        }
        if (size != null && (size <= 0 || size > properties.getMaxPageSize())) {
            log.warn("Requested page size {} adjusted to {} (configured max {}).",
                size, safeSize, properties.getMaxPageSize());
        }

        String safeSortField = resolveSafeSortField(sortBy);
        Sort.Direction direction = "desc".equalsIgnoreCase(safeText(sortDirection))
            ? Sort.Direction.DESC
            : Sort.Direction.ASC;

        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(direction, safeSortField));

        Integer minYear = safeCriteria.minYear();
        Integer maxYear = safeCriteria.maxYear();
        if (minYear != null && maxYear != null && minYear > maxYear) {
            log.warn("Invalid search year range: minYear ({}) > maxYear ({}). Returning empty page.", minYear, maxYear);
            return Page.empty(pageable);
        }

        String keyword = normalizeFilterText(safeCriteria.keyword());
        String category = normalizeFilterText(safeCriteria.category());

        try {
            return bookRepository
                .searchCatalog(keyword, category, minYear, maxYear, safeCriteria.onlyAvailable(), pageable)
                .map(BookRecord::fromEntity);
        } catch (DataAccessException | PersistenceException ex) {
            log.error("Database failure executing catalog search (page={}, size={}): {}",
                safePage, safeSize, ex.getMessage(), ex);
            return Page.empty(pageable);
        }
    }

    /**
     * Lists distinct categories in ascending order. Returns an empty list if DB is empty or unavailable.
     */
    public List<String> listDistinctCategories() {
        try {
            List<String> categories = bookRepository.findDistinctCategories();
            return categories != null ? List.copyOf(categories) : List.of();
        } catch (DataAccessException | PersistenceException ex) {
            log.error("Database failure fetching distinct categories: {}", ex.getMessage(), ex);
            return List.of();
        }
    }

    /**
     * Computes aggregate copy counts (optional category filter). Never returns null.
     */
    public InventoryAggregate getInventorySummary(String category) {
        String normalizedCategory = normalizeFilterText(category);
        try {
            InventoryAggregate aggregate = bookRepository.aggregateInventoryByCategory(normalizedCategory);
            return aggregate != null ? aggregate : InventoryAggregate.empty();
        } catch (DataAccessException | PersistenceException ex) {
            log.error("Database failure aggregating inventory for category '{}': {}",
                normalizedCategory, ex.getMessage(), ex);
            return InventoryAggregate.empty();
        }
    }

    /**
     * Atomically borrows (negative delta) or returns (positive delta) copies for a given ISBN.
     * Prevents negative availability or exceeding total copies.
     */
    public Optional<BookRecord> adjustAvailableCopies(String rawIsbn, int delta) {
        String normalized = BookEntity.normalizeIsbnOrNull(rawIsbn);
        if (normalized == null) {
            log.warn("Rejected copy adjustment for invalid ISBN '{}'.", safeText(rawIsbn));
            return Optional.empty();
        }
        if (delta == 0) {
            return findByIsbn(normalized);
        }

        try {
            BookEntity updated = executeInTransaction(() -> {
                Optional<BookEntity> existingOpt = bookRepository.findByNormalizedIsbn(normalized);
                if (existingOpt.isEmpty()) {
                    log.warn("Cannot adjust copies: ISBN '{}' not found.", normalized);
                    return null;
                }
                BookEntity entity = existingOpt.get();
                int nextAvailable = entity.getAvailableCopies() + delta;
                if (nextAvailable < 0) {
                    log.warn("Insufficient available copies for ISBN '{}': available={}, requestedDelta={}.",
                        normalized, entity.getAvailableCopies(), delta);
                    return null;
                }
                if (nextAvailable > entity.getTotalCopies()) {
                    log.warn("Copy adjustment for ISBN '{}' would exceed totalCopies ({}): nextAvailable={}.",
                        normalized, entity.getTotalCopies(), nextAvailable);
                    return null;
                }
                entity.setAvailableCopies(nextAvailable);
                return bookRepository.saveAndFlush(entity);
            });
            return Optional.ofNullable(updated).map(BookRecord::fromEntity);
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Database failure adjusting copies for ISBN '{}' by {}: {}",
                normalized, delta, ex.getMessage(), ex);
            return Optional.empty();
        }
    }

    /**
     * Deletes a book by raw or normalized ISBN. Returns {@code true} only if a row was removed.
     */
    public boolean deleteByIsbn(String rawIsbn) {
        String normalized = BookEntity.normalizeIsbnOrNull(rawIsbn);
        if (normalized == null) {
            log.warn("Rejected deleteByIsbn for blank or invalid ISBN '{}'.", safeText(rawIsbn));
            return false;
        }

        try {
            Integer deleted = executeInTransaction(() -> bookRepository.deleteByNormalizedIsbn(normalized));
            return deleted != null && deleted > 0;
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Database failure deleting ISBN '{}': {}", normalized, ex.getMessage(), ex);
            return false;
        }
    }

    private BookEntity upsertValidatedEntity(BookEntity candidate) {
        Optional<BookEntity> existingOpt = bookRepository.findByNormalizedIsbn(candidate.getIsbnNormalized());
        if (existingOpt.isPresent()) {
            BookEntity existing = existingOpt.get();
            existing.setIsbnRaw(candidate.getIsbnRaw());
            existing.setTitle(candidate.getTitle());
            existing.setAuthor(candidate.getAuthor());
            existing.setCategory(candidate.getCategory());
            existing.setPublicationYear(candidate.getPublicationYear());
            existing.setTotalCopies(candidate.getTotalCopies());
            existing.setAvailableCopies(candidate.getAvailableCopies());
            return bookRepository.saveAndFlush(existing);
        }
        return bookRepository.saveAndFlush(candidate);
    }

    private BookEntity validateAndBuildEntity(BookUpsertCommand command) {
        if (command.publicationYear() == null) {
            throw new IllegalArgumentException("Publication year is required.");
        }
        int year = command.publicationYear();
        if (year < properties.getMinPublicationYear() || year > properties.getMaxPublicationYear()) {
            throw new IllegalArgumentException(
                "Publication year " + year + " must be between "
                    + properties.getMinPublicationYear() + " and " + properties.getMaxPublicationYear() + "."
            );
        }

        if (command.totalCopies() == null || command.availableCopies() == null) {
            throw new IllegalArgumentException("Both totalCopies and availableCopies are required.");
        }
        if (command.totalCopies() < 0 || command.totalCopies() > properties.getMaxCopiesPerTitle()) {
            throw new IllegalArgumentException(
                "Total copies " + command.totalCopies() + " must be between 0 and "
                    + properties.getMaxCopiesPerTitle() + "."
            );
        }
        if (command.availableCopies() < 0 || command.availableCopies() > properties.getMaxCopiesPerTitle()) {
            throw new IllegalArgumentException(
                "Available copies " + command.availableCopies() + " must be between 0 and "
                    + properties.getMaxCopiesPerTitle() + "."
            );
        }

        String category = (command.category() == null || command.category().isBlank())
            ? throwInvalidCategory()
            : command.category();

        return new BookEntity(
            command.isbn(),
            command.title(),
            command.author(),
            category,
            year,
            command.totalCopies(),
            command.availableCopies()
        );
    }

    private static String throwInvalidCategory() {
        throw new IllegalArgumentException("Category must not be null or blank.");
    }

    private String resolveSafeSortField(String sortBy) {
        if (sortBy == null || sortBy.isBlank()) {
            return "title";
        }
        String trimmed = sortBy.trim();
        if (ALLOWED_SORT_FIELDS.contains(trimmed)) {
            return trimmed;
        }
        log.warn("Rejected unsupported sort field '{}'; defaulting to 'title'.", trimmed);
        return "title";
    }

    private static String normalizeFilterText(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String safeText(String value) {
        if (value == null) {
            return "<null>";
        }
        return value.length() > 64 ? value.substring(0, 64) + "..." : value;
    }

    private String coerceString(Object raw, String fieldName) {
        if (raw == null) {
            log.warn("Type-mismatch/missing input for '{}': value is null.", fieldName);
            return null;
        }
        if (raw instanceof String s) {
            String trimmed = s.trim();
            if (trimmed.isEmpty()) {
                log.warn("Validation failure for '{}': string is blank.", fieldName);
                return null;
            }
            return trimmed;
        }
        log.warn("Type-mismatch for '{}': expected String but received {}.",
            fieldName, raw.getClass().getSimpleName());
        return null;
    }

    private Integer coerceInteger(Object raw, String fieldName) {
        if (raw == null) {
            log.warn("Type-mismatch/missing input for '{}': value is null.", fieldName);
            return null;
        }
        if (raw instanceof Integer i) {
            return i;
        }
        if (raw instanceof Long l) {
            if (l < Integer.MIN_VALUE || l > Integer.MAX_VALUE) {
                log.warn("Numeric overflow for '{}': {} exceeds 32-bit integer bounds.", fieldName, l);
                return null;
            }
            return l.intValue();
        }
        if (raw instanceof String s) {
            String trimmed = s.trim();
            if (trimmed.isEmpty()) {
                log.warn("Empty numeric string for '{}'.", fieldName);
                return null;
            }
            try {
                return Integer.parseInt(trimmed);
            } catch (NumberFormatException ex) {
                log.warn("Type-mismatch for '{}': '{}' is not a valid integer.", fieldName, safeText(trimmed));
                return null;
            }
        }
        log.warn("Type-mismatch for '{}': expected Integer or numeric String, received {}.",
            fieldName, raw.getClass().getSimpleName());
        return null;
    }

    private <T> T executeInTransaction(java.util.function.Supplier<T> action) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> action.get());
        }
        return action.get();
    }

    public String getDefaultCategory() {
        return properties.getDefaultCategory().toLowerCase(Locale.ROOT).isBlank()
            ? "General"
            : properties.getDefaultCategory();
    }
}
