package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class OrganizationNotFoundException extends RefusedException {

    public OrganizationNotFoundException(Long id) {
        super("Organization " + id + " not found");
    }
}
