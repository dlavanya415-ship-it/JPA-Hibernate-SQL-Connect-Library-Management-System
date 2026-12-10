package com.library.persistence.repository;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Projection record returned by JPQL loan summary aggregate queries.
 */
public record LoanSummaryAggregate(
    long totalLoans,
    long activeLoans,
    long overdueLoans,
    BigDecimal totalFinesAccrued
) {

    public LoanSummaryAggregate(
        Long totalLoans,
        Long activeLoans,
        Long overdueLoans,
        BigDecimal totalFinesAccrued
    ) {
        this(
            totalLoans != null ? totalLoans : 0L,
            activeLoans != null ? activeLoans : 0L,
            overdueLoans != null ? overdueLoans : 0L,
            (totalFinesAccrued != null ? totalFinesAccrued : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        );
    }

    public static LoanSummaryAggregate empty() {
        return new LoanSummaryAggregate(0L, 0L, 0L, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
    }
}
