package com.library.persistence.repository;

import com.library.persistence.entity.LoanEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link LoanEntity} with custom JPQL queries
 * for active loans, overdue loans, member concurrency counts, and aggregate fines.
 */
@Repository
public interface LoanJpaRepository extends JpaRepository<LoanEntity, Long> {

    @Query("SELECT l FROM LoanEntity l JOIN FETCH l.book JOIN FETCH l.member WHERE l.id = :loanId")
    Optional<LoanEntity> findByIdWithAssociations(@Param("loanId") Long loanId);

    @Query(
        value = """
            SELECT l FROM LoanEntity l
            JOIN FETCH l.book b
            JOIN FETCH l.member m
            WHERE l.status = com.library.persistence.entity.LoanStatus.ACTIVE
              AND (:memberCode IS NULL OR :memberCode = '' OR m.memberCode = :memberCode)
              AND (:isbnNormalized IS NULL OR :isbnNormalized = '' OR b.isbnNormalized = :isbnNormalized)
            """,
        countQuery = """
            SELECT COUNT(l) FROM LoanEntity l
            JOIN l.book b
            JOIN l.member m
            WHERE l.status = com.library.persistence.entity.LoanStatus.ACTIVE
              AND (:memberCode IS NULL OR :memberCode = '' OR m.memberCode = :memberCode)
              AND (:isbnNormalized IS NULL OR :isbnNormalized = '' OR b.isbnNormalized = :isbnNormalized)
            """
    )
    Page<LoanEntity> findActiveLoans(
        @Param("memberCode") String memberCode,
        @Param("isbnNormalized") String isbnNormalized,
        Pageable pageable
    );

    @Query(
        value = """
            SELECT l FROM LoanEntity l
            JOIN FETCH l.book b
            JOIN FETCH l.member m
            WHERE l.status = com.library.persistence.entity.LoanStatus.ACTIVE
              AND l.dueDate < :asOfDate
              AND (:memberCode IS NULL OR :memberCode = '' OR m.memberCode = :memberCode)
            """,
        countQuery = """
            SELECT COUNT(l) FROM LoanEntity l
            JOIN l.member m
            WHERE l.status = com.library.persistence.entity.LoanStatus.ACTIVE
              AND l.dueDate < :asOfDate
              AND (:memberCode IS NULL OR :memberCode = '' OR m.memberCode = :memberCode)
            """
    )
    Page<LoanEntity> findOverdueLoans(
        @Param("asOfDate") LocalDate asOfDate,
        @Param("memberCode") String memberCode,
        Pageable pageable
    );

    @Query("""
        SELECT COUNT(l) FROM LoanEntity l
        WHERE l.member.id = :memberId
          AND l.status = com.library.persistence.entity.LoanStatus.ACTIVE
        """)
    long countActiveLoansByMemberId(@Param("memberId") Long memberId);

    @Query("""
        SELECT COUNT(l) FROM LoanEntity l
        WHERE l.member.id = :memberId
          AND l.status = com.library.persistence.entity.LoanStatus.ACTIVE
          AND l.dueDate < :asOfDate
        """)
    long countOverdueLoansByMemberId(
        @Param("memberId") Long memberId,
        @Param("asOfDate") LocalDate asOfDate
    );

    @Query("""
        SELECT CASE WHEN COUNT(l) > 0 THEN true ELSE false END
        FROM LoanEntity l
        WHERE l.member.id = :memberId
          AND l.book.id = :bookId
          AND l.status = com.library.persistence.entity.LoanStatus.ACTIVE
        """)
    boolean existsActiveLoanForMemberAndBook(
        @Param("memberId") Long memberId,
        @Param("bookId") Long bookId
    );

    @Query("""
        SELECT new com.library.persistence.repository.LoanSummaryAggregate(
            COUNT(l),
            COALESCE(SUM(CASE WHEN l.status = com.library.persistence.entity.LoanStatus.ACTIVE THEN 1L ELSE 0L END), 0L),
            COALESCE(SUM(CASE WHEN l.status = com.library.persistence.entity.LoanStatus.ACTIVE AND l.dueDate < :asOfDate THEN 1L ELSE 0L END), 0L),
            SUM(l.fineAccrued)
        )
        FROM LoanEntity l
        """)
    LoanSummaryAggregate aggregateLoanSummary(@Param("asOfDate") LocalDate asOfDate);
}
