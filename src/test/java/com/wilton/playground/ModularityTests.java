package com.wilton.playground;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

@Tag("conventions")
class ModularityTests {

    @Test
    void verifyModularity() {
        ApplicationModules.of(PlaygroundApplication.class, ApplicationModules.Filters.withoutModule("configuration"))
                .verify();
    }
}
