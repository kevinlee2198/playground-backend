package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.user.repository.UserBlockRepository;
import com.wilton.playground.user.service.BlockedUserContextFactory;
import com.wilton.playground.user.service.BlockedUserContextImpl;
import graphql.GraphQLContext;
import graphql.execution.ExecutionContext;
import graphql.execution.instrumentation.parameters.InstrumentationFieldParameters;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.dataloader.DataLoader;
import org.dataloader.DataLoaderFactory;
import org.dataloader.DataLoaderRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class SubscriptionEventPrincipalInstrumentationTest {

    @Mock
    private InstrumentationFieldParameters parameters;

    @Mock
    private ExecutionContext executionContext;

    @Mock
    private BlockedUserContext.Factory blockedUserContextFactory;

    @Mock
    private UserBlockRepository userBlockRepository;

    private final DataLoaderRegistry dataLoaderRegistry = new DataLoaderRegistry();

    private SubscriptionEventPrincipalInstrumentation instrumentation;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(parameters.getExecutionContext()).thenReturn(executionContext);
        when(executionContext.getDataLoaderRegistry()).thenReturn(dataLoaderRegistry);
        instrumentation = new SubscriptionEventPrincipalInstrumentation(blockedUserContextFactory);
    }

    @Nested
    class BeginSubscribedFieldEvent {

        @Test
        void principalInContext_memoisedAttributesCleared() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            principal.attributes().put("league.roles", "memoised");
            when(executionContext.getGraphQLContext())
                    .thenReturn(GraphQLContext.newContext()
                            .of(AuthenticationGraphQlInterceptor.PRINCIPAL_KEY, principal)
                            .build());

            instrumentation.beginSubscribedFieldEvent(parameters, null);

            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void noPrincipalInContext_isNoOp() {
            when(executionContext.getGraphQLContext())
                    .thenReturn(GraphQLContext.newContext().build());

            assertThatNoException().isThrownBy(() -> instrumentation.beginSubscribedFieldEvent(parameters, null));
        }

        @Test
        void otherTypeUnderPrincipalKey_isNoOp() {
            when(executionContext.getGraphQLContext())
                    .thenReturn(GraphQLContext.newContext()
                            .of(AuthenticationGraphQlInterceptor.PRINCIPAL_KEY, "not-a-principal")
                            .build());

            assertThatNoException().isThrownBy(() -> instrumentation.beginSubscribedFieldEvent(parameters, null));
        }

        @Test
        void eachEvent_replacesTheBlockedUserContext_withoutLoadingIt() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            BlockedUserContext previous = mock(BlockedUserContext.class);
            when(userBlockRepository.findCounterpartIdsOf(principal.id())).thenReturn(Set.of());
            GraphQLContext context = GraphQLContext.newContext()
                    .of(AuthenticationGraphQlInterceptor.PRINCIPAL_KEY, principal)
                    .of(AuthenticationGraphQlInterceptor.BLOCKED_CONTEXT_KEY, previous)
                    .build();
            when(executionContext.getGraphQLContext()).thenReturn(context);

            new SubscriptionEventPrincipalInstrumentation(new BlockedUserContextFactory(userBlockRepository))
                    .beginSubscribedFieldEvent(parameters, null);

            BlockedUserContext fresh = context.get(AuthenticationGraphQlInterceptor.BLOCKED_CONTEXT_KEY);
            assertThat(fresh).isInstanceOf(BlockedUserContextImpl.class).isNotSameAs(previous);
            verifyNoInteractions(previous, userBlockRepository);
            fresh.getBlockedUserIds();
            verify(userBlockRepository).findCounterpartIdsOf(principal.id());
        }

        @Test
        void eachEvent_anonymousPrincipal_emptyContext() {
            GraphQLContext context = GraphQLContext.newContext()
                    .of(AuthenticationGraphQlInterceptor.PRINCIPAL_KEY, SecurityUtil.getAnonymousUser())
                    .of(AuthenticationGraphQlInterceptor.BLOCKED_CONTEXT_KEY, mock(BlockedUserContext.class))
                    .build();
            when(executionContext.getGraphQLContext()).thenReturn(context);

            new SubscriptionEventPrincipalInstrumentation(new BlockedUserContextFactory(userBlockRepository))
                    .beginSubscribedFieldEvent(parameters, null);

            assertThat((Object) context.get(AuthenticationGraphQlInterceptor.BLOCKED_CONTEXT_KEY))
                    .isSameAs(BlockedUserContext.empty());
        }

        @Test
        void eachEvent_noContextUnderTheKey_noneAdded() {
            GraphQLContext context = GraphQLContext.newContext()
                    .of(AuthenticationGraphQlInterceptor.PRINCIPAL_KEY, TestConstants.principal(1L))
                    .build();
            when(executionContext.getGraphQLContext()).thenReturn(context);

            instrumentation.beginSubscribedFieldEvent(parameters, null);

            assertThat(context.hasKey(AuthenticationGraphQlInterceptor.BLOCKED_CONTEXT_KEY))
                    .isFalse();
            verifyNoInteractions(blockedUserContextFactory);
        }

        @Test
        void eachEvent_clearsEveryDataLoaderCache() {
            when(executionContext.getGraphQLContext())
                    .thenReturn(GraphQLContext.newContext().build());
            AtomicInteger firstCalls = new AtomicInteger();
            AtomicInteger secondCalls = new AtomicInteger();
            DataLoader<Long, Long> first = dataLoaderRegistry.registerAndGet("first", countingLoader(firstCalls));
            DataLoader<Long, Long> second = dataLoaderRegistry.registerAndGet("second", countingLoader(secondCalls));
            loadOnce(first, 1L);
            loadOnce(second, 2L);

            instrumentation.beginSubscribedFieldEvent(parameters, null);
            loadOnce(first, 1L);
            loadOnce(second, 2L);

            assertThat(firstCalls).hasValue(2);
            assertThat(secondCalls).hasValue(2);
        }

        private DataLoader<Long, Long> countingLoader(AtomicInteger calls) {
            return DataLoaderFactory.newDataLoader((List<Long> keys) -> {
                calls.incrementAndGet();
                return CompletableFuture.completedFuture(keys);
            });
        }

        private void loadOnce(DataLoader<Long, Long> loader, Long key) {
            CompletableFuture<Long> value = loader.load(key);
            loader.dispatch();
            assertThat(value.join()).isEqualTo(key);
        }
    }
}
