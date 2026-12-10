package com.library.persistence.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

/**
 * Strongly-typed, validated external configuration properties bound from
 * {@code library.persistence.*} in {@code application.yml}.
 */
@Validated
@ConfigurationProperties(prefix = "library.persistence")
public class LibraryPersistenceProperties {

    @Min(value = 1, message = "library.persistence.default-page-size must be at least 1.")
    @Max(value = 500, message = "library.persistence.default-page-size must not exceed 500.")
    private int defaultPageSize = 20;

    @Min(value = 1, message = "library.persistence.max-page-size must be at least 1.")
    @Max(value = 2000, message = "library.persistence.max-page-size must not exceed 2000.")
    private int maxPageSize = 200;

    @Min(value = 1, message = "library.persistence.max-bulk-batch-size must be at least 1.")
    @Max(value = 5000, message = "library.persistence.max-bulk-batch-size must not exceed 5000.")
    private int maxBulkBatchSize = 500;

    @Min(value = 1000, message = "library.persistence.min-publication-year must be at least 1000.")
    @Max(value = 2100, message = "library.persistence.min-publication-year must not exceed 2100.")
    private int minPublicationYear = 1450;

    @Min(value = 1450, message = "library.persistence.max-publication-year must be at least 1450.")
    @Max(value = 3000, message = "library.persistence.max-publication-year must not exceed 3000.")
    private int maxPublicationYear = 2100;

    @Min(value = 1, message = "library.persistence.max-copies-per-title must be at least 1.")
    @Max(value = 1_000_000, message = "library.persistence.max-copies-per-title must not exceed 1,000,000.")
    private int maxCopiesPerTitle = 100_000;

    @NotBlank(message = "library.persistence.default-category must not be blank.")
    private String defaultCategory = "General";

    @Valid
    @NotNull(message = "library.persistence.loan configuration block must not be null.")
    private LoanProperties loan = new LoanProperties();

    @Valid
    @NotNull(message = "library.persistence.cache configuration block must not be null.")
    private CacheProperties cache = new CacheProperties();

    public int getDefaultPageSize() {
        return defaultPageSize;
    }

    public void setDefaultPageSize(int defaultPageSize) {
        this.defaultPageSize = defaultPageSize;
    }

    public int getMaxPageSize() {
        return maxPageSize;
    }

    public void setMaxPageSize(int maxPageSize) {
        this.maxPageSize = maxPageSize;
    }

    public int getMaxBulkBatchSize() {
        return maxBulkBatchSize;
    }

    public void setMaxBulkBatchSize(int maxBulkBatchSize) {
        this.maxBulkBatchSize = maxBulkBatchSize;
    }

    public int getMinPublicationYear() {
        return minPublicationYear;
    }

    public void setMinPublicationYear(int minPublicationYear) {
        this.minPublicationYear = minPublicationYear;
    }

    public int getMaxPublicationYear() {
        return maxPublicationYear;
    }

    public void setMaxPublicationYear(int maxPublicationYear) {
        this.maxPublicationYear = maxPublicationYear;
    }

    public int getMaxCopiesPerTitle() {
        return maxCopiesPerTitle;
    }

    public void setMaxCopiesPerTitle(int maxCopiesPerTitle) {
        this.maxCopiesPerTitle = maxCopiesPerTitle;
    }

    public String getDefaultCategory() {
        return defaultCategory;
    }

    public void setDefaultCategory(String defaultCategory) {
        this.defaultCategory = defaultCategory;
    }

    public LoanProperties getLoan() {
        return loan;
    }

    public void setLoan(LoanProperties loan) {
        this.loan = loan;
    }

    public CacheProperties getCache() {
        return cache;
    }

    public void setCache(CacheProperties cache) {
        this.cache = cache;
    }

    /**
     * Externalized loan duration, concurrency limits, and overdue fine parameters
     * bound from {@code library.persistence.loan.*}.
     */
    public static class LoanProperties {

        @Min(value = 1, message = "library.persistence.loan.default-loan-days must be at least 1.")
        @Max(value = 365, message = "library.persistence.loan.default-loan-days must not exceed 365.")
        private int defaultLoanDays = 14;

