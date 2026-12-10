package com.library.persistence.service;

import com.library.persistence.config.CacheConfig;
import com.library.persistence.config.LibraryPersistenceProperties;
import com.library.persistence.dto.BookDto;
import com.library.persistence.dto.CatalogInventoryDto;
import com.library.persistence.dto.LoanDto;
import com.library.persistence.dto.LoanMetricsDto;
import com.library.persistence.dto.MemberDto;
import com.library.persistence.entity.BookEntity;
import com.library.persistence.entity.MemberEntity;
import com.library.persistence.mapper.LibraryDtoMapper;
import jakarta.persistence.PersistenceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Unified service facade providing DTO-mapped reads via {@link LibraryReadQueryExecutor}
 * (read-only transactions + bounded Caffeine caches) and validated writes with deterministic
 * cache eviction and non-crashing SLF4J fault isolation.
 */
@Service
public class LibraryCatalogFacadeService {

    private static final Logger log = LoggerFactory.getLogger(LibraryCatalogFacadeService.class);

    private static final Set<String> ALLOWED_BOOK_SORT_FIELDS = Set.of(
        "id", "title", "author", "category", "publicationYear", "totalCopies", "availableCopies", "isbnNormalized"
    );

    private static final Set<String> ALLOWED_LOAN_SORT_FIELDS = Set.of(
        "id", "borrowedDate", "dueDate", "returnedDate", "status", "fineAccrued"
    );

    private final LibraryReadQueryExecutor readExecutor;
    private final LibraryPersistenceService bookWriteService;
    private final LibraryLoanService loanWriteService;
    private final LibraryDtoMapper dtoMapper;
    private final LibraryPersistenceProperties properties;
    private final CacheManager cacheManager;

    public LibraryCatalogFacadeService(
        LibraryReadQueryExecutor readExecutor,
        LibraryPersistenceService bookWriteService,
        LibraryLoanService loanWriteService,
        LibraryDtoMapper dtoMapper,
        LibraryPersistenceProperties properties,
        CacheManager cacheManager
    ) {
        this.readExecutor = Objects.requireNonNull(readExecutor, "readExecutor must not be null");
        this.bookWriteService = Objects.requireNonNull(bookWriteService, "bookWriteService must not be null");
        this.loanWriteService = Objects.requireNonNull(loanWriteService, "loanWriteService must not be null");
        this.dtoMapper = Objects.requireNonNull(dtoMapper, "dtoMapper must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.cacheManager = Objects.requireNonNull(cacheManager, "cacheManager must not be null");
    }

    public Page<BookDto> searchBooks(
        BookSearchCriteria criteria,
        Integer page,
        Integer size,
        String sortBy,
        String sortDirection
    ) {
        BookSearchCriteria safeCriteria = criteria != null ? criteria : BookSearchCriteria.empty();
        Pageable pageable = buildPageable(page, size, sortBy, sortDirection, ALLOWED_BOOK_SORT_FIELDS, "title");

        Integer minYear = safeCriteria.minYear();
        Integer maxYear = safeCriteria.maxYear();
        if (minYear != null && maxYear != null && minYear > maxYear) {
            log.warn("Invalid search year range: minYear ({}) > maxYear ({}). Returning empty page.", minYear, maxYear);
            return Page.empty(pageable);
        }

        String keyword = normalizeFilterText(safeCriteria.keyword());
        String category = normalizeFilterText(safeCriteria.category());

        try {
            return readExecutor.searchBooks(keyword, category, minYear, maxYear, safeCriteria.onlyAvailable(), pageable);
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Read failure searching catalog (page={}, size={}): {}",
                pageable.getPageNumber(), pageable.getPageSize(), ex.getMessage(), ex);
            return Page.empty(pageable);
        }
    }

    public Optional<BookDto> findBookByIsbn(String rawIsbn) {
        String normalized = BookEntity.normalizeIsbnOrNull(rawIsbn);
        if (normalized == null) {
            log.warn("Ignored DTO ISBN lookup for blank or invalid ISBN '{}'.", safeText(rawIsbn));
            return Optional.empty();
        }
        try {
            return readExecutor.findBookByNormalizedIsbn(normalized);
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Read failure looking up ISBN '{}': {}", normalized, ex.getMessage(), ex);
            return Optional.empty();
        }
    }

    public List<String> listDistinctCategories() {
        try {
            return readExecutor.findDistinctCategories();
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Read failure listing distinct categories: {}", ex.getMessage(), ex);
            return List.of();
        }
    }

