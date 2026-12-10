package com.library.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;

/**
 * Hibernate JPA entity representing a cataloged book in the Library Management System.
 * Enforces upfront field and range validation with clear error messages and defines
 * B-tree indexes aligned with repository JPQL predicates.
 */
@Entity
@Table(
    name = "books",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_books_isbn_normalized", columnNames = "isbn_normalized")
    },
    indexes = {
        @Index(name = "idx_books_isbn_normalized", columnList = "isbn_normalized", unique = true),
        @Index(name = "idx_books_category_title", columnList = "category, title"),
        @Index(name = "idx_books_author", columnList = "author"),
        @Index(name = "idx_books_pub_year", columnList = "publication_year"),
        @Index(name = "idx_books_available_copies", columnList = "available_copies")
    }
)
public class BookEntity {

    public static final int DEFAULT_MIN_YEAR = 1450;
    public static final int DEFAULT_MAX_YEAR = 2100;
    public static final int DEFAULT_MAX_COPIES = 100_000;

    private static final java.util.regex.Pattern NORMALIZED_ISBN_PATTERN =
        java.util.regex.Pattern.compile("^(\\d{9}[\\dX]|\\d{13})$");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank(message = "ISBN must not be blank.")
    @Size(max = 32, message = "Raw ISBN must not exceed 32 characters.")
    @Column(name = "isbn_raw", nullable = false, length = 32)
    private String isbnRaw;

    @NotBlank(message = "Normalized ISBN must not be blank.")
    @Pattern(
        regexp = "^(\\d{9}[\\dX]|\\d{13})$",
        message = "Normalized ISBN must be a 10-character ISBN-10 (9 digits plus digit or X) or 13-digit ISBN-13."
    )
    @Column(name = "isbn_normalized", nullable = false, length = 13, unique = true)
    private String isbnNormalized;

    @NotBlank(message = "Book title must not be blank.")
    @Size(min = 1, max = 200, message = "Book title must be between 1 and 200 characters.")
    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @NotBlank(message = "Author name must not be blank.")
    @Size(min = 1, max = 150, message = "Author name must be between 1 and 150 characters.")
    @Column(name = "author", nullable = false, length = 150)
    private String author;

    @NotBlank(message = "Category must not be blank.")
    @Size(min = 1, max = 80, message = "Category must be between 1 and 80 characters.")
    @Column(name = "category", nullable = false, length = 80)
    private String category;

    @NotNull(message = "Publication year is required.")
    @Min(value = DEFAULT_MIN_YEAR, message = "Publication year must be 1450 or later.")
    @Max(value = DEFAULT_MAX_YEAR, message = "Publication year must not exceed 2100.")
    @Column(name = "publication_year", nullable = false)
    private Integer publicationYear;

    @NotNull(message = "Total copies is required.")
    @Min(value = 0, message = "Total copies cannot be negative.")
    @Max(value = DEFAULT_MAX_COPIES, message = "Total copies cannot exceed 100,000.")
    @Column(name = "total_copies", nullable = false)
    private Integer totalCopies;

    @NotNull(message = "Available copies is required.")
    @Min(value = 0, message = "Available copies cannot be negative.")
    @Max(value = DEFAULT_MAX_COPIES, message = "Available copies cannot exceed 100,000.")
    @Column(name = "available_copies", nullable = false)
    private Integer availableCopies;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    @OneToMany(mappedBy = "book", fetch = FetchType.LAZY)
    private List<LoanEntity> loans = new ArrayList<>();

    protected BookEntity() {
        // Required by JPA
    }

    public BookEntity(
        String isbnRaw,
        String title,
        String author,
        String category,
        Integer publicationYear,
        Integer totalCopies,
        Integer availableCopies
    ) {
        this.isbnRaw = isbnRaw;
        this.title = title;
        this.author = author;
        this.category = category;
        this.publicationYear = publicationYear;
        this.totalCopies = totalCopies;
        this.availableCopies = availableCopies;
        validateAndNormalizeFields();
    }

