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
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Hibernate JPA entity representing a registered library member.
 * Maintains a lazy {@link OneToMany} association to {@link LoanEntity}.
 */
@Entity
@Table(
    name = "members",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_members_code", columnNames = "member_code"),
        @UniqueConstraint(name = "uk_members_email", columnNames = "email")
    },
    indexes = {
        @Index(name = "idx_members_code", columnList = "member_code", unique = true),
        @Index(name = "idx_members_email", columnList = "email", unique = true),
        @Index(name = "idx_members_active", columnList = "active")
    }
)
public class MemberEntity {

    private static final java.util.regex.Pattern MEMBER_CODE_PATTERN =
        java.util.regex.Pattern.compile("^[A-Z0-9-]{4,24}$");

    private static final java.util.regex.Pattern EMAIL_PATTERN =
        java.util.regex.Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank(message = "Member code must not be blank.")
    @Pattern(
        regexp = "^[A-Z0-9-]{4,24}$",
        message = "Member code must be 4-24 uppercase alphanumeric characters or hyphens."
    )
    @Column(name = "member_code", nullable = false, length = 24, unique = true)
    private String memberCode;

    @NotBlank(message = "Full name must not be blank.")
    @Size(min = 1, max = 120, message = "Full name must be between 1 and 120 characters.")
    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @NotBlank(message = "Email must not be blank.")
    @Email(message = "Email must be a valid email address.")
    @Size(max = 160, message = "Email must not exceed 160 characters.")
    @Column(name = "email", nullable = false, length = 160, unique = true)
    private String email;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Min(value = 1, message = "Max concurrent loans override must be at least 1.")
    @Max(value = 100, message = "Max concurrent loans override must not exceed 100.")
    @Column(name = "max_concurrent_loans")
    private Integer maxConcurrentLoans;

    @OneToMany(mappedBy = "member", fetch = FetchType.LAZY)
    private List<LoanEntity> loans = new ArrayList<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    protected MemberEntity() {
        // Required by JPA
    }

    public MemberEntity(
        String memberCode,
        String fullName,
        String email,
        boolean active,
        Integer maxConcurrentLoans
    ) {
        this.memberCode = memberCode;
        this.fullName = fullName;
        this.email = email;
        this.active = active;
        this.maxConcurrentLoans = maxConcurrentLoans;
        validateAndNormalizeFields();
    }

    public static String normalizeAndValidateMemberCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            throw new IllegalArgumentException("Member code must not be null or blank.");
        }
        String normalized = rawCode.trim().toUpperCase(Locale.ROOT);
        if (!MEMBER_CODE_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException(
                "Invalid member code '" + rawCode.trim()
                    + "'. Expected 4-24 characters using A-Z, 0-9, or '-'."
            );
        }
        return normalized;
    }

    public static String normalizeMemberCodeOrNull(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            return null;
        }
        String normalized = rawCode.trim().toUpperCase(Locale.ROOT);
        return MEMBER_CODE_PATTERN.matcher(normalized).matches() ? normalized : null;
    }

    public static String normalizeAndValidateEmail(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            throw new IllegalArgumentException("Email must not be null or blank.");
        }
        String normalized = rawEmail.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() > 160 || !EMAIL_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException("Invalid email address '" + rawEmail.trim() + "'.");
        }
        return normalized;
    }

    public void validateAndNormalizeFields() {
        this.memberCode = normalizeAndValidateMemberCode(this.memberCode);
        this.email = normalizeAndValidateEmail(this.email);

        if (this.fullName == null || this.fullName.isBlank()) {
            throw new IllegalArgumentException("Full name must not be null or blank.");
        }
        String trimmedName = this.fullName.trim();
        if (trimmedName.length() > 120) {
            throw new IllegalArgumentException(
                "Full name exceeds maximum length of 120 characters (got " + trimmedName.length() + ")."
            );
        }
        this.fullName = trimmedName;

        if (this.maxConcurrentLoans != null && (this.maxConcurrentLoans < 1 || this.maxConcurrentLoans > 100)) {
            throw new IllegalArgumentException(
                "Max concurrent loans " + this.maxConcurrentLoans + " must be between 1 and 100."
            );
        }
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

    public String getMemberCode() {
        return memberCode;
    }

    public void setMemberCode(String memberCode) {
        this.memberCode = normalizeAndValidateMemberCode(memberCode);
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = normalizeAndValidateEmail(email);
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Integer getMaxConcurrentLoans() {
        return maxConcurrentLoans;
    }

    public void setMaxConcurrentLoans(Integer maxConcurrentLoans) {
        this.maxConcurrentLoans = maxConcurrentLoans;
    }

    public List<LoanEntity> getLoans() {
        return Collections.unmodifiableList(loans);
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
        if (!(o instanceof MemberEntity that)) {
            return false;
        }
        return memberCode != null && Objects.equals(memberCode, that.memberCode);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(memberCode);
    }
}
