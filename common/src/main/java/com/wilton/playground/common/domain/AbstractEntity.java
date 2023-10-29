package com.wilton.playground.common.domain;

import jakarta.persistence.MappedSuperclass;

@MappedSuperclass
public abstract class AbstractEntity<T> {
    public abstract T getId();
}
