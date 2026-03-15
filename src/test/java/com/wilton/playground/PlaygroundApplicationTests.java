package com.wilton.playground;

import com.wilton.playground.integration.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;

/**
 * Smoke test that verifies the Spring application context loads successfully.
 * Extends {@link AbstractIntegrationTest} to share its context (PostGIS, Cerbos, mocked JWT/S3).
 */
class PlaygroundApplicationTests extends AbstractIntegrationTest {

    @Test
    void contextLoads() {}
}
