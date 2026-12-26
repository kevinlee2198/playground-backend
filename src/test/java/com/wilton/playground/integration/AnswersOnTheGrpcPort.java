package com.wilton.playground.integration;

import dev.cerbos.api.v1.request.Request.ServerInfoRequest;
import dev.cerbos.api.v1.svc.CerbosServiceGrpc;
import dev.cerbos.sdk.CerbosContainer;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import org.testcontainers.containers.wait.strategy.AbstractWaitStrategy;

// Docker Desktop starts a container even when a process in WSL already uses one of its host ports. That port then
// stays dead for as long as the container runs, while a health check on another port succeeds.
class AnswersOnTheGrpcPort extends AbstractWaitStrategy {

    @Override
    protected void waitUntilReady() {
        String target = ((CerbosContainer) waitStrategyTarget).getTarget();
        ManagedChannel channel = Grpc.newChannelBuilder(target, InsecureChannelCredentials.create())
                .build();
        try {
            CerbosServiceGrpc.newBlockingStub(channel)
                    .withWaitForReady()
                    .withDeadlineAfter(startupTimeout)
                    .serverInfo(ServerInfoRequest.getDefaultInstance());
        } finally {
            channel.shutdownNow();
        }
    }
}
