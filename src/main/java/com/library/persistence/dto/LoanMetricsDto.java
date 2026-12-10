package com.library.persistence.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * Service/API DTO summarizing active, overdue, and total loan metrics.
 */
public record LoanMetricsDto(
    LocalDate asOfDate,
    long totalLoans,
    long activeLoans,
    long overdueLoans,
    long returnedLoans,
    BigDecimal totalFinesAccrued
) {

    public static LoanMetricsDto empty(LocalDate asOfDate) {
        return new LoanMetricsDto(
            asOfDate,
            0L,
            0L,
            0L,
            0L,
            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        );
    }
}
