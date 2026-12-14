package com.yxw1268.fyp.domain.enumeration;

/**
 * How a user reacted. UP and DOWN are explicit ratings; ACCEPTED and DECLINED are what they did
 * with a proposal, and UNDONE that they took back a change the coach made at once. The last three
 * are recorded by the server, never sent by the app.
 */
public enum AiSignal {
    UP,
    DOWN,
    ACCEPTED,
    DECLINED,
    UNDONE;

    public boolean isExplicit() {
        return this == UP || this == DOWN;
    }
}
