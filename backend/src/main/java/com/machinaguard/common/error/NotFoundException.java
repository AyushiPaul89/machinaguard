package com.machinaguard.common.error;

import org.springframework.http.HttpStatus;

/**
 * Resource does not exist, or exists in another tenant.
 *
 * <p>Deliberately used for cross-tenant access too. Returning 403 there would
 * confirm the resource exists, leaking information across tenants; 404 reveals
 * nothing. See {@code docs/PERMISSION_MATRIX.md} rule 0.
 */
public class NotFoundException extends BusinessException {

    public NotFoundException(String resource, Object id) {
        super(HttpStatus.NOT_FOUND, "NOT_FOUND", "%s not found: %s".formatted(resource, id));
    }
}
