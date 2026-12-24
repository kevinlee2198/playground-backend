package com.wilton.playground.statistic.exception;

import com.wilton.playground.common.exception.RefusedException;

public class StatsNotAcceptedException extends RefusedException {

    public StatsNotAcceptedException() {
        super("The statistics cannot be saved as they were sent");
    }
}
