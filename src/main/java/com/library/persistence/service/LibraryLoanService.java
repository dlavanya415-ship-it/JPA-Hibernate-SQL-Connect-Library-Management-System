package com.library.persistence.service;

import com.library.persistence.config.LibraryPersistenceProperties;
import com.library.persistence.entity.BookEntity;
import com.library.persistence.entity.MemberEntity;
import com.library.persistence.repository.LoanJpaRepository;
import com.library.persistence.repository.LoanSummaryAggregate;
import com.library.persistence.repository.MemberJpaRepository;
import jakarta.persistence.PersistenceException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Non-crashing loan and member persistence service backed by {@link LoanTransactionExecutor},
 * {@link LoanJpaRepository}, and {@link MemberJpaRepository}.
 * <p>
 * Performs upfront field, type, and configuration-bound checks, logs validation, state,
 * and {@link DataAccessException} failures via SLF4J, and returns safe defaults.
 */
@Service
public class LibraryLoanService {

    private static final Logger log = LoggerFactory.getLogger(LibraryLoanService.class);

    private static final Set<String> ALLOWED_LOAN_SORT_FIELDS = Set.of(
        "id",
        "borrowedDate",
        "dueDate",
        "returnedDate",
        "status",
        "fineAccrued"
    );

    private final MemberJpaRepository memberRepository;
    private final LoanJpaRepository loanRepository;
    private final LoanTransactionExecutor txExecutor;
    private final LibraryPersistenceProperties properties;

