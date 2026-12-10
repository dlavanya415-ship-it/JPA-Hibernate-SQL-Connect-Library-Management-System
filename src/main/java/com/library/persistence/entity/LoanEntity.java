package com.library.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Hibernate JPA entity representing a book borrowing loan.
 * Links {@link BookEntity} and {@link MemberEntity} via {@link FetchType#LAZY} {@link ManyToOne} associations.
 */
@Entity
@Table(
    name = "loans",
    indexes = {
        @Index(name = "idx_loans_member_status", columnList = "member_id, status"),
        @Index(name = "idx_loans_book_status", columnList = "book_id, status"),
        @Index(name = "idx_loans_status_due_date", columnList = "status, due_date"),
        @Index(name = "idx_loans_borrowed_date", columnList = "borrowed_date")
    }
)
public class LoanEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull(message = "Book association is required for a loan.")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
        name = "book_id",
        nullable = false,
        foreignKey = @ForeignKey(name = "fk_loans_book")
    )
    private BookEntity book;

    @NotNull(message = "Member association is required for a loan.")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
        name = "member_id",
        nullable = false,
        foreignKey = @ForeignKey(name = "fk_loans_member")
    )
    private MemberEntity member;

    @NotNull(message = "Borrowed date is required.")
    @Column(name = "borrowed_date", nullable = false)
    private LocalDate borrowedDate;

    @NotNull(message = "Due date is required.")
    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "returned_date")
    private LocalDate returnedDate;

    @NotNull(message = "Loan status is required.")
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private LoanStatus status = LoanStatus.ACTIVE;

    @NotNull(message = "Fine accrued must not be null.")
    @DecimalMin(value = "0.00", message = "Fine accrued cannot be negative.")
    @Column(name = "fine_accrued", nullable = false, precision = 10, scale = 2)
    private BigDecimal fineAccrued = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    protected LoanEntity() {
        // Required by JPA
    }

    public LoanEntity(BookEntity book, MemberEntity member, LocalDate borrowedDate, LocalDate dueDate) {
        this.book = book;
        this.member = member;
        this.borrowedDate = borrowedDate;
        this.dueDate = dueDate;
        this.status = LoanStatus.ACTIVE;
        this.fineAccrued = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        validateInvariants();
    }

    public void validateInvariants() {
        if (this.book == null) {
            throw new IllegalArgumentException("Loan must reference a valid BookEntity.");
        }
        if (this.member == null) {
            throw new IllegalArgumentException("Loan must reference a valid MemberEntity.");
        }
        if (this.borrowedDate == null) {
            throw new IllegalArgumentException("Borrowed date is required.");
        }
        if (this.dueDate == null) {
            throw new IllegalArgumentException("Due date is required.");
        }
        if (this.dueDate.isBefore(this.borrowedDate)) {
            throw new IllegalArgumentException(
                "Due date (" + this.dueDate + ") cannot precede borrowed date (" + this.borrowedDate + ")."
            );
        }
        if (this.status == null) {
            throw new IllegalArgumentException("Loan status must not be null.");
        }
        if (this.status == LoanStatus.ACTIVE && this.returnedDate != null) {
            throw new IllegalArgumentException("An ACTIVE loan cannot have a returned date.");
        }
        if (this.status == LoanStatus.RETURNED) {
            if (this.returnedDate == null) {
                throw new IllegalArgumentException("A RETURNED loan must specify a returned date.");
            }
            if (this.returnedDate.isBefore(this.borrowedDate)) {
                throw new IllegalArgumentException(
                    "Returned date (" + this.returnedDate + ") cannot precede borrowed date (" + this.borrowedDate + ")."
                );
            }
        }
        if (this.fineAccrued == null || this.fineAccrued.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Fine accrued must be non-negative.");
        }
        this.fineAccrued = this.fineAccrued.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Computes overdue days as of {@code asOfDate}, returning 0 if not overdue.
     */
    public long computeOverdueDays(LocalDate asOfDate) {
        if (asOfDate == null || this.status != LoanStatus.ACTIVE) {
            return 0L;
        }
        if (!asOfDate.isAfter(this.dueDate)) {
            return 0L;
        }
        return ChronoUnit.DAYS.between(this.dueDate, asOfDate);
    }

    /**
     * Transitions an ACTIVE loan to RETURNED and computes capped overdue fines.
     */
    public BigDecimal markReturned(
        LocalDate returnDate,
        int gracePeriodDays,
        BigDecimal dailyFineRate,
        BigDecimal maxFinePerLoan
    ) {
        if (this.status != LoanStatus.ACTIVE) {
            throw new IllegalStateException("Loan #" + this.id + " is already returned.");
        }
        if (returnDate == null) {
            throw new IllegalArgumentException("Return date must not be null.");
        }
        if (returnDate.isBefore(this.borrowedDate)) {
            throw new IllegalArgumentException(
                "Return date (" + returnDate + ") cannot precede borrowed date (" + this.borrowedDate + ")."
            );
        }

        long rawOverdueDays = Math.max(0L, ChronoUnit.DAYS.between(this.dueDate, returnDate));
        long billableDays = Math.max(0L, rawOverdueDays - Math.max(0, gracePeriodDays));

        BigDecimal rate = dailyFineRate != null ? dailyFineRate : BigDecimal.ZERO;
        BigDecimal cap = maxFinePerLoan != null ? maxFinePerLoan : BigDecimal.ZERO;
        BigDecimal computedFine = rate.multiply(BigDecimal.valueOf(billableDays));
        if (computedFine.compareTo(cap) > 0) {
            computedFine = cap;
        }

        this.returnedDate = returnDate;
        this.status = LoanStatus.RETURNED;
        this.fineAccrued = computedFine.setScale(2, RoundingMode.HALF_UP);
        validateInvariants();
        return this.fineAccrued;
    }

    @PrePersist
    void onPrePersist() {
        validateInvariants();
        Instant now = Instant.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        this.updatedAt = now;
    }

    @PreUpdate
    void onPreUpdate() {
        validateInvariants();
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public BookEntity getBook() {
        return book;
    }

    public MemberEntity getMember() {
        return member;
    }

    public LocalDate getBorrowedDate() {
        return borrowedDate;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public LocalDate getReturnedDate() {
        return returnedDate;
    }

    public LoanStatus getStatus() {
        return status;
    }

    public BigDecimal getFineAccrued() {
        return fineAccrued;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof LoanEntity that)) {
            return false;
        }
        return id != null && Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
