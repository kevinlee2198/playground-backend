package com.wilton.playground.user.service;

/** What one viewer gets of a person: a name or null, and an account or null. It does not say why one is missing. */
public record ShownPerson(String name, Long accountId) {}
