package com.yxw1268.fyp.service.training;

import static org.assertj.core.api.Assertions.assertThat;

import com.yxw1268.fyp.service.training.Progression.Warmup;
import java.util.List;
import org.junit.jupiter.api.Test;

class WarmupTest {

    private static Exercise lift(String id) {
        return ExerciseLibrary.find(id).orElseThrow();
    }

    @Test
    void aHeavySquatRampsFromTheEmptyBarOnThePlateGrid() {
        assertThat(Progression.warmups(lift("back_squat"), 100.0, false)).containsExactly(
            new Warmup(20, 10),
            new Warmup(50, 8),
            new Warmup(70, 5),
            new Warmup(85, 2)
        );
        // 62.5 kg: 31.25 -> 30, 43.75 -> 42.5, 53.1 -> 52.5
        assertThat(Progression.warmups(lift("back_squat"), 62.5, false)).extracting(Warmup::weightKg).containsExactly(20.0, 30.0, 42.5, 52.5);
    }

    @Test
    void aLightLiftSkipsStepsThatWouldRepeatAndALoadAtTheBarNeedsNone() {
        // 30 kg: 50% and 70% are the bar again
        assertThat(Progression.warmups(lift("back_squat"), 30.0, false)).containsExactly(new Warmup(20, 10), new Warmup(25, 2));
        assertThat(Progression.warmups(lift("back_squat"), 20.0, false)).isEmpty();
        assertThat(Progression.warmups(lift("back_squat"), null, false)).isEmpty();
    }

    @Test
    void poundsLandOnThePoundGrid() {
        // 225 lb: 45 lb bar, 110, 155, 190 lb
        double lb = 0.45359237;
        List<Warmup> w = Progression.warmups(lift("back_squat"), 225 * lb, true);
        assertThat(w).extracting(x -> Math.round(x.weightKg() / lb)).containsExactly(45L, 110L, 155L, 190L);
    }

    @Test
    void onlyWeightedCompoundLiftsAreWarmedUp() {
        Exercise isolation = ExerciseLibrary.all().stream().filter(e -> e.weighted() && !e.compound()).findFirst().orElseThrow();
        assertThat(Progression.warmups(isolation, 30.0, false)).isEmpty();
        Exercise bodyweight = ExerciseLibrary.all().stream().filter(e -> !e.weighted()).findFirst().orElseThrow();
        assertThat(Progression.warmups(bodyweight, 30.0, false)).isEmpty();
    }
}
