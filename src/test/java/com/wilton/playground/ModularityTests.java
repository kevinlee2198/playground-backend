package com.wilton.playground;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ModularityTests {

    @Test
    void verifyModularity() {
        ApplicationModules.of(PlaygroundApplication.class, ApplicationModules.Filters.withoutModule("configuration"))
                .verify();
    }
}
