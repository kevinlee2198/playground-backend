package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameSettingNotAllowedException extends RefusedException {

    public GameSettingNotAllowedException() {
        super("A game recorded after it was played does not allow this setting");
    }
}
