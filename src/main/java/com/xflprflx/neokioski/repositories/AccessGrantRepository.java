package com.xflprflx.neokioski.repositories;

import com.xflprflx.neokioski.models.access.AccessGrant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface AccessGrantRepository extends JpaRepository<AccessGrant, Long> {

    /** Concessões vigentes (não revogadas e dentro do período) de um usuário. */
    @Query("SELECT g FROM AccessGrant g WHERE g.user.id = :userId AND g.revokedAt IS NULL "
            + "AND g.validFrom <= :now AND g.validUntil > :now")
    List<AccessGrant> findActiveByUser(@Param("userId") Long userId, @Param("now") Instant now);

    /** Histórico completo do usuário, mais recentes primeiro. */
    @Query("SELECT g FROM AccessGrant g LEFT JOIN FETCH g.grantedBy LEFT JOIN FETCH g.revokedBy "
            + "WHERE g.user.id = :userId ORDER BY g.createdAt DESC, g.id DESC")
    List<AccessGrant> findHistoryByUser(@Param("userId") Long userId);

    List<AccessGrant> findByBatchId(String batchId);
}
