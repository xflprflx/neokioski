package com.xflprflx.neokioski.repositories;

import com.xflprflx.neokioski.models.access.AccessProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface AccessProfileRepository extends JpaRepository<AccessProfile, Long> {

    Optional<AccessProfile> findByNameIgnoreCase(String name);

    /** Perfil de sistema (super administrador) criado pela V37; o mais antigo, se houver mais de um. */
    Optional<AccessProfile> findFirstBySystemProfileTrueOrderByIdAsc();

    @Query("SELECT COUNT(u) FROM User u WHERE u.profile.id = :profileId AND u.deleted = false")
    long countUsersByProfile(@org.springframework.data.repository.query.Param("profileId") Long profileId);
}
