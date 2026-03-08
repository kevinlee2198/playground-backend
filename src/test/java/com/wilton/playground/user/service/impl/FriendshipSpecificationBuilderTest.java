package com.wilton.playground.user.service.impl;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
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
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.jpa.domain.Specification;

public class FriendshipSpecificationBuilderTest {

    @Test
    void noStatusFilter_excludesBlocked() {
        Specification<Friendship> spec = FriendshipSpecificationBuilder.withFilter(null, "user-a");
        assertNotNull(spec);

        Root<Friendship> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        Path<Object> requesterPath = mock(Path.class);
        Path<Object> addresseePath = mock(Path.class);
        Path<Object> requesterIdPath = mock(Path.class);
        Path<Object> addresseeIdPath = mock(Path.class);
        Path<Object> statusPath = mock(Path.class);
        Predicate truePredicate = mock(Predicate.class);
        Predicate notBlockedPredicate = mock(Predicate.class);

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

        Root<Friendship> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        Path<Object> requesterPath = mock(Path.class);
        Path<Object> addresseePath = mock(Path.class);
        Path<Object> requesterIdPath = mock(Path.class);
        Path<Object> addresseeIdPath = mock(Path.class);
        Path<Object> statusPath = mock(Path.class);
        Predicate truePredicate = mock(Predicate.class);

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
