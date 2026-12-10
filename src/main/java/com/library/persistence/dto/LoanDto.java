package com.library.persistence.dto;

import com.library.persistence.entity.LoanStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Service/API DTO representing a book loan with computed overdue status and fine totals.
 */
public record LoanDto(
    Long id,
    String isbnNormalized,
    String bookTitle,
    String memberCode,
    String memberName,
    LocalDate borrowedDate,
    LocalDate dueDate,
    LocalDate returnedDate,
    LoanStatus status,
    boolean overdue,
    long overdueDays,
    BigDecimal fineAccrued,
    Instant createdAt,
    Instant updatedAt
) {
}
