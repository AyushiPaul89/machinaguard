package com.machinaguard.iam.domain;

public enum UserStatus {
    /** Can authenticate. */
    ACTIVE,
    /** Created but has not set a password yet. */
    INVITED,
    /** Retained for audit history; cannot authenticate. */
    DISABLED
}
