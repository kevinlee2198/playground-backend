package com.wilton.playground.integration.errors;

import org.springframework.boot.test.context.TestComponent;

@TestComponent
public class ProbeStep {

    private volatile Runnable step;

    public void set(Runnable step) {
        this.step = step;
    }

    void run() {
        step.run();
    }
}
