package com.wilton.playground.user.service.impl;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.user.controller.dto.FriendshipFilterInput;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.jpa.domain.Specification;

public class FriendshipSpecificationBuilderTest {

    @Mock
    private Root<Friendship> root;

    @Mock
    private CriteriaQuery<?> query;

    @Mock
    private CriteriaBuilder cb;

    @Mock
    private Path<Object> requesterPath;

    @Mock
    private Path<Object> addresseePath;

    @Mock
    private Path<Object> requesterIdPath;

    @Mock
    private Path<Object> addresseeIdPath;

    @Mock
    private Path<Object> statusPath;

    @Mock
    private Predicate truePredicate;

    @Mock
    private Predicate notBlockedPredicate;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void noStatusFilter_excludesBlocked() {
        Specification<Friendship> spec = FriendshipSpecificationBuilder.withFilter(null, "user-a");
        assertNotNull(spec);

        when(root.get("requester")).thenReturn(requesterPath);
        when(root.get("addressee")).thenReturn(addresseePath);
        when(requesterPath.get("id")).thenReturn(requesterIdPath);
        when(addresseePath.get("id")).thenReturn(addresseeIdPath);
        when(root.get("friendshipStatus")).thenReturn(statusPath);
        when(cb.equal(requesterIdPath, "user-a")).thenReturn(truePredicate);
        when(cb.equal(addresseeIdPath, "user-a")).thenReturn(truePredicate);
        when(cb.or(truePredicate, truePredicate)).thenReturn(truePredicate);
        when(cb.notEqual(statusPath, FriendshipStatus.BLOCKED)).thenReturn(notBlockedPredicate);
        when(cb.and(ArgumentMatchers.<Predicate[]>any())).thenReturn(truePredicate);

        spec.toPredicate(root, query, cb);

        verify(cb).notEqual(statusPath, FriendshipStatus.BLOCKED);
    }

    @Test
    void statusFilterBlocked_doesNotExcludeBlocked() {
        FriendshipFilterInput filter = new FriendshipFilterInput(FriendshipStatus.BLOCKED, null);
        Specification<Friendship> spec = FriendshipSpecificationBuilder.withFilter(filter, "user-a");

        when(root.get("requester")).thenReturn(requesterPath);
        when(root.get("addressee")).thenReturn(addresseePath);
        when(requesterPath.get("id")).thenReturn(requesterIdPath);
        when(addresseePath.get("id")).thenReturn(addresseeIdPath);
        when(root.get("friendshipStatus")).thenReturn(statusPath);
        when(cb.equal(statusPath, FriendshipStatus.BLOCKED)).thenReturn(truePredicate);
        when(cb.equal(requesterIdPath, "user-a")).thenReturn(truePredicate);
        when(cb.equal(addresseeIdPath, "user-a")).thenReturn(truePredicate);
        when(cb.or(truePredicate, truePredicate)).thenReturn(truePredicate);
        when(cb.and(ArgumentMatchers.<Predicate[]>any())).thenReturn(truePredicate);

        spec.toPredicate(root, query, cb);

        verify(cb, never()).notEqual(statusPath, FriendshipStatus.BLOCKED);
    }
}
