package com.library.persistence;

import com.library.persistence.config.LibraryPersistenceProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * Spring Boot entry point for the Library Management System SQL Connect persistence module.
 */
@SpringBootApplication
@EnableConfigurationProperties(LibraryPersistenceProperties.class)
public class LibraryApplication {

    public static void main(String[] args) {
        SpringApplication.run(LibraryApplication.class, args);
    }
}
