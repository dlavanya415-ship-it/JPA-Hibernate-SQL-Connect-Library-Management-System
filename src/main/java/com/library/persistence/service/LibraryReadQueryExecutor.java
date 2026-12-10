package com.library.persistence.service;

import com.library.persistence.config.CacheConfig;
import com.library.persistence.dto.BookDto;
import com.library.persistence.dto.CatalogInventoryDto;
import com.library.persistence.dto.LoanDto;
import com.library.persistence.dto.LoanMetricsDto;
import com.library.persistence.dto.MemberDto;
import com.library.persistence.mapper.LibraryDtoMapper;
import com.library.persistence.repository.BookJpaRepository;
import com.library.persistence.repository.InventoryAggregate;
import com.library.persistence.repository.LoanJpaRepository;
import com.library.persistence.repository.LoanSummaryAggregate;
import com.library.persistence.repository.MemberJpaRepository;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Read-only transactional query executor that maps JPA entities to immutable DTOs
 * inside {@code @Transactional(readOnly = true)} boundaries and applies bounded
 * {@code @Cacheable} caching to high-frequency point lookups and aggregates.
 */
@Service
public class LibraryReadQueryExecutor {

    private final BookJpaRepository bookRepository;
    private final MemberJpaRepository memberRepository;
    private final LoanJpaRepository loanRepository;
    private final LibraryDtoMapper dtoMapper;

    public LibraryReadQueryExecutor(
        BookJpaRepository bookRepository,
        MemberJpaRepository memberRepository,
        LoanJpaRepository loanRepository,
        LibraryDtoMapper dtoMapper
    ) {
        this.bookRepository = bookRepository;
        this.memberRepository = memberRepository;
        this.loanRepository = loanRepository;
        this.dtoMapper = dtoMapper;
    }

    @Transactional(readOnly = true)
    @Cacheable(
        cacheNames = CacheConfig.CACHE_BOOKS_BY_ISBN,
        key = "#normalizedIsbn",
        unless = "#result == null || #result.isEmpty()"
    )
    public Optional<BookDto> findBookByNormalizedIsbn(String normalizedIsbn) {
        return bookRepository.findByNormalizedIsbn(normalizedIsbn).map(dtoMapper::toBookDto);
    }

    @Transactional(readOnly = true)
    @Cacheable(
        cacheNames = CacheConfig.CACHE_DISTINCT_CATEGORIES,
        key = "'all'",
        unless = "#result == null || #result.isEmpty()"
    )
    public List<String> findDistinctCategories() {
        List<String> categories = bookRepository.findDistinctCategories();
        return categories != null ? List.copyOf(categories) : List.of();
    }

    @Transactional(readOnly = true)
    @Cacheable(
        cacheNames = CacheConfig.CACHE_CATALOG_SUMMARY,
        key = "#normalizedCategory == null ? '__ALL__' : #normalizedCategory.toLowerCase()",
        unless = "#result == null"
    )
    public CatalogInventoryDto getCatalogInventory(String normalizedCategory) {
        InventoryAggregate aggregate = bookRepository.aggregateInventoryByCategory(normalizedCategory);
        return dtoMapper.toCatalogInventoryDto(normalizedCategory, aggregate);
    }

    @Transactional(readOnly = true)
    public Page<BookDto> searchBooks(
        String keyword,
        String category,
        Integer minYear,
        Integer maxYear,
        boolean onlyAvailable,
        Pageable pageable
    ) {
        return bookRepository
            .searchCatalog(keyword, category, minYear, maxYear, onlyAvailable, pageable)
            .map(dtoMapper::toBookDto);
    }

    @Transactional(readOnly = true)
    @Cacheable(
        cacheNames = CacheConfig.CACHE_MEMBERS_BY_CODE,
        key = "#normalizedMemberCode",
        unless = "#result == null || #result.isEmpty()"
    )
    public Optional<MemberDto> findMemberByNormalizedCode(String normalizedMemberCode) {
        return memberRepository.findByMemberCode(normalizedMemberCode).map(dtoMapper::toMemberDto);
    }

    @Transactional(readOnly = true)
    public Page<LoanDto> findActiveLoans(
        String normalizedMemberCode,
        String normalizedIsbn,
        Pageable pageable,
        LocalDate asOfDate
    ) {
        return loanRepository
            .findActiveLoans(normalizedMemberCode, normalizedIsbn, pageable)
            .map(entity -> dtoMapper.toLoanDto(entity, asOfDate));
    }

    @Transactional(readOnly = true)
    public Page<LoanDto> findOverdueLoans(
        LocalDate asOfDate,
        String normalizedMemberCode,
        Pageable pageable
    ) {
        return loanRepository
            .findOverdueLoans(asOfDate, normalizedMemberCode, pageable)
            .map(entity -> dtoMapper.toLoanDto(entity, asOfDate));
    }

    @Transactional(readOnly = true)
    @Cacheable(
        cacheNames = CacheConfig.CACHE_LOAN_SUMMARY,
        key = "#asOfDate.toString()",
        unless = "#result == null"
    )
    public LoanMetricsDto getLoanMetrics(LocalDate asOfDate) {
        LoanSummaryAggregate summary = loanRepository.aggregateLoanSummary(asOfDate);
        return dtoMapper.toLoanMetricsDto(asOfDate, summary);
    }
}
