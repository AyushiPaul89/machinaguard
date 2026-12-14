package com.machinaguard.common.error;

import org.springframework.http.HttpStatus;

/** A business rule forbids the request, e.g. a duplicate asset code. */
public class ConflictException extends BusinessException {

    public ConflictException(String code, String message) {
        super(HttpStatus.CONFLICT, code, message);
    }
}
