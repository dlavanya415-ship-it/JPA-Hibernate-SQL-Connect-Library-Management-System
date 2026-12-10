package com.library.persistence.service;

/**
 * Command payload for registering or updating a library member.
 */
public record MemberUpsertCommand(
    String memberCode,
    String fullName,
    String email,
    boolean active,
    Integer maxConcurrentLoans
) {
}
