package com.wilton.playground.common.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;

public record Scrollable(ScrollPosition position, Limit limit, Sort sort) {}
