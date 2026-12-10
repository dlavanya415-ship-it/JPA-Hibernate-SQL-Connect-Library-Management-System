package com.library.persistence.service;

import com.library.persistence.entity.MemberEntity;

import java.time.Instant;

/**
 * Immutable projection returned for registered library members.
 */
public record MemberRecord(
    Long id,
    String memberCode,
    String fullName,
    String email,
    boolean active,
    Integer maxConcurrentLoans,
    Instant createdAt,
    Instant updatedAt
) {

    public static MemberRecord fromEntity(MemberEntity entity) {
        return new MemberRecord(
            entity.getId(),
            entity.getMemberCode(),
            entity.getFullName(),
            entity.getEmail(),
            entity.isActive(),
            entity.getMaxConcurrentLoans(),
            entity.getCreatedAt(),
            entity.getUpdatedAt()
        );
    }
}
