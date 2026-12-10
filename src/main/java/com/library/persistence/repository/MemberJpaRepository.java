package com.library.persistence.repository;

import com.library.persistence.entity.MemberEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Spring Data JPA repository for {@link MemberEntity}.
 */
@Repository
public interface MemberJpaRepository extends JpaRepository<MemberEntity, Long> {

    @Query("SELECT m FROM MemberEntity m WHERE m.memberCode = :memberCode")
    Optional<MemberEntity> findByMemberCode(@Param("memberCode") String memberCode);

    @Query("SELECT m FROM MemberEntity m WHERE m.email = :email")
    Optional<MemberEntity> findByEmail(@Param("email") String email);

    @Query("""
        SELECT m FROM MemberEntity m
        WHERE (:keyword IS NULL OR :keyword = ''
               OR LOWER(m.fullName) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(m.memberCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(m.email) LIKE LOWER(CONCAT('%', :keyword, '%')))
          AND (:onlyActive = false OR m.active = true)
        """)
    Page<MemberEntity> searchMembers(
        @Param("keyword") String keyword,
        @Param("onlyActive") boolean onlyActive,
        Pageable pageable
    );
}
