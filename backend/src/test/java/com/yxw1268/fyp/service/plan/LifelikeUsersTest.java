package com.yxw1268.fyp.service.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.yxw1268.fyp.service.plan.LifelikeUsers.Eats;
import com.yxw1268.fyp.service.plan.LifelikeUsers.Person;
import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/**
 * Do calorie targets come closer to the person over the weeks, for people who behave like people?
 * The bounds are what the engine reached when it was last changed, with a little room, so that a
 * change that makes it worse shows. See docs/energy-model.md for the numbers and what they mean.
 */
class LifelikeUsersTest {

    @Test
    void targetsComeCloserToTheRightOnesAndNobodyIsPushedAwayFromThem() {
        LifelikeUsers.World world = LifelikeUsers.World.USUAL;
        List<Person> formula = LifelikeUsers.live(world, false);
        List<Person> adapting = LifelikeUsers.live(world, true);
        System.out.println(LifelikeUsers.table("formula only", formula) + LifelikeUsers.table("adapting", adapting));

        Predicate<Person> follows = p -> p.eats == Eats.TO_PLAN;
        assertThat(at(adapting, 4, follows).median()).isLessThan(95);
        assertThat(at(adapting, 8, follows).median()).isLessThan(60);
        assertThat(at(adapting, 12, follows).median()).isLessThan(57);
        assertThat(at(adapting, 26, follows).median()).isLessThan(47);
        assertThat(at(adapting, 12, follows).within150()).isGreaterThan(85);

        // people who eat more than planned: never worse off than with no adaptation at all
        for (boolean logs : new boolean[] { true, false }) {
            Predicate<Person> over = p -> p.eats != Eats.TO_PLAN && p.logsFood == logs;
            for (int week : new int[] { 4, 12, 26 }) {
                assertThat(at(adapting, week, over).median()).as("week " + week + ", logs " + logs).isLessThanOrEqualTo(at(formula, week, over).median() + 10);
                assertThat(at(adapting, week, over).tooLow()).as("week " + week + ", logs " + logs).isLessThanOrEqualTo(at(formula, week, over).tooLow() + 3);
            }
        }
        // and targets don't jump about once they are there
        assertThat(at(adapting, 26, p -> true).move()).isLessThan(32);
    }

    private static LifelikeUsers.Summary at(List<Person> people, int week, Predicate<Person> who) {
        return LifelikeUsers.at(people, week, who);
    }
}
