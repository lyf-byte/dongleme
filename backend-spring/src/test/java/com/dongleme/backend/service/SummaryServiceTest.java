package com.dongleme.backend.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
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
}
