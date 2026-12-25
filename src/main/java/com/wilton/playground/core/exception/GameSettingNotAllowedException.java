package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameSettingNotAllowedException extends RefusedException {

    public GameSettingNotAllowedException() {
        super("This setting cannot be changed on a game recorded after it was played");
    }
}
