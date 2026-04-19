package com.wilton.playground.league.exception;

public class OrganizationNotFoundException extends RuntimeException {

    public OrganizationNotFoundException(Long id) {
        super("Organization " + id + " not found");
    }
}