    public LibraryLoanService(
        MemberJpaRepository memberRepository,
        LoanJpaRepository loanRepository,
        LoanTransactionExecutor txExecutor,
        LibraryPersistenceProperties properties
    ) {
        this.memberRepository = Objects.requireNonNull(memberRepository, "memberRepository must not be null");
        this.loanRepository = Objects.requireNonNull(loanRepository, "loanRepository must not be null");
        this.txExecutor = Objects.requireNonNull(txExecutor, "txExecutor must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    /**
     * Registers or updates a library member with upfront validation and safe error handling.
     */
    public Optional<MemberRecord> registerMember(MemberUpsertCommand command) {
        if (command == null) {
            log.warn("Rejected registerMember request: command is null.");
            return Optional.empty();
        }

        MemberEntity candidate;
        try {
            candidate = new MemberEntity(
                command.memberCode(),
                command.fullName(),
                command.email(),
                command.active(),
                command.maxConcurrentLoans()
            );
        } catch (IllegalArgumentException ex) {
            log.warn("Validation failed for member '{}': {}", safeText(command.memberCode()), ex.getMessage());
            return Optional.empty();
        }

        try {
            return Optional.of(txExecutor.upsertMemberTx(candidate));
        } catch (IllegalArgumentException | ConstraintViolationException ex) {
            log.warn("Constraint violation saving member '{}': {}", candidate.getMemberCode(), ex.getMessage());
            return Optional.empty();
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Database failure saving member '{}': {}", candidate.getMemberCode(), ex.getMessage(), ex);
            return Optional.empty();
        }
    }

    /**
     * Safely parses loosely-typed inputs for member registration without crashing on type mismatches.
     */
    public Optional<MemberRecord> registerMemberFromRawInputs(
        Object rawMemberCode,
        Object rawFullName,
        Object rawEmail,
        Object rawActive,
        Object rawMaxConcurrentLoans
    ) {
        String memberCode = coerceRequiredString(rawMemberCode, "memberCode");
        String fullName = coerceRequiredString(rawFullName, "fullName");
        String email = coerceRequiredString(rawEmail, "email");
        Boolean active = rawActive == null ? Boolean.TRUE : coerceBoolean(rawActive, "active");

        Integer maxLoans = null;
        if (rawMaxConcurrentLoans != null) {
            maxLoans = coerceInteger(rawMaxConcurrentLoans, "maxConcurrentLoans");
            if (maxLoans == null) {
                return Optional.empty();
            }
        }

        if (memberCode == null || fullName == null || email == null || active == null) {
            log.warn("Rejected raw member registration due to missing or wrong-type fields.");
            return Optional.empty();
        }

        return registerMember(new MemberUpsertCommand(memberCode, fullName, email, active, maxLoans));
    }

    /**
     * Looks up a member by normalized member code.
     */
    public Optional<MemberRecord> findMemberByCode(String rawMemberCode) {
        String normalized = MemberEntity.normalizeMemberCodeOrNull(rawMemberCode);
        if (normalized == null) {
            log.warn("Ignored member lookup for blank or malformed memberCode '{}'.", safeText(rawMemberCode));
            return Optional.empty();
        }

        try {
            return memberRepository.findByMemberCode(normalized).map(MemberRecord::fromEntity);
        } catch (DataAccessException | PersistenceException ex) {
            log.error("Database failure looking up member '{}': {}", normalized, ex.getMessage(), ex);
            return Optional.empty();
        }
    }

    /**
     * Executes a transactional book borrow operation, enforcing member status, copy availability,
     * overdue eligibility, and configured concurrency/duration limits.
     */
    public Optional<LoanRecord> borrowBook(
        String rawIsbn,
        String rawMemberCode,
        Integer requestedLoanDays,
        LocalDate borrowDate
    ) {
        String normalizedIsbn = BookEntity.normalizeIsbnOrNull(rawIsbn);
        if (normalizedIsbn == null) {
            log.warn("Rejected borrowBook: invalid or blank ISBN '{}'.", safeText(rawIsbn));
            return Optional.empty();
        }

        String normalizedMemberCode = MemberEntity.normalizeMemberCodeOrNull(rawMemberCode);
        if (normalizedMemberCode == null) {
            log.warn("Rejected borrowBook: invalid or blank memberCode '{}'.", safeText(rawMemberCode));
            return Optional.empty();
        }

        LibraryPersistenceProperties.LoanProperties loanProps = properties.getLoan();
        int effectiveLoanDays = requestedLoanDays != null ? requestedLoanDays : loanProps.getDefaultLoanDays();
        if (effectiveLoanDays < 1 || effectiveLoanDays > loanProps.getMaxLoanDays()) {
            log.warn("Rejected borrowBook: requested loanDays ({}) outside allowed range [1, {}].",
                effectiveLoanDays, loanProps.getMaxLoanDays());
            return Optional.empty();
        }

        LocalDate effectiveBorrowDate = borrowDate != null ? borrowDate : LocalDate.now();

        try {
            return Optional.of(txExecutor.borrowBookTx(
                normalizedIsbn,
                normalizedMemberCode,
                effectiveLoanDays,
                effectiveBorrowDate
            ));
        } catch (IllegalArgumentException | IllegalStateException | ConstraintViolationException ex) {
            log.warn("Borrow rejected for ISBN '{}' and member '{}': {}",
                normalizedIsbn, normalizedMemberCode, ex.getMessage());
            return Optional.empty();
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Database failure borrowing ISBN '{}' for member '{}': {}",
                normalizedIsbn, normalizedMemberCode, ex.getMessage(), ex);
            return Optional.empty();
        }
    }

    /**
     * Safely coerces raw/untyped inputs for borrowing a book without throwing parsing exceptions.
     */
    public Optional<LoanRecord> borrowBookFromRawInputs(
        Object rawIsbn,
        Object rawMemberCode,
        Object rawLoanDays,
        Object rawBorrowDate
    ) {
        String isbn = coerceRequiredString(rawIsbn, "isbn");
        String memberCode = coerceRequiredString(rawMemberCode, "memberCode");
        if (isbn == null || memberCode == null) {
            return Optional.empty();
        }

        Integer loanDays = null;
        if (rawLoanDays != null) {
            loanDays = coerceInteger(rawLoanDays, "loanDays");
            if (loanDays == null) {
                return Optional.empty();
            }
        }

        LocalDate borrowDate = null;
        if (rawBorrowDate != null) {
            borrowDate = coerceLocalDate(rawBorrowDate, "borrowDate");
            if (borrowDate == null) {
                return Optional.empty();
            }
        }

        return borrowBook(isbn, memberCode, loanDays, borrowDate);
    }

    /**
     * Executes a transactional book return operation, calculating capped overdue fines
     * from externalized configuration and restoring available copy counts.
     */
    public Optional<LoanRecord> returnBook(Long loanId, LocalDate returnDate) {
        if (loanId == null || loanId <= 0) {
            log.warn("Rejected returnBook: invalid loanId '{}'.", loanId);
            return Optional.empty();
        }
        LocalDate effectiveReturnDate = returnDate != null ? returnDate : LocalDate.now();

        try {
            return Optional.of(txExecutor.returnBookTx(loanId, effectiveReturnDate));
        } catch (IllegalArgumentException | IllegalStateException | ConstraintViolationException ex) {
            log.warn("Return rejected for loan #{}: {}", loanId, ex.getMessage());
            return Optional.empty();
        } catch (DataAccessException | PersistenceException | TransactionException ex) {
            log.error("Database failure returning loan #{}: {}", loanId, ex.getMessage(), ex);
            return Optional.empty();
        }
    }

    /**
     * Safely coerces raw/untyped loanId and returnDate inputs without crashing on wrong types.
     */
    public Optional<LoanRecord> returnBookFromRawInputs(Object rawLoanId, Object rawReturnDate) {
        Long loanId = coerceLong(rawLoanId, "loanId");
        if (loanId == null) {
            return Optional.empty();
        }

        LocalDate returnDate = null;
        if (rawReturnDate != null) {
            returnDate = coerceLocalDate(rawReturnDate, "returnDate");
            if (returnDate == null) {
                return Optional.empty();
            }
        }

        return returnBook(loanId, returnDate);
    }

    /**
     * Queries active loans with optional memberCode/ISBN filters and sanitized pagination.
     */
    public Page<LoanRecord> listActiveLoans(
        String rawMemberCode,
        String rawIsbn,
        Integer page,
        Integer size,
        String sortBy,
        String sortDirection
    ) {
        Pageable pageable = buildSanitizedPageable(page, size, sortBy, sortDirection, "dueDate");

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

        LocalDate today = LocalDate.now();
        try {
            return loanRepository
                .findActiveLoans(normalizedMemberCode, normalizedIsbn, pageable)
                .map(entity -> LoanRecord.fromEntity(entity, today));
        } catch (DataAccessException | PersistenceException ex) {
            log.error("Database failure listing active loans: {}", ex.getMessage(), ex);
            return Page.empty(pageable);
        }
    }

    /**
     * Queries overdue loans as of {@code asOfDate} with optional memberCode filter and sanitized pagination.
     */
    public Page<LoanRecord> listOverdueLoans(
        LocalDate asOfDate,
        String rawMemberCode,
        Integer page,
        Integer size,
        String sortBy,
        String sortDirection
    ) {
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        Pageable pageable = buildSanitizedPageable(page, size, sortBy, sortDirection, "dueDate");

        String normalizedMemberCode = null;
        if (rawMemberCode != null && !rawMemberCode.isBlank()) {
            normalizedMemberCode = MemberEntity.normalizeMemberCodeOrNull(rawMemberCode);
            if (normalizedMemberCode == null) {
                log.warn("Invalid memberCode filter '{}'; returning empty overdue loans page.", safeText(rawMemberCode));
                return Page.empty(pageable);
            }
        }

        try {
            return loanRepository
                .findOverdueLoans(effectiveDate, normalizedMemberCode, pageable)
                .map(entity -> LoanRecord.fromEntity(entity, effectiveDate));
        } catch (DataAccessException | PersistenceException ex) {
            log.error("Database failure listing overdue loans as of {}: {}", effectiveDate, ex.getMessage(), ex);
            return Page.empty(pageable);
        }
    }

    /**
     * Computes aggregate loan and fine totals. Never throws or returns null.
     */
    public LoanSummaryAggregate getLoanSummary(LocalDate asOfDate) {
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        try {
            LoanSummaryAggregate summary = loanRepository.aggregateLoanSummary(effectiveDate);
            return summary != null ? summary : LoanSummaryAggregate.empty();
        } catch (DataAccessException | PersistenceException ex) {
            log.error("Database failure aggregating loan summary: {}", ex.getMessage(), ex);
            return LoanSummaryAggregate.empty();
        }
    }

    private Pageable buildSanitizedPageable(
        Integer page,
        Integer size,
        String sortBy,
        String sortDirection,
        String defaultSortField
    ) {
        int safePage = (page == null || page < 0) ? 0 : page;
        int requestedSize = (size == null || size <= 0) ? properties.getDefaultPageSize() : size;
        int safeSize = Math.min(requestedSize, properties.getMaxPageSize());

        String safeSortField = resolveSafeSortField(sortBy, defaultSortField);
        Sort.Direction direction = "desc".equalsIgnoreCase(safeText(sortDirection))
            ? Sort.Direction.DESC
            : Sort.Direction.ASC;

        return PageRequest.of(safePage, safeSize, Sort.by(direction, safeSortField));
    }

    private String resolveSafeSortField(String sortBy, String fallback) {
        if (sortBy == null || sortBy.isBlank()) {
            return fallback;
        }
        String trimmed = sortBy.trim();
        if (ALLOWED_LOAN_SORT_FIELDS.contains(trimmed)) {
            return trimmed;
        }
        log.warn("Rejected unsupported loan sort field '{}'; defaulting to '{}'.", trimmed, fallback);
        return fallback;
    }

    private String coerceRequiredString(Object raw, String fieldName) {
        if (raw == null) {
            log.warn("Missing required field '{}'.", fieldName);
            return null;
        }
        if (raw instanceof String s) {
            String trimmed = s.trim();
            if (trimmed.isEmpty()) {
                log.warn("Blank string provided for '{}'.", fieldName);
                return null;
            }
            return trimmed;
        }
        log.warn("Type-mismatch for '{}': expected String, received {}.", fieldName, raw.getClass().getSimpleName());
        return null;
    }

    private Boolean coerceBoolean(Object raw, String fieldName) {
        if (raw instanceof Boolean b) {
            return b;
        }
        if (raw instanceof String s) {
            String trimmed = s.trim().toLowerCase();
            if ("true".equals(trimmed)) {
                return Boolean.TRUE;
            }
            if ("false".equals(trimmed)) {
                return Boolean.FALSE;
            }
        }
        log.warn("Type-mismatch for '{}': expected Boolean or 'true'/'false', received {}.",
            fieldName, raw.getClass().getSimpleName());
        return null;
    }

    private Integer coerceInteger(Object raw, String fieldName) {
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
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ex) {
                log.warn("Type-mismatch for '{}': '{}' is not a valid integer.", fieldName, safeText(s));
                return null;
            }
        }
        log.warn("Type-mismatch for '{}': expected Integer or numeric String, received {}.",
            fieldName, raw.getClass().getSimpleName());
        return null;
    }

    private Long coerceLong(Object raw, String fieldName) {
        if (raw == null) {
            log.warn("Missing required field '{}'.", fieldName);
            return null;
        }
        if (raw instanceof Long l) {
            return l;
        }
        if (raw instanceof Integer i) {
            return i.longValue();
        }
        if (raw instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ex) {
                log.warn("Type-mismatch for '{}': '{}' is not a valid long identifier.", fieldName, safeText(s));
                return null;
            }
        }
        log.warn("Type-mismatch for '{}': expected Long or numeric String, received {}.",
            fieldName, raw.getClass().getSimpleName());
        return null;
    }

    private LocalDate coerceLocalDate(Object raw, String fieldName) {
        if (raw instanceof LocalDate date) {
            return date;
        }
        if (raw instanceof String s) {
            try {
                return LocalDate.parse(s.trim());
            } catch (DateTimeParseException ex) {
                log.warn("Type-mismatch for '{}': '{}' is not a valid ISO-8601 date (yyyy-MM-dd).",
                    fieldName, safeText(s));
                return null;
            }
        }
        log.warn("Type-mismatch for '{}': expected LocalDate or ISO-8601 String, received {}.",
            fieldName, raw.getClass().getSimpleName());
        return null;
    }

    private static String safeText(String value) {
        if (value == null) {
            return "<null>";
        }
        return value.length() > 64 ? value.substring(0, 64) + "..." : value;
    }
}
