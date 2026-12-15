package com.machinaguard.iam.repo;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.machinaguard.iam.domain.User;

public interface UserRepository extends JpaRepository<User, UUID> {

    /**
     * Fetches the organization eagerly for this one query.
     *
     * <p>Authentication needs the organization id to build the principal, and a
     * lazy load there would run a second query on every single request.
     */
    @Query("select u from User u join fetch u.organization where u.email = :email")
    Optional<User> findByEmailWithOrganization(String email);

    Optional<User> findByIdAndOrganization_Id(UUID id, UUID organizationId);

    boolean existsByEmail(String email);
}
