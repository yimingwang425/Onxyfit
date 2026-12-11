package com.yxw1268.fyp.domain.enumeration;

/**
 * How a user reacted. UP and DOWN are explicit ratings; ACCEPTED and DECLINED are what they did
 * with an assistant proposal, recorded by the server, never sent by the app.
 */
public enum AiSignal {
    UP,
    DOWN,
    ACCEPTED,
    DECLINED;

    public boolean isExplicit() {
        return this == UP || this == DOWN;
    }
}
