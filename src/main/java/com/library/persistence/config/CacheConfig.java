package com.library.persistence.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Configures controlled, bounded Caffeine caching driven entirely by
 * externalized {@link LibraryPersistenceProperties.CacheProperties}.
 */
@Configuration
@EnableCaching
public class CacheConfig {

    private static final Logger log = LoggerFactory.getLogger(CacheConfig.class);

    public static final String CACHE_BOOKS_BY_ISBN = "booksByIsbn";
    public static final String CACHE_DISTINCT_CATEGORIES = "distinctCategories";
    public static final String CACHE_CATALOG_SUMMARY = "catalogSummary";
    public static final String CACHE_MEMBERS_BY_CODE = "membersByCode";
    public static final String CACHE_LOAN_SUMMARY = "loanSummary";

    public static final List<String> ALL_CACHE_NAMES = List.of(
        CACHE_BOOKS_BY_ISBN,
        CACHE_DISTINCT_CATEGORIES,
        CACHE_CATALOG_SUMMARY,
        CACHE_MEMBERS_BY_CODE,
        CACHE_LOAN_SUMMARY
    );

    @Bean
    public CacheManager cacheManager(LibraryPersistenceProperties properties) {
        LibraryPersistenceProperties.CacheProperties cacheProps = properties.getCache();
        if (!cacheProps.isEnabled()) {
            log.info("Library caching disabled via library.persistence.cache.enabled=false (using NoOpCacheManager).");
            return new NoOpCacheManager();
        }

        Caffeine<Object, Object> builder = Caffeine.newBuilder()
            .expireAfterWrite(cacheProps.getTtlSeconds(), TimeUnit.SECONDS)
            .maximumSize(cacheProps.getMaxEntries());

        if (cacheProps.isRecordStats()) {
            builder.recordStats();
        }

        CaffeineCacheManager manager = new CaffeineCacheManager();
        manager.setCaffeine(builder);
        manager.setCacheNames(ALL_CACHE_NAMES);
        manager.setAllowNullValues(false);

        log.info("Configured Caffeine CacheManager (ttl={}s, maxEntries={}, recordStats={}, caches={}).",
            cacheProps.getTtlSeconds(), cacheProps.getMaxEntries(), cacheProps.isRecordStats(), ALL_CACHE_NAMES);
        return manager;
    }
}
