package com.yxw1268.fyp.service.training;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class ExerciseGuidesTest {

    @Test
    void everyExerciseHasAGuideAndEveryGuideAnExercise() {
        assertThat(ExerciseGuides.all().keySet()).containsExactlyInAnyOrderElementsOf(ExerciseLibrary.all().stream().map(Exercise::id).toList());
    }

    @Test
    void guidesAreCompleteBilingualAndUseTheVocabularies() {
        ExerciseGuides.all().forEach((id, g) -> {
            bilingual(id, g.setup());
            bilingual(id, g.breathing());
            assertThat(g.steps().get("en")).as(id).hasSize(3);
            assertThat(g.steps().get("zh")).as(id).hasSize(3);
            assertThat(g.mistakes()).as(id).hasSizeBetween(2, 3).allSatisfy(m -> {
                assertThat(m.en()).isNotBlank();
                assertThat(m.zh()).isNotBlank();
                bilingual(id, m.fix());
            });
            assertThat(g.target()).as(id).isNotEmpty().allMatch(ExerciseGuides.MUSCLES::contains);
            assertThat(g.wrongFeel()).as(id).hasSizeBetween(1, 3).allSatisfy(w -> {
                assertThat(ExerciseGuides.PLACES).as(id).contains(w.where());
                assertThat(g.target()).as(id + ": felt there is the point, not a mistake").doesNotContain(w.where());
                bilingual(id, w.cause());
                bilingual(id, w.fix());
            });
            assertThat(g.settings()).as(id).hasSizeLessThanOrEqualTo(3).allMatch(ExerciseGuides.SETTINGS::contains);
            Exercise e = ExerciseLibrary.get(id);
            if (e.timed()) {
                assertThat(g.tempo()).as(id).isNull();
            } else {
                assertThat(g.tempo()).as(id).hasSize(3).allMatch(s -> s >= 0 && s <= 5);
            }
            if (e.equipment().contains("machine") || e.equipment().contains("cable")) {
                assertThat(g.settings()).as(id + ": a machine has something to set").isNotEmpty();
            }
        });
    }

    private static void bilingual(String id, Map<String, String> text) {
        assertThat(text.get("en")).as(id).isNotBlank();
        assertThat(text.get("zh")).as(id).isNotBlank().matches(s -> s.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN));
    }
}
