package com.wilton.playground.user.service;

/**
 * What is known of somebody who plays: the name somebody typed in, the account, or both for a guest who has got an
 * account.
 */
public record PersonToShow(String typedName, Long accountId, String accountName) {}
