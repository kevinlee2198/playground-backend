package com.wilton.playground.user.service;

import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClientResponseException;

/** The sign-in server answered a removal with something other than "removed" or "not found". */
public class AccountNotRemovedException extends RestClientResponseException {

    public AccountNotRemovedException(HttpStatusCode status) {
        super("The account was not removed", status, "", null, null, null);
    }
}
