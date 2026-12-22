package com.yxw1268.fyp.service.agent;

import com.yxw1268.fyp.service.DailyCounter;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** How the MCP tools take arguments the way people give them. */
class McpServiceTest {

    // a Wednesday; its plan week runs Sunday 2026-12-20 to Saturday 2026-12-26
    private static final LocalDate WED = LocalDate.parse("2026-12-23");

    @Test
    void recentDates() {
        assertThat(McpService.date(null, WED, 7)).isEqualTo(WED);
        assertThat(McpService.date("yesterday", WED, 7)).isEqualTo(WED.minusDays(1));
        assertThat(McpService.date("昨天", WED, 7)).isEqualTo(WED.minusDays(1));
        // a weekday is the latest such day, today included
        assertThat(McpService.date("Monday", WED, 7)).isEqualTo(LocalDate.parse("2026-12-21"));
        assertThat(McpService.date("thu", WED, 7)).isEqualTo(LocalDate.parse("2026-12-17"));
        assertThat(McpService.date("wednesday", WED, 7)).isEqualTo(WED);
        assertThatThrownBy(() -> McpService.date("2026-12-24", WED, 7)).hasMessageContaining("future");
        assertThatThrownBy(() -> McpService.date("2026-12-01", WED, 7)).hasMessageContaining("last 7 days");
        assertThatThrownBy(() -> McpService.date("next week", WED, 7)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void daysOfThePlanWeek() {
        assertThat(McpService.day("today", WED)).isEqualTo(3);
        assertThat(McpService.day("tomorrow", WED)).isEqualTo(4);
        assertThat(McpService.day("Sunday", WED)).isZero();
        assertThat(McpService.day("2026-12-26", WED)).isEqualTo(6);
        assertThat(McpService.day(5, WED)).isEqualTo(5);
        assertThatThrownBy(() -> McpService.day("2026-12-27", WED)).hasMessageContaining("not in this plan week");
        assertThatThrownBy(() -> McpService.day("tomorrow", LocalDate.parse("2026-12-26"))).hasMessageContaining("next week");
    }

    @Test
    void unitsBecomeKilogramsAndCentimetres() {
        assertThat(McpService.toKg(160, "jin")).isEqualTo(80.0);
        assertThat(McpService.toKg(100, "lb")).isEqualTo(45.359237);
        assertThat(McpService.toKg(80, null)).isEqualTo(80.0);
        assertThat(McpService.toCm(2.4, "chi")).isEqualTo(80.0, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(McpService.toCm(32, "in")).isEqualTo(81.28, org.assertj.core.data.Offset.offset(1e-9));
        assertThatThrownBy(() -> McpService.toKg(10, "stone")).isInstanceOf(IllegalArgumentException.class);

        Map<String, Object> checkin = McpService.normalize("log_checkin", Map.of("weight", 150, "weightUnit", "jin", "mood", "TIRED"), WED);
        assertThat(checkin).containsEntry("weightKg", 75.0).containsEntry("mood", "Tired").containsEntry("date", WED.toString());
    }

    @Test
    void proposalsArgumentsAreTidied() {
        assertThat(McpService.normalize("adjust_today", Map.of("unavailable", List.of("Rack", "bench", "rack"), "avoid", "Knee"), WED))
            .containsEntry("unavailable", List.of("bench", "rack"))
            .containsEntry("avoid", "knee");
        assertThat(McpService.normalize("set_week_constraint", Map.of("moveFrom", "friday", "moveTo", "Saturday"), WED))
            .containsEntry("moveFrom", 5)
            .containsEntry("moveTo", 6);
        assertThatThrownBy(() -> McpService.normalize("set_week_constraint", Map.of("moveFrom", "friday"), WED)).hasMessageContaining("both");
        assertThat(McpService.normalize("get_progress", Map.of("periodDays", 14), WED)).containsEntry("periodDays", 7);
    }

    @Test
    void theDailyLimitIsPerUserAndStartsAgainTheNextDay() {
        DailyCounter daily = new DailyCounter();
        assertThat(daily.allows("alex", "model", 2, WED)).isTrue();
        assertThat(daily.allows("alex", "model", 2, WED)).isTrue();
        assertThat(daily.allows("alex", "model", 2, WED)).isFalse();
        assertThat(daily.allows("alex", "", 2, WED)).isTrue();
        assertThat(daily.allows("sam", "model", 2, WED)).isTrue();
        assertThat(daily.allows("alex", "model", 2, WED.plusDays(1))).isTrue();
    }

    @Test
    void everyToolHasASchemaAndTheReadsSayTheyOnlyRead() {
        List<Map<String, Object>> tools = McpService.definitions();
        assertThat(tools).hasSize(21);
        for (Map<String, Object> t : tools) {
            Map<?, ?> annotations = (Map<?, ?>) t.get("annotations");
            boolean read = ((String) t.get("name")).startsWith("get_") || "explain_plan".equals(t.get("name"));
            assertThat(annotations.get("readOnlyHint")).as((String) t.get("name")).isEqualTo(read);
        }
    }
}
