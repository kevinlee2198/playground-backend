package com.wilton.playground.domain;

import jakarta.persistence.MappedSuperclass;

@MappedSuperclass
public abstract class AbstractEntity<T> {
    public abstract T getId();
}
