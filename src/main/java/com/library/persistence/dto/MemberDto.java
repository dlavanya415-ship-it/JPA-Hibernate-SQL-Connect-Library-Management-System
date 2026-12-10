package com.library.persistence.dto;

import java.time.Instant;

/**
 * Service/API DTO representing a registered library member.
 */
public record MemberDto(
    Long id,
    String memberCode,
    String fullName,
    String email,
    boolean active,
    int effectiveLoanLimit,
    Integer customLoanLimit,
    Instant createdAt,
    Instant updatedAt
) {
}
