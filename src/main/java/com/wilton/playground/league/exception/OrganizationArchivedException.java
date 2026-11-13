package com.wilton.playground.league.exception;

public class OrganizationArchivedException extends RuntimeException {

    public OrganizationArchivedException(Long organizationId) {
        super("Organization " + organizationId + " is archived");
    }
}
