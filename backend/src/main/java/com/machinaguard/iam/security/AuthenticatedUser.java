package com.machinaguard.iam.security;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import com.machinaguard.iam.domain.Role;

/**
 * The authenticated caller.
 *
 * <p>Carries the organization id so that tenant scoping needs no database
 * lookup on every request. This is the single source of the organization id for
 * all tenant-scoped queries -- it is never accepted from a request parameter,
 * because a parameter is forgeable and a token claim is signed.
 */
public record AuthenticatedUser(
        UUID userId, UUID organizationId, String email, Role role, String fullName)
        implements UserDetails {

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(role.authority()));
    }

    /** Not available: the hash is never loaded into the principal. */
    @Override
    public String getPassword() {
        return null;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }
}
