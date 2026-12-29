package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class OrganizationArchivedException extends RefusedException {

    public OrganizationArchivedException(Long organizationId) {
        super("Organization " + organizationId + " is archived");
    }
}