    public CatalogInventoryDto getCatalogInventory(String category) {
        String normalizedCategory = normalizeFilterText(category);
        try {
            return readExecutor.getCatalogInventory(normalizedCategory);
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Read failure aggregating catalog inventory for '{}': {}",
                normalizedCategory, ex.getMessage(), ex);
            return CatalogInventoryDto.empty(normalizedCategory);
        }
    }

    public Optional<BookDto> saveBookFromRawInputs(
        Object rawIsbn,
        Object rawTitle,
        Object rawAuthor,
        Object rawCategory,
        Object rawPublicationYear,
        Object rawTotalCopies,
        Object rawAvailableCopies
    ) {
        Optional<BookDto> saved = bookWriteService
            .saveBookFromRawInputs(
                rawIsbn, rawTitle, rawAuthor, rawCategory, rawPublicationYear, rawTotalCopies, rawAvailableCopies
            )
            .map(dtoMapper::toBookDto);

        saved.ifPresent(dto -> evictBookRelatedCaches(dto.isbnNormalized()));
        return saved;
    }

    public int saveAllBooksInBatches(List<BookUpsertCommand> commands) {
        int savedCount = bookWriteService.saveAllInBatches(commands);
        if (savedCount > 0) {
            clearCache(CacheConfig.CACHE_BOOKS_BY_ISBN);
            clearCache(CacheConfig.CACHE_DISTINCT_CATEGORIES);
            clearCache(CacheConfig.CACHE_CATALOG_SUMMARY);
        }
        return savedCount;
    }

    public Optional<BookDto> adjustAvailableCopies(String rawIsbn, int delta) {
        Optional<BookDto> updated = bookWriteService
            .adjustAvailableCopies(rawIsbn, delta)
            .map(dtoMapper::toBookDto);

        updated.ifPresent(dto -> evictBookRelatedCaches(dto.isbnNormalized()));
        return updated;
    }

    public boolean deleteBookByIsbn(String rawIsbn) {
        String normalized = BookEntity.normalizeIsbnOrNull(rawIsbn);
        boolean deleted = bookWriteService.deleteByIsbn(rawIsbn);
        if (deleted && normalized != null) {
            evictBookRelatedCaches(normalized);
        }
        return deleted;
    }

    public Optional<MemberDto> registerMemberFromRawInputs(
        Object rawMemberCode,
        Object rawFullName,
        Object rawEmail,
        Object rawActive,
        Object rawMaxConcurrentLoans
    ) {
        Optional<MemberDto> saved = loanWriteService
            .registerMemberFromRawInputs(rawMemberCode, rawFullName, rawEmail, rawActive, rawMaxConcurrentLoans)
            .map(dtoMapper::toMemberDto);

        saved.ifPresent(dto -> evictKey(CacheConfig.CACHE_MEMBERS_BY_CODE, dto.memberCode()));
        return saved;
    }

    public Optional<MemberDto> findMemberByCode(String rawMemberCode) {
        String normalized = MemberEntity.normalizeMemberCodeOrNull(rawMemberCode);
        if (normalized == null) {
            log.warn("Ignored DTO member lookup for blank or malformed memberCode '{}'.", safeText(rawMemberCode));
            return Optional.empty();
        }
        try {
            return readExecutor.findMemberByNormalizedCode(normalized);
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Read failure looking up member '{}': {}", normalized, ex.getMessage(), ex);
            return Optional.empty();
        }
    }

    public Optional<LoanDto> borrowBookFromRawInputs(
        Object rawIsbn,
        Object rawMemberCode,
        Object rawLoanDays,
        Object rawBorrowDate
    ) {
        Optional<LoanDto> created = loanWriteService
            .borrowBookFromRawInputs(rawIsbn, rawMemberCode, rawLoanDays, rawBorrowDate)
            .map(dtoMapper::toLoanDto);

        created.ifPresent(dto -> {
            evictKey(CacheConfig.CACHE_BOOKS_BY_ISBN, dto.isbnNormalized());
            clearCache(CacheConfig.CACHE_CATALOG_SUMMARY);
            clearCache(CacheConfig.CACHE_LOAN_SUMMARY);
        });
        return created;
    }

    public Optional<LoanDto> returnBookFromRawInputs(Object rawLoanId, Object rawReturnDate) {
        Optional<LoanDto> returned = loanWriteService
            .returnBookFromRawInputs(rawLoanId, rawReturnDate)
            .map(dtoMapper::toLoanDto);

        returned.ifPresent(dto -> {
            evictKey(CacheConfig.CACHE_BOOKS_BY_ISBN, dto.isbnNormalized());
            clearCache(CacheConfig.CACHE_CATALOG_SUMMARY);
            clearCache(CacheConfig.CACHE_LOAN_SUMMARY);
        });
        return returned;
    }

    public Page<LoanDto> listActiveLoans(
        String rawMemberCode,
        String rawIsbn,
        Integer page,
        Integer size,
        String sortBy,
        String sortDirection
    ) {
        Pageable pageable = buildPageable(page, size, sortBy, sortDirection, ALLOWED_LOAN_SORT_FIELDS, "dueDate");

        String normalizedMemberCode = null;
        if (rawMemberCode != null && !rawMemberCode.isBlank()) {
            normalizedMemberCode = MemberEntity.normalizeMemberCodeOrNull(rawMemberCode);
            if (normalizedMemberCode == null) {
                log.warn("Invalid memberCode filter '{}'; returning empty active loans page.", safeText(rawMemberCode));
                return Page.empty(pageable);
            }
        }

        String normalizedIsbn = null;
        if (rawIsbn != null && !rawIsbn.isBlank()) {
            normalizedIsbn = BookEntity.normalizeIsbnOrNull(rawIsbn);
            if (normalizedIsbn == null) {
                log.warn("Invalid ISBN filter '{}'; returning empty active loans page.", safeText(rawIsbn));
                return Page.empty(pageable);
            }
        }

        try {
            return readExecutor.findActiveLoans(normalizedMemberCode, normalizedIsbn, pageable, LocalDate.now());
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Read failure listing active loans: {}", ex.getMessage(), ex);
            return Page.empty(pageable);
        }
    }

    public Page<LoanDto> listOverdueLoans(
        LocalDate asOfDate,
        String rawMemberCode,
        Integer page,
        Integer size,
        String sortBy,
        String sortDirection
    ) {
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        Pageable pageable = buildPageable(page, size, sortBy, sortDirection, ALLOWED_LOAN_SORT_FIELDS, "dueDate");

        String normalizedMemberCode = null;
        if (rawMemberCode != null && !rawMemberCode.isBlank()) {
            normalizedMemberCode = MemberEntity.normalizeMemberCodeOrNull(rawMemberCode);
            if (normalizedMemberCode == null) {
                log.warn("Invalid memberCode filter '{}'; returning empty overdue loans page.", safeText(rawMemberCode));
                return Page.empty(pageable);
            }
        }

        try {
            return readExecutor.findOverdueLoans(effectiveDate, normalizedMemberCode, pageable);
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Read failure listing overdue loans as of {}: {}", effectiveDate, ex.getMessage(), ex);
            return Page.empty(pageable);
        }
    }

    public LoanMetricsDto getLoanMetrics(LocalDate asOfDate) {
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        try {
            return readExecutor.getLoanMetrics(effectiveDate);
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Read failure aggregating loan metrics: {}", ex.getMessage(), ex);
            return LoanMetricsDto.empty(effectiveDate);
        }
    }

    private void evictBookRelatedCaches(String normalizedIsbn) {
        evictKey(CacheConfig.CACHE_BOOKS_BY_ISBN, normalizedIsbn);
        clearCache(CacheConfig.CACHE_DISTINCT_CATEGORIES);
        clearCache(CacheConfig.CACHE_CATALOG_SUMMARY);
    }

    private void evictKey(String cacheName, Object key) {
        if (key == null) {
            return;
        }
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.evict(key);
        }
    }

    private void clearCache(String cacheName) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.clear();
        }
    }

    private Pageable buildPageable(
        Integer page,
        Integer size,
        String sortBy,
        String sortDirection,
        Set<String> allowedSortFields,
        String defaultSortField
    ) {
        int safePage = (page == null || page < 0) ? 0 : page;
        int requestedSize = (size == null || size <= 0) ? properties.getDefaultPageSize() : size;
        int safeSize = Math.min(requestedSize, properties.getMaxPageSize());

        String safeSortField = defaultSortField;
        if (sortBy != null && !sortBy.isBlank()) {
            String trimmed = sortBy.trim();
            if (allowedSortFields.contains(trimmed)) {
                safeSortField = trimmed;
            } else {
                log.warn("Rejected unsupported sort field '{}'; defaulting to '{}'.", trimmed, defaultSortField);
            }
        }

        Sort.Direction direction = "desc".equalsIgnoreCase(safeText(sortDirection))
            ? Sort.Direction.DESC
            : Sort.Direction.ASC;

        return PageRequest.of(safePage, safeSize, Sort.by(direction, safeSortField));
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
}
