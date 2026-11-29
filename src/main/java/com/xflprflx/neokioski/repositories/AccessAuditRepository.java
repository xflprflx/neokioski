package com.xflprflx.neokioski.repositories;

import com.xflprflx.neokioski.models.access.AccessAudit;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AccessAuditRepository extends JpaRepository<AccessAudit, Long> {

    @Query("SELECT a FROM AccessAudit a ORDER BY a.occurredAt DESC, a.id DESC")
    List<AccessAudit> findRecent(Pageable pageable);
}
