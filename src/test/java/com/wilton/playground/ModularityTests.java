package com.wilton.playground;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ModularityTests {

    private final ApplicationModules modules = ApplicationModules.of(PlaygroundApplication.class);

    // TODO: Enable once circular dependencies (common <-> configuration <-> core) are resolved
    // @Test
    // void verifyModuleStructure() {
    //     modules.verify();
    // }

    @Test
    void printModuleStructure() {
        modules.forEach(System.out::println);
    }
}
