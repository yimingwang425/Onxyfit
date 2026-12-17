package com.yxw1268.fyp.service.plan;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Something the user asked for that applies to the current week only.
 *
 * @param maxSessions the most training sessions they can do this week, or null
 * @param avoid a body area to leave out this week: "UPPER", "LOWER", or null
 * @param moves sessions moved to another day this week, in the order asked
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WeekConstraint(Integer maxSessions, String avoid, List<Move> moves) {
    public static final String UPPER = "UPPER";
    public static final String LOWER = "LOWER";

    /** The session of day {@code from} is done on day {@code to} instead (0 = Sunday). */
    public record Move(int from, int to) {}

    public WeekConstraint {
        moves = moves == null ? List.of() : List.copyOf(moves);
    }

    public WeekConstraint(Integer maxSessions, String avoid) {
        this(maxSessions, avoid, List.of());
    }

    public boolean isEmpty() {
        return maxSessions == null && avoid == null && moves.isEmpty();
    }

    /** This constraint with one more move. */
    public WeekConstraint withMove(Move move) {
        List<Move> all = new ArrayList<>(moves);
        all.add(move);
        return new WeekConstraint(maxSessions, avoid, all);
    }
}
