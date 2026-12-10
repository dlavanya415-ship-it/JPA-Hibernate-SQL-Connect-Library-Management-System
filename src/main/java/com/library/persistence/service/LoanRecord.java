package com.library.persistence.service;

import com.library.persistence.entity.LoanEntity;
import com.library.persistence.entity.LoanStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Immutable loan projection detached from Hibernate lazy proxies.
 */
public record LoanRecord(
    Long id,
    String isbnNormalized,
    String bookTitle,
    String memberCode,
    String memberName,
    LocalDate borrowedDate,
    LocalDate dueDate,
    LocalDate returnedDate,
    LoanStatus status,
    long overdueDays,
    BigDecimal fineAccrued,
    Instant createdAt,
    Instant updatedAt
) {

    public static LoanRecord fromEntity(LoanEntity entity, LocalDate asOfDate) {
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        return new LoanRecord(
            entity.getId(),
            entity.getBook().getIsbnNormalized(),
            entity.getBook().getTitle(),
            entity.getMember().getMemberCode(),
            entity.getMember().getFullName(),
            entity.getBorrowedDate(),
            entity.getDueDate(),
            entity.getReturnedDate(),
            entity.getStatus(),
            entity.computeOverdueDays(effectiveDate),
            entity.getFineAccrued(),
            entity.getCreatedAt(),
            entity.getUpdatedAt()
        );
    }
}
