package com.dongleme.backend.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.dongleme.backend.common.ApiException;
import com.dongleme.backend.common.ShanghaiTime;
import com.dongleme.backend.dto.SummaryRequest;
import com.dongleme.backend.dto.SummaryView;
import com.dongleme.backend.entity.CheckinRecord;
import com.dongleme.backend.entity.WeeklySummary;
import com.dongleme.backend.mapper.CheckinRecordMapper;
import com.dongleme.backend.mapper.RecordMetrics;
import com.dongleme.backend.mapper.SummaryMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class SummaryService {

    private static final int MAX_REGEN_PER_WEEK = 5;

    private static final List<String> DAY_NAMES =
            List.of("周一", "周二", "周三", "周四", "周五", "周六", "周日");

    private static final String EMPTY_CONTENT =
            "本周还没有打卡记录。先从 10 分钟快走开始吧，动起来比动得多更重要。"
                    + "下周给自己定一个小目标：完成 3 次打卡。";

    private final SummaryMapper summaryMapper;
    private final CheckinRecordMapper recordMapper;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    private final String llmUrl;
    private final String llmKey;
    private final String llmModel;

    public SummaryService(
            SummaryMapper summaryMapper,
            CheckinRecordMapper recordMapper,
            ObjectMapper objectMapper,
            @Value("${app.llm.url:}") String llmUrl,
            @Value("${app.llm.key:}") String llmKey,
            @Value("${app.llm.model:Qwen/Qwen2.5-7B-Instruct}") String llmModel) {
        this.summaryMapper = summaryMapper;
        this.recordMapper = recordMapper;
        this.objectMapper = objectMapper;
        this.llmUrl = llmUrl;
        this.llmKey = llmKey;
        this.llmModel = llmModel;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
    }

    public SummaryView generate(SummaryRequest request, String userId) {
        boolean peek = request != null && Boolean.TRUE.equals(request.peek());
        boolean force = request != null && Boolean.TRUE.equals(request.force());

        LocalDate today = ShanghaiTime.today();
        LocalDate weekStart = ShanghaiTime.weekStart(today);

        WeeklySummary cached = summaryMapper.selectOne(
                Wrappers.<WeeklySummary>lambdaQuery()
                        .eq(WeeklySummary::getUserId, userId)
                        .eq(WeeklySummary::getWeekStart, weekStart)
                        .last("limit 1"));

        if (peek) {
            return new SummaryView(
                    weekStart,
                    cached == null ? null : cached.getContent(),
                    cached != null,
                    null,
                    null,
                    hasNewRecords(userId, cached),
                    cached == null ? null : planGoalOf(cached, userId, weekStart, today),
                    cached == null ? null : dailyPlanOf(cached, userId, weekStart, today));
        }

        if (cached != null && !force) {
            return new SummaryView(
                    weekStart,
                    cached.getContent(),
                    true,
                    null,
                    null,
                    hasNewRecords(userId, cached),
                    planGoalOf(cached, userId, weekStart, today),
                    dailyPlanOf(cached, userId, weekStart, today));
        }

        int cachedRegenCount = cached == null || cached.getRegenCount() == null
                ? 0
                : cached.getRegenCount();
        if (cached != null && force && cachedRegenCount >= MAX_REGEN_PER_WEEK) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "本周重新生成次数已用完（最多 5 次），下周一自动刷新");
        }

        List<CheckinRecord> rows = recordMapper.selectList(
                Wrappers.<CheckinRecord>lambdaQuery()
                        .eq(CheckinRecord::getUserId, userId)
                        .ge(CheckinRecord::getDate, weekStart)
                        .le(CheckinRecord::getDate, today));

        WeekStats stats = aggregate(rows);
        if (stats.count == 0) {
            int goal = suggestGoal(stats);
            return new SummaryView(weekStart, EMPTY_CONTENT, false, null, true, null, goal,
                    buildDailyPlan(goal, stats));
        }

        if (llmUrl == null || llmUrl.isBlank() || llmKey == null || llmKey.isBlank()) {
            int goal = suggestGoal(stats);
            List<SummaryView.DailyPlan> dailyPlan = buildDailyPlan(goal, stats);
            String fallbackText = buildFallback(stats, dailyPlan);
            saveSummary(userId, weekStart, fallbackText, goal, dailyPlan, cached, force, cachedRegenCount);
            return new SummaryView(weekStart, fallbackText, false, true, null, null, goal, dailyPlan);
        }

        try {
            LlmResult result = callLlm(stats);
            int regenCount = cached != null && force ? cachedRegenCount + 1 : 0;

            WeeklySummary summary = new WeeklySummary();
            summary.setUserId(userId);
            summary.setWeekStart(weekStart);
            summary.setContent(result.summary());
            List<SummaryView.DailyPlan> dailyPlan = result.days() != null
                    ? result.days()
                    : buildDailyPlan(result.planGoal(), stats);
            summary.setPlanGoal(result.planGoal());
            summary.setPlanJson(planJson(dailyPlan));
            summary.setRegenCount(regenCount);
            summaryMapper.upsert(summary);

            return new SummaryView(
                    weekStart, result.summary(), false, null, null, null, result.planGoal(), dailyPlan);
        } catch (Exception exception) {
            int goal = suggestGoal(stats);
            List<SummaryView.DailyPlan> dailyPlan = buildDailyPlan(goal, stats);
            String fallbackText = buildFallback(stats, dailyPlan);
            saveSummary(userId, weekStart, fallbackText, goal, dailyPlan, cached, force, cachedRegenCount);
            return new SummaryView(weekStart, fallbackText, false, true, null, null, goal, dailyPlan);
        }
    }

    private Integer planGoalOf(
            WeeklySummary cached, String userId, LocalDate weekStart, LocalDate today) {
        if (cached.getPlanGoal() != null) {
            return cached.getPlanGoal();
        }
        return suggestGoal(loadStats(userId, weekStart, today));
    }

    private List<SummaryView.DailyPlan> dailyPlanOf(
            WeeklySummary cached, String userId, LocalDate weekStart, LocalDate today) {
        if (cached.getPlanJson() != null && !cached.getPlanJson().isBlank()) {
            try {
                JsonNode node = objectMapper.readTree(cached.getPlanJson());
                if (node.isObject() && node.path("version").asInt() == 2
                        && node.path("days").isArray()) {
                    return objectMapper.readerForListOf(SummaryView.DailyPlan.class)
                            .readValue(node.path("days").toString());
                }
            } catch (Exception ignored) {
                // 旧版本计划只有重复项目，和详细建议对不上，按当前数据重新生成
            }
        }
        int goal = planGoalOf(cached, userId, weekStart, today);
        WeekStats stats = loadStats(userId, weekStart, today);
        List<SummaryView.DailyPlan> plan = buildDailyPlan(goal, stats);
        try {
            cached.setPlanJson(planJson(plan));
            summaryMapper.upsert(cached);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
        return plan;
    }

    /**
     * 表格与建议保持一致：训练日按本周实际运动类型轮换，休息日固定 0 分钟。
     */
    private List<SummaryView.DailyPlan> buildDailyPlan(int goal, WeekStats stats) {
        List<String> types = stats.types.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .map(Map.Entry::getKey)
                .toList();
        if (types.isEmpty()) {
            types = List.of("快走");
        }
        List<SummaryView.DailyPlan> plan = new ArrayList<>(DAY_NAMES.size());
        int trainingDays = Math.min(5, Math.max(1, (goal + 39) / 40));
        int base = goal / trainingDays;
        int remainder = goal % trainingDays;
        for (int day = 0; day < DAY_NAMES.size(); day++) {
            if (day < trainingDays) {
                plan.add(new SummaryView.DailyPlan(DAY_NAMES.get(day),
                        types.get(day % types.size()),
                        base + (day < remainder ? 1 : 0)));
            } else {
                plan.add(new SummaryView.DailyPlan(DAY_NAMES.get(day), "休息", 0));
            }
        }
        return plan;
    }

    /**
     * AI 返回的七日计划校验：日期齐全、项目有效、分钟合计必须等于周目标，否则回退本地计划。
     */
    static List<SummaryView.DailyPlan> normalizePlan(JsonNode days, int goal) {
        if (days == null || !days.isArray() || days.size() != DAY_NAMES.size()) {
            return null;
        }
        Map<String, SummaryView.DailyPlan> byDay = new LinkedHashMap<>();
        for (JsonNode node : days) {
            String name = node.path("day").asText("").trim();
            String type = node.path("type").asText("").trim();
            int minutes = node.path("minutes").asInt(-1);
            if (!DAY_NAMES.contains(name) || byDay.containsKey(name)
                    || type.isEmpty() || type.length() > 20
                    || minutes < 0 || minutes > 600) {
                return null;
            }
            byDay.put(name, new SummaryView.DailyPlan(name, type, minutes));
        }
        int total = byDay.values().stream()
                .mapToInt(SummaryView.DailyPlan::minutes)
                .sum();
        if (total != goal) {
            return null;
        }
        List<SummaryView.DailyPlan> plan = new ArrayList<>(DAY_NAMES.size());
        for (String name : DAY_NAMES) {
            plan.add(byDay.get(name));
        }
        return plan;
    }

    private String planJson(List<SummaryView.DailyPlan> dailyPlan) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("version", 2);
        root.put("days", dailyPlan);
        try {
            return objectMapper.writeValueAsString(root);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private WeekStats loadStats(String userId, LocalDate weekStart, LocalDate today) {
        return aggregate(recordMapper.selectList(
                Wrappers.<CheckinRecord>lambdaQuery()
                        .eq(CheckinRecord::getUserId, userId)
                        .ge(CheckinRecord::getDate, weekStart)
                        .le(CheckinRecord::getDate, today)));
    }

    /**
     * 没有 AI 结构化结果时的目标建议：在完成量基础上增加约一成，取整到 10 分钟。
     */
    private static int suggestGoal(WeekStats stats) {
        if (stats.count == 0) {
            return 90;
        }
        int base = Math.max(stats.minutes + 30, (int) Math.round(stats.minutes * 1.1));
        int rounded = (int) Math.ceil(base / 10.0) * 10;
        return Math.max(60, Math.min(2000, rounded));
    }

    private void saveSummary(
            String userId,
            LocalDate weekStart,
            String content,
            int planGoal,
            List<SummaryView.DailyPlan> dailyPlan,
            WeeklySummary cached,
            boolean force,
            int cachedRegenCount) {
        WeeklySummary summary = new WeeklySummary();
        summary.setUserId(userId);
        summary.setWeekStart(weekStart);
        summary.setContent(content);
        summary.setPlanGoal(planGoal);
        summary.setPlanJson(planJson(dailyPlan));
        summary.setRegenCount(cached != null && force ? cachedRegenCount + 1 : 0);
        summaryMapper.upsert(summary);
    }

    private boolean hasNewRecords(String userId, WeeklySummary cached) {
        if (cached == null || cached.getCreatedAt() == null) {
            return false;
        }
        return recordMapper.selectCount(
                Wrappers.<CheckinRecord>lambdaQuery()
                        .eq(CheckinRecord::getUserId, userId)
                        .gt(CheckinRecord::getCreatedAt, cached.getCreatedAt())) > 0;
    }

    private WeekStats aggregate(List<CheckinRecord> rows) {
        WeekStats stats = new WeekStats();
        Map<LocalDate, DayTotals> days = new LinkedHashMap<>();
        for (CheckinRecord row : rows) {
            if (row.getFlagged() != null && row.getFlagged() == 1) {
                continue;
            }
            LocalDate date = row.getDate();
            if (date == null) {
                continue;
            }
            stats.count += 1;
            DayTotals day = days.computeIfAbsent(date, key -> new DayTotals());
            int duration = row.getDuration() == null ? 0 : row.getDuration();
            int calories = row.getCalories() == null ? 0 : row.getCalories();
            if (row.getVerified() != null && row.getVerified() == 1) {
                day.routeMinutes += duration;
                day.routeCalories += calories;
                day.routeTypes.merge(row.getType(), duration, Integer::sum);
            } else {
                day.manualMinutes += duration;
                day.manualCalories += calories;
                day.manualTypes.merge(row.getType(), duration, Integer::sum);
            }
        }
        for (DayTotals day : days.values()) {
            int cappedManual = Math.min(RecordMetrics.DAILY_MANUAL_CAP, day.manualMinutes);
            stats.minutes += day.routeMinutes + cappedManual;
            int manualCalories = day.manualMinutes <= 0
                    ? 0
                    : (int) Math.round(day.manualCalories
                            * (cappedManual / (double) day.manualMinutes));
            stats.calories += day.routeCalories + manualCalories;
            stats.types.putAll(day.routeTypes);
            double ratio = day.manualMinutes <= 0
                    ? 0
                    : cappedManual / (double) day.manualMinutes;
            day.manualTypes.forEach((type, value) ->
                    stats.types.merge(type, (int) Math.round(value * ratio), Integer::sum));
        }
        return stats;
    }

    private static class DayTotals {
        private int routeMinutes;
        private int manualMinutes;
        private int routeCalories;
        private int manualCalories;
        private final Map<String, Integer> routeTypes = new LinkedHashMap<>();
        private final Map<String, Integer> manualTypes = new LinkedHashMap<>();
    }

    private String buildFallback(WeekStats stats, List<SummaryView.DailyPlan> dailyPlan) {
        String mainType = stats.types.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse("运动");
        int remaining = Math.max(0, 150 - stats.minutes);
        int trainingDays = (int) dailyPlan.stream()
                .filter(day -> day.minutes() > 0)
                .count();
        String plannedTypes = dailyPlan.stream()
                .filter(day -> day.minutes() > 0)
                .map(SummaryView.DailyPlan::type)
                .distinct()
                .collect(Collectors.joining("、"));
        return "本周运动复盘：你完成了 " + stats.count + " 次打卡，累计 " + stats.minutes
                + " 分钟，约消耗 " + stats.calories + " 千卡，主要进行的是" + mainType + "。"
                + (stats.minutes >= 150
                        ? "本周达到每周 150 分钟的基础运动建议量，运动频率和总量都保持得不错。"
                        : "距离每周 150 分钟的基础运动建议量还差 " + remaining + " 分钟，可以拆分到几次轻松训练中完成。")
                + "下周计划安排 " + trainingDays + " 天训练，项目包括" + plannedTypes
                + "，其余为休息日；建议循序渐进，不必为了补足分钟数集中训练。"
                + "执行时可以把训练放在相对固定的时间段，运动前先做几分钟热身，结束后逐步放慢并补充水分。"
                + "如果某天状态一般，可以降低强度或改成轻松步行，不需要为了完成计划勉强训练。"
                + "每周结束后再根据实际完成次数和身体感受调整目标，稳定持续比偶尔一次高强度更重要。";
    }

    private LlmResult callLlm(WeekStats stats) throws Exception {
        Map<String, Object> statsMap = new LinkedHashMap<>();
        statsMap.put("count", stats.count);
        statsMap.put("minutes", stats.minutes);
        statsMap.put("calories", stats.calories);
        statsMap.put("types", stats.types);

        String prompt = "你是运动教练。用户本周数据："
                + objectMapper.writeValueAsString(statsMap)
                + "。请写 300 至 500 字的中文周复盘，分为数据回顾、表现亮点、需要改善、下周建议四部分，"
                + "具体引用用户数据，不编造训练项目或身体状况，语气务实鼓励；"
                + "并给出下周每周运动总分钟数（60–2000 的整数），以及从周一到周日共 7 天的训练计划。"
                + "days 数组必须恰好 7 项，day 依次为 周一、周二、周三、周四、周五、周六、周日；"
                + "type 为具体运动名称，休息日填 \"休息\"；minutes 为整数，7 项合计必须等于 planGoal；"
                + "复盘里提到的运动项目必须全部出现在 days 中，days 也不要出现复盘没提到的项目。"
                + "只输出 JSON，不要额外文字："
                + "{\"summary\":\"包含四部分的详细复盘\",\"planGoal\":200,"
                + "\"days\":[{\"day\":\"周一\",\"type\":\"快走\",\"minutes\":30}]}";

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", llmModel);
        payload.put("messages", List.of(Map.of("role", "user", "content", prompt)));
        payload.put("temperature", 0.7);
        payload.put("max_tokens", 1200);

        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(llmUrl))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + llmKey)
                .POST(HttpRequest.BodyPublishers.ofString(
                        objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(
                httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("LLM " + response.statusCode());
        }

        JsonNode root = objectMapper.readTree(response.body());
        JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
        String raw = contentNode.isTextual() ? contentNode.asText().trim() : "";
        if (raw.isEmpty()) {
            throw new IllegalStateException("LLM empty content");
        }

        JsonNode parsed = objectMapper.readTree(extractJson(raw));
        String summary = parsed.path("summary").asText("").trim();
        if (summary.isEmpty()) {
            throw new IllegalStateException("LLM empty summary");
        }
        int planGoal = parsed.path("planGoal").asInt(0);
        if (planGoal < 60 || planGoal > 2000) {
            planGoal = suggestGoal(stats);
        }
        return new LlmResult(summary, planGoal, normalizePlan(parsed.path("days"), planGoal));
    }

    /** 兼容模型把 JSON 包在 ```json 代码块里的情况 */
    private static String extractJson(String raw) {
        String text = raw.trim();
        if (text.startsWith("```")) {
            int firstLineEnd = text.indexOf('\n');
            if (firstLineEnd >= 0) {
                text = text.substring(firstLineEnd + 1);
            }
            if (text.endsWith("```")) {
                text = text.substring(0, text.length() - 3);
            }
            text = text.trim();
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return text;
        }
        return text.substring(start, end + 1);
    }

    private record LlmResult(
            String summary, int planGoal, List<SummaryView.DailyPlan> days) {
    }

    private static class WeekStats {
        private int count;
        private int minutes;
        private int calories;
        private final Map<String, Integer> types = new LinkedHashMap<>();
    }
}
