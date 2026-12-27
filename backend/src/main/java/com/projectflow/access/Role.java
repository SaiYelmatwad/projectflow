package com.projectflow.access;

/** Declared from least to most privileged. */
public enum Role {
    VIEWER, MEMBER, ADMIN, OWNER;

    public boolean atLeast(Role required) {
        return compareTo(required) >= 0;
    }
}
