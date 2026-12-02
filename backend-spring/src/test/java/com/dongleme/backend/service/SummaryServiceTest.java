package com.dongleme.backend.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.dongleme.backend.dto.SummaryView;
import com.dongleme.backend.entity.CheckinRecord;
import com.dongleme.backend.entity.WeeklySummary;
import com.dongleme.backend.mapper.CheckinRecordMapper;
import com.dongleme.backend.mapper.SummaryMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SummaryServiceTest {

    private static final String USER_ID = "user-1";

    @Mock
    private SummaryMapper summaryMapper;
    @Mock
    private CheckinRecordMapper recordMapper;

    private SummaryService service;

    @BeforeEach
    void setUp() {
        service = new SummaryService(summaryMapper, recordMapper, new ObjectMapper(), "", "", "");
    }

    @Test
    @DisplayName("本地兜底小结包含逐日计划且每日分钟数合计为周目标")
    void fallbackContainsConsistentDailyPlan() {
        LocalDate today = com.dongleme.backend.common.ShanghaiTime.today();
        CheckinRecord record = new CheckinRecord();
        record.setDate(today);
        record.setDuration(40);
        record.setCalories(200);
        record.setType("跑步");
        when(summaryMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        when(recordMapper.selectList(any(Wrapper.class))).thenReturn(List.of(record));

        var result = service.generate(null, USER_ID);

        assertThat(result.content()).hasSizeGreaterThan(150);
        assertThat(result.dailyPlan()).hasSize(7);
        assertThat(result.dailyPlan()).extracting("day").containsExactly(
                "周一", "周二", "周三", "周四", "周五", "周六", "周日");
        assertThat(result.dailyPlan()).allSatisfy(day -> assertThat(day.minutes()).isNotNegative());
        assertThat(result.dailyPlan().stream().mapToInt(day -> day.minutes()).sum())
                .isEqualTo(result.planGoal());

        ArgumentCaptor<WeeklySummary> captor = ArgumentCaptor.forClass(WeeklySummary.class);
        verify(summaryMapper).upsert(captor.capture());
        assertThat(captor.getValue().getPlanJson()).isNotBlank();
    }

    @Test
    @DisplayName("本地计划的训练项目覆盖本周运动类型，建议文案与计划一致")
    void fallbackPlanMatchesRecordedSports() {
        LocalDate today = com.dongleme.backend.common.ShanghaiTime.today();
        when(summaryMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        when(recordMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                record(today, "跑步", 30),
                record(today.minusDays(1), "骑行", 40)));

        var result = service.generate(null, USER_ID);

        List<String> plannedTypes = result.dailyPlan().stream()
                .filter(day -> day.minutes() > 0)
                .map(SummaryView.DailyPlan::type)
                .distinct()
                .toList();
        assertThat(plannedTypes).containsExactlyInAnyOrder("跑步", "骑行");
        for (String type : plannedTypes) {
            assertThat(result.content()).contains(type);
        }
    }

    @Test
    @DisplayName("AI 计划七日齐全且合计等于目标时直接采用")
    void acceptsLlmPlanWhenValid() throws Exception {
        JsonNode days = new ObjectMapper().readTree("""
                [{"day":"周一","type":"快走","minutes":20},
                 {"day":"周二","type":"休息","minutes":0},
                 {"day":"周三","type":"慢跑","minutes":30},
                 {"day":"周四","type":"休息","minutes":0},
                 {"day":"周五","type":"力量训练","minutes":20},
                 {"day":"周六","type":"骑行","minutes":30},
                 {"day":"周日","type":"休息","minutes":0}]
                """);

        List<SummaryView.DailyPlan> plan = SummaryService.normalizePlan(days, 100);

        assertThat(plan).isNotNull().hasSize(7);
        assertThat(plan).extracting(SummaryView.DailyPlan::day).containsExactly(
                "周一", "周二", "周三", "周四", "周五", "周六", "周日");
        assertThat(plan.stream().mapToInt(SummaryView.DailyPlan::minutes).sum()).isEqualTo(100);
        assertThat(plan).extracting(SummaryView.DailyPlan::type).contains("力量训练");
    }

    @Test
    @DisplayName("AI 计划分钟合计与目标不一致时拒绝并回退本地计划")
    void rejectsLlmPlanWhenTotalMismatch() throws Exception {
        JsonNode days = new ObjectMapper().readTree("""
                [{"day":"周一","type":"快走","minutes":20},
                 {"day":"周二","type":"休息","minutes":0},
                 {"day":"周三","type":"慢跑","minutes":30},
                 {"day":"周四","type":"休息","minutes":0},
                 {"day":"周五","type":"力量训练","minutes":20},
                 {"day":"周六","type":"骑行","minutes":30},
                 {"day":"周日","type":"休息","minutes":0}]
                """);

        assertThat(SummaryService.normalizePlan(days, 120)).isNull();
    }

    private static CheckinRecord record(LocalDate date, String type, int duration) {
        CheckinRecord record = new CheckinRecord();
        record.setDate(date);
        record.setType(type);
        record.setDuration(duration);
        record.setCalories(duration * 5);
        record.setFlagged(0);
        record.setVerified(0);
        return record;
    }
}
