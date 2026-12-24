package com.wilton.playground.integration.errors;

import static com.wilton.playground.integration.errors.ProbeConfiguration.MARKER;

import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.geo.LocationRepository;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Flux;

@TestComponent
@Controller
class ProbeController {

    private final LocationRepository locationRepository;
    private final ProbeStep step;

    @Autowired
    ProbeController(LocationRepository locationRepository, ProbeStep step) {
        this.locationRepository = locationRepository;
        this.step = step;
    }

    enum ProbeFailure {
        NONE,
        ACCESS_DENIED,
        BROKEN_CONSTRAINT,
        ILLEGAL_ARGUMENT,
        ILLEGAL_STATE,
        NOT_FOUND
    }

    enum ProbeMoment {
        SUBSCRIBE,
        EVENT,
        END
    }

    record Probe(Long id, ProbeFailure failure) {}

    record ProbeRefusalGraphQLDto(String message) {}

    @QueryMapping("probe")
    public Probe probe(@Argument ProbeFailure failure) {
        return new Probe(1L, failure);
    }

    @QueryMapping
    public Probe failingProbe(@Argument ProbeFailure failure) {
        fail(failure);
        return new Probe(1L, ProbeFailure.NONE);
    }

    @QueryMapping
    public boolean probeStep() {
        step.run();
        return true;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping("probe")
    public Object probeMutation(@Argument ProbeFailure failure) {
        return failingProbe(failure);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object probeOutsideItsUnion() {
        return new ProbeRefusalGraphQLDto(MARKER);
    }

    @SubscriptionMapping
    public Flux<Probe> probeEvents(@Argument ProbeFailure failure, @Argument ProbeMoment moment) {
        Probe fine = new Probe(2L, ProbeFailure.NONE);
        return switch (moment) {
            case SUBSCRIBE -> Flux.defer(() -> Flux.just(failingProbe(failure)));
            case EVENT -> Flux.just(new Probe(1L, failure), fine);
            case END -> Flux.concat(Flux.just(fine), Flux.defer(() -> Flux.just(failingProbe(failure))));
        };
    }

    @SchemaMapping(typeName = "Probe")
    public String nested(Probe probe) {
        fail(probe.failure());
        return "fine";
    }

    @BatchMapping(typeName = "Probe")
    public Map<Probe, String> batched(List<Probe> probes) {
        fail(probes.getFirst().failure());
        return Map.of();
    }

    @SchemaMapping(typeName = "Probe")
    public Object number(Probe probe) {
        return MARKER;
    }

    @SchemaMapping(typeName = "Probe")
    public Object labels(Probe probe) {
        return MARKER;
    }

    private void fail(ProbeFailure failure) {
        switch (failure) {
            case NONE -> {}
            case ACCESS_DENIED -> throw new AccessDeniedException(MARKER);
            case BROKEN_CONSTRAINT -> breakAUniqueIndex();
            case ILLEGAL_ARGUMENT -> throw new IllegalArgumentException(MARKER);
            case ILLEGAL_STATE -> throw new IllegalStateException(MARKER);
            case NOT_FOUND -> throw new ResourceNotFoundException("probe", "name", MARKER);
        }
    }

    private void breakAUniqueIndex() {
        locationRepository.saveAndFlush(locationInTheMarkedStreet());
        locationRepository.saveAndFlush(locationInTheMarkedStreet());
    }

    private static Location locationInTheMarkedStreet() {
        Address address = new Address();
        address.setStreet(MARKER);
        Location location = new Location();
        location.setAddress(address);
        return location;
    }
}
