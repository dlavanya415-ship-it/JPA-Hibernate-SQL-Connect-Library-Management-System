package com.library.persistence.repository;

import com.library.persistence.entity.BookEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link BookEntity} with custom JPQL queries
 * for filtered catalog pagination, distinct categories, aggregate copy counts,
 * and normalized ISBN lookup.
 */
@Repository
public interface BookJpaRepository extends JpaRepository<BookEntity, Long> {

    /**
     * Searches the catalog with optional keyword (title/author/normalized ISBN),
     * category, publication year bounds, and availability flag, with database-level pagination.
     */
    @Query("""
        SELECT b FROM BookEntity b
        WHERE (:keyword IS NULL OR :keyword = ''
               OR LOWER(b.title) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(b.author) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(b.isbnNormalized) LIKE LOWER(CONCAT('%', :keyword, '%')))
          AND (:category IS NULL OR :category = '' OR LOWER(b.category) = LOWER(:category))
          AND (:minYear IS NULL OR b.publicationYear >= :minYear)
          AND (:maxYear IS NULL OR b.publicationYear <= :maxYear)
          AND (:onlyAvailable = false OR b.availableCopies > 0)
        """)
    Page<BookEntity> searchCatalog(
        @Param("keyword") String keyword,
        @Param("category") String category,
        @Param("minYear") Integer minYear,
        @Param("maxYear") Integer maxYear,
        @Param("onlyAvailable") boolean onlyAvailable,
        Pageable pageable
    );

    /**
     * Returns sorted distinct book categories currently present in the database.
     */
    @Query("SELECT DISTINCT b.category FROM BookEntity b ORDER BY b.category ASC")
    List<String> findDistinctCategories();

    /**
     * Computes aggregate total copy count across all cataloged titles (0 when empty).
     */
    @Query("SELECT COALESCE(SUM(b.totalCopies), 0L) FROM BookEntity b")
    long sumTotalCopies();

    /**
     * Computes aggregate available copy count across all cataloged titles (0 when empty).
     */
    @Query("SELECT COALESCE(SUM(b.availableCopies), 0L) FROM BookEntity b")
    long sumAvailableCopies();

    /**
     * Computes distinct title count, total copies, and available copies optionally filtered by category.
     */
    @Query("""
        SELECT new com.library.persistence.repository.InventoryAggregate(
            COUNT(b),
            COALESCE(SUM(b.totalCopies), 0L),
            COALESCE(SUM(b.availableCopies), 0L)
        )
        FROM BookEntity b
        WHERE (:category IS NULL OR :category = '' OR LOWER(b.category) = LOWER(:category))
        """)
    InventoryAggregate aggregateInventoryByCategory(@Param("category") String category);

    /**
     * Looks up a single book by its pre-normalized ISBN-10 or ISBN-13 key using the unique index.
     */
    @Query("SELECT b FROM BookEntity b WHERE b.isbnNormalized = :isbnNormalized")
    Optional<BookEntity> findByNormalizedIsbn(@Param("isbnNormalized") String isbnNormalized);

    /**
     * Checks whether a normalized ISBN already exists in the catalog.
     */
    @Query("SELECT CASE WHEN COUNT(b) > 0 THEN true ELSE false END FROM BookEntity b WHERE b.isbnNormalized = :isbnNormalized")
    boolean existsByNormalizedIsbn(@Param("isbnNormalized") String isbnNormalized);

    /**
     * Deletes a book directly by its normalized ISBN key.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM BookEntity b WHERE b.isbnNormalized = :isbnNormalized")
    int deleteByNormalizedIsbn(@Param("isbnNormalized") String isbnNormalized);
}