        @Min(value = 1, message = "library.persistence.loan.max-loan-days must be at least 1.")
        @Max(value = 365, message = "library.persistence.loan.max-loan-days must not exceed 365.")
        private int maxLoanDays = 90;

        @Min(value = 1, message = "library.persistence.loan.max-active-loans-per-member must be at least 1.")
        @Max(value = 100, message = "library.persistence.loan.max-active-loans-per-member must not exceed 100.")
        private int maxActiveLoansPerMember = 5;

        @NotNull(message = "library.persistence.loan.daily-fine-amount must not be null.")
        @DecimalMin(value = "0.00", message = "library.persistence.loan.daily-fine-amount cannot be negative.")
        @DecimalMax(value = "100.00", message = "library.persistence.loan.daily-fine-amount cannot exceed 100.00.")
        private BigDecimal dailyFineAmount = new BigDecimal("0.50");

        @NotNull(message = "library.persistence.loan.max-fine-per-loan must not be null.")
        @DecimalMin(value = "0.00", message = "library.persistence.loan.max-fine-per-loan cannot be negative.")
        @DecimalMax(value = "10000.00", message = "library.persistence.loan.max-fine-per-loan cannot exceed 10000.00.")
        private BigDecimal maxFinePerLoan = new BigDecimal("50.00");

        @Min(value = 0, message = "library.persistence.loan.grace-period-days cannot be negative.")
        @Max(value = 30, message = "library.persistence.loan.grace-period-days must not exceed 30.")
        private int gracePeriodDays = 0;

        private boolean allowBorrowWithOverdue = false;

        public int getDefaultLoanDays() {
            return defaultLoanDays;
        }

        public void setDefaultLoanDays(int defaultLoanDays) {
            this.defaultLoanDays = defaultLoanDays;
        }

        public int getMaxLoanDays() {
            return maxLoanDays;
        }

        public void setMaxLoanDays(int maxLoanDays) {
            this.maxLoanDays = maxLoanDays;
        }

        public int getMaxActiveLoansPerMember() {
            return maxActiveLoansPerMember;
        }

        public void setMaxActiveLoansPerMember(int maxActiveLoansPerMember) {
            this.maxActiveLoansPerMember = maxActiveLoansPerMember;
        }

        public BigDecimal getDailyFineAmount() {
            return dailyFineAmount;
        }

        public void setDailyFineAmount(BigDecimal dailyFineAmount) {
            this.dailyFineAmount = dailyFineAmount;
        }

        public BigDecimal getMaxFinePerLoan() {
            return maxFinePerLoan;
        }

        public void setMaxFinePerLoan(BigDecimal maxFinePerLoan) {
            this.maxFinePerLoan = maxFinePerLoan;
        }

        public int getGracePeriodDays() {
            return gracePeriodDays;
        }

        public void setGracePeriodDays(int gracePeriodDays) {
            this.gracePeriodDays = gracePeriodDays;
        }

        public boolean isAllowBorrowWithOverdue() {
            return allowBorrowWithOverdue;
        }

        public void setAllowBorrowWithOverdue(boolean allowBorrowWithOverdue) {
            this.allowBorrowWithOverdue = allowBorrowWithOverdue;
        }
    }

    /**
     * Externalized bounded cache settings bound from {@code library.persistence.cache.*}.
     */
    public static class CacheProperties {

        private boolean enabled = true;

        @Min(value = 1, message = "library.persistence.cache.ttl-seconds must be at least 1.")
        @Max(value = 86400, message = "library.persistence.cache.ttl-seconds must not exceed 86400.")
        private long ttlSeconds = 120;

        @Min(value = 1, message = "library.persistence.cache.max-entries must be at least 1.")
        @Max(value = 500_000, message = "library.persistence.cache.max-entries must not exceed 500,000.")
        private long maxEntries = 5000;

        private boolean recordStats = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public long getTtlSeconds() {
            return ttlSeconds;
        }

        public void setTtlSeconds(long ttlSeconds) {
            this.ttlSeconds = ttlSeconds;
        }

        public long getMaxEntries() {
            return maxEntries;
        }

        public void setMaxEntries(long maxEntries) {
            this.maxEntries = maxEntries;
        }

        public boolean isRecordStats() {
            return recordStats;
        }

        public void setRecordStats(boolean recordStats) {
            this.recordStats = recordStats;
        }
    }
}