    /**
     * Strips hyphens/spaces, uppercases trailing 'X', and validates ISBN-10 or ISBN-13 format.
     *
     * @throws IllegalArgumentException with an actionable error message if invalid
     */
    public static String normalizeAndValidateIsbn(String rawIsbn) {
        if (rawIsbn == null || rawIsbn.isBlank()) {
            throw new IllegalArgumentException("ISBN must not be null or blank.");
        }
        String trimmed = rawIsbn.trim();
        if (trimmed.length() > 32) {
            throw new IllegalArgumentException(
                "Raw ISBN exceeds maximum length of 32 characters (received length " + trimmed.length() + ")."
            );
        }
        String normalized = trimmed.replaceAll("[\\s-]+", "").toUpperCase(Locale.ROOT);
        Matcher matcher = NORMALIZED_ISBN_PATTERN.matcher(normalized);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(
                "Invalid ISBN format '" + trimmed + "'. Expected 10-character ISBN-10 or 13-digit ISBN-13."
            );
        }
        return normalized;
    }

    /**
     * Non-throwing ISBN normalization helper suitable for query lookups.
     *
     * @return normalized ISBN or {@code null} if the input is null, blank, or malformed
     */
    public static String normalizeIsbnOrNull(String rawIsbn) {
        if (rawIsbn == null || rawIsbn.isBlank()) {
            return null;
        }
        String trimmed = rawIsbn.trim();
        if (trimmed.length() > 32) {
            return null;
        }
        String normalized = trimmed.replaceAll("[\\s-]+", "").toUpperCase(Locale.ROOT);
        return NORMALIZED_ISBN_PATTERN.matcher(normalized).matches() ? normalized : null;
    }

    /**
     * Performs upfront field normalization and range/cross-field invariant checks
     * prior to persistence or update.
     */
    public void validateAndNormalizeFields() {
        this.isbnNormalized = normalizeAndValidateIsbn(this.isbnRaw);
        this.isbnRaw = this.isbnRaw.trim();

        this.title = requireTrimmedLength(this.title, "Book title", 200);
        this.author = requireTrimmedLength(this.author, "Author name", 150);
        this.category = requireTrimmedLength(this.category, "Category", 80);

        if (this.publicationYear == null) {
            throw new IllegalArgumentException("Publication year is required.");
        }
        if (this.publicationYear < DEFAULT_MIN_YEAR || this.publicationYear > DEFAULT_MAX_YEAR) {
            throw new IllegalArgumentException(
                "Publication year " + this.publicationYear + " is out of allowed range ["
                    + DEFAULT_MIN_YEAR + ", " + DEFAULT_MAX_YEAR + "]."
            );
        }

        if (this.totalCopies == null) {
            throw new IllegalArgumentException("Total copies is required.");
        }
        if (this.totalCopies < 0 || this.totalCopies > DEFAULT_MAX_COPIES) {
            throw new IllegalArgumentException(
                "Total copies " + this.totalCopies + " is out of allowed range [0, " + DEFAULT_MAX_COPIES + "]."
            );
        }

        if (this.availableCopies == null) {
            throw new IllegalArgumentException("Available copies is required.");
        }
        if (this.availableCopies < 0 || this.availableCopies > DEFAULT_MAX_COPIES) {
            throw new IllegalArgumentException(
                "Available copies " + this.availableCopies + " is out of allowed range [0, " + DEFAULT_MAX_COPIES + "]."
            );
        }

        if (this.availableCopies > this.totalCopies) {
            throw new IllegalArgumentException(
                "Available copies (" + this.availableCopies + ") cannot exceed total copies (" + this.totalCopies + ")."
            );
        }
    }

    private static String requireTrimmedLength(String value, String fieldName, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank.");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(
                fieldName + " exceeds maximum length of " + maxLength + " characters (got " + trimmed.length() + ")."
            );
        }
        return trimmed;
    }

    @PrePersist
    void onPrePersist() {
        validateAndNormalizeFields();
        Instant now = Instant.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        this.updatedAt = now;
    }

    @PreUpdate
    void onPreUpdate() {
        validateAndNormalizeFields();
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getIsbnRaw() {
        return isbnRaw;
    }

    public void setIsbnRaw(String isbnRaw) {
        this.isbnRaw = isbnRaw;
        this.isbnNormalized = normalizeAndValidateIsbn(isbnRaw);
    }

    public String getIsbnNormalized() {
        return isbnNormalized;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public Integer getPublicationYear() {
        return publicationYear;
    }

    public void setPublicationYear(Integer publicationYear) {
        this.publicationYear = publicationYear;
    }

    public Integer getTotalCopies() {
        return totalCopies;
    }

    public void setTotalCopies(Integer totalCopies) {
        this.totalCopies = totalCopies;
    }

    public Integer getAvailableCopies() {
        return availableCopies;
    }

    public void setAvailableCopies(Integer availableCopies) {
        this.availableCopies = availableCopies;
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

    public List<LoanEntity> getLoans() {
        return Collections.unmodifiableList(loans);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof BookEntity that)) {
            return false;
        }
        return isbnNormalized != null && Objects.equals(isbnNormalized, that.isbnNormalized);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(isbnNormalized);
    }
}
