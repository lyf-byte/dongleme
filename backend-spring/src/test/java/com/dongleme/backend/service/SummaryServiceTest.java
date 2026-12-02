package com.dongleme.backend.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.dongleme.backend.dto.SummaryView;
import com.dongleme.backend.entity.CheckinRecord;
import com.dongleme.backend.entity.WeeklySummary;
import com.dongleme.backend.mapper.CheckinRecordMapper;
import com.dongleme.backend.mapper.SummaryMapper;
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
    @DisplayName("本地计划的训练项目覆盖本周运动并补充力量训练，建议文案与计划一致")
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
        assertThat(plannedTypes).contains("跑步", "骑行", "力量训练");
        for (String type : plannedTypes) {
            assertThat(result.content()).contains(type);
        }
    }

    @Test
    @DisplayName("每日计划间隔安排，力量与恢复搭配且没有连续三天训练")
    void planSpacingAndBalanceAreReasonable() {
        LocalDate today = com.dongleme.backend.common.ShanghaiTime.today();
        when(summaryMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        when(recordMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                record(today, "跑步", 100),
                record(today.minusDays(1), "快走", 30)));

        var result = service.generate(null, USER_ID);
        List<SummaryView.DailyPlan> plan = result.dailyPlan();

        List<SummaryView.DailyPlan> trainingDays = plan.stream()
                .filter(day -> day.minutes() > 0)
                .toList();
        assertThat(trainingDays).hasSizeBetween(3, 5);
        assertThat(trainingDays.stream().mapToInt(SummaryView.DailyPlan::minutes).sum())
                .isEqualTo(result.planGoal());
        assertThat(trainingDays).allSatisfy(day -> {
            assertThat(day.minutes()).isBetween(15, 60);
            assertThat(day.type()).isNotEqualTo("休息");
        });
        assertThat(trainingDays).extracting(SummaryView.DailyPlan::type)
                .contains("跑步", "力量训练", "快走");
        for (int day = 0; day + 2 < plan.size(); day++) {
            boolean threeInARow = plan.get(day).minutes() > 0
                    && plan.get(day + 1).minutes() > 0
                    && plan.get(day + 2).minutes() > 0;
            assertThat(threeInARow).isFalse();
        }
        assertThat(plan).filteredOn(day -> day.minutes() == 0)
                .allSatisfy(day -> assertThat(day.type()).isEqualTo("休息"));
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
