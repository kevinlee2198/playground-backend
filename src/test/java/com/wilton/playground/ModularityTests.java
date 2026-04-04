package com.wilton.playground;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ModularityTests {

    @Test
    void printModuleStructure() {
        ApplicationModules modules = ApplicationModules.of(PlaygroundApplication.class);
        modules.forEach(System.out::println);
    }
}
