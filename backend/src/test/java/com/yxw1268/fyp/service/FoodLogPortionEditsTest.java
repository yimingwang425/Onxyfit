package com.yxw1268.fyp.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FoodLogPortionEditsTest {

    private static Map<String, Object> item(Double estimated, Double grams) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", "x");
        m.put("estimatedGrams", estimated);
        m.put("grams", grams);
        return m;
    }

    @Test
    void countsChangedWeightsAndTheMedianRatio() {
        String edits = FoodLogService.portionEdits(List.of(item(100.0, 100.0), item(200.0, 300.0), item(50.0, 25.0)));
        assertThat(edits).isEqualTo("items=3 changed=2 median_ratio=1.00");
    }

    @Test
    void anEvenNumberOfItemsAveragesTheMiddleTwo() {
        assertThat(FoodLogService.portionEdits(List.of(item(100.0, 150.0), item(100.0, 250.0)))).isEqualTo("items=2 changed=2 median_ratio=2.00");
    }

    @Test
    void adjustedWeightsAreComparedWithThePhotosOwn() {
        Map<String, Object> rice = item(180.0, 200.0);
        rice.put("modelGrams", 100.0);
        rice.put("learnedFrom", 3);
        assertThat(FoodLogService.portionEdits(List.of(rice, item(50.0, 50.0)))).endsWith(" personal=1 photo_off=0.50 shown_off=0.10");
    }

    @Test
    void replacedFoodsAreCounted() {
        Map<String, Object> eggs = item(100.0, 100.0);
        eggs.put("readAs", "scrambled eggs");
        assertThat(FoodLogService.portionEdits(List.of(eggs))).endsWith(" swapped=1");
    }

    @Test
    void nothingToReportWithoutSuggestedWeights() {
        assertThat(FoodLogService.portionEdits(List.of(item(null, 100.0)))).isNull();
    }
}
