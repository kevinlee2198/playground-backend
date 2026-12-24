package com.wilton.playground.integration.errors;

import org.springframework.boot.test.context.TestComponent;
import org.springframework.transaction.annotation.Transactional;

@TestComponent
public class ProbeTransaction {

    @Transactional
    public void run(Runnable step) {
        step.run();
    }
}
