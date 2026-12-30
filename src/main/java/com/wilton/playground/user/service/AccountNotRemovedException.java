package com.wilton.playground.user.service;

import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClientResponseException;

public class AccountNotRemovedException extends RestClientResponseException {

    public AccountNotRemovedException(HttpStatusCode status) {
        super("The account was not removed", status, "", null, null, null);
    }
}
