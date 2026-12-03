package com.dongleme.backend.service;

import com.dongleme.backend.common.ApiException;
import com.dongleme.backend.common.ShanghaiTime;
import com.dongleme.backend.dto.AdminGroupDetailRow;
import com.dongleme.backend.dto.AdminGroupDetailView;
import com.dongleme.backend.dto.AdminGroupRow;
import com.dongleme.backend.dto.GroupMemberRow;
import com.dongleme.backend.dto.GroupView;
import com.dongleme.backend.entity.SportGroup;
import com.dongleme.backend.mapper.GroupMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 班级 / 社团小组：创建、邀请码加入、退出与组内周榜。
 * 一个用户同一时间只属于一个小组，创建者退出时小组自动解散。
 */
@Service
public class GroupService {

    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 6;

    private final GroupMapper groupMapper;

    public GroupService(GroupMapper groupMapper) {
        this.groupMapper = groupMapper;
    }

    public GroupView mine(String userId) {
        SportGroup group = groupMapper.selectByMember(userId);
        if (group == null) {
            return emptyView();
        }
        return loadView(group, userId);
    }

    public GroupView create(String userId, String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.length() < 2 || trimmed.length() > 20) {
            throw ApiException.badRequest("班级/社团名称需为 2–20 个字");
        }
        if (groupMapper.selectByMember(userId) != null) {
            throw ApiException.conflict("你已经加入了班级/社团，请先退出");
        }
        SportGroup group = new SportGroup();
        group.setId(UUID.randomUUID().toString());
        group.setName(trimmed);
        group.setInviteCode(nextInviteCode());
        group.setOwnerId(userId);
        groupMapper.insertGroup(group);
        groupMapper.insertMember(group.getId(), userId);
        return loadView(group, userId);
    }

    public GroupView join(String userId, String code) {
        String normalized = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        if (normalized.length() != CODE_LENGTH) {
            throw ApiException.badRequest("请输入 6 位邀请码");
        }
        SportGroup group = groupMapper.selectByCode(normalized);
        if (group == null) {
            throw ApiException.notFound("邀请码不存在或已失效");
        }
        if (groupMapper.selectByMember(userId) != null) {
            throw ApiException.conflict("你已经加入了班级/社团，请先退出");
        }
        groupMapper.insertMember(group.getId(), userId);
        return loadView(group, userId);
    }

    public GroupView leave(String userId) {
        SportGroup group = groupMapper.selectByMember(userId);
        if (group == null) {
            throw ApiException.badRequest("你还没有加入班级/社团");
        }
        groupMapper.deleteMember(group.getId(), userId);
        if (userId.equals(group.getOwnerId())) {
            // 创建者退出即解散，避免留下无人管理的小组
            groupMapper.deleteGroup(group.getId());
        }
        return emptyView();
    }

    /** 管理后台：全部小组 + 本周运动合计，可按名称/邀请码搜索 */
    public List<AdminGroupRow> adminGroups(String query) {
        LocalDate weekStart = ShanghaiTime.weekStart(ShanghaiTime.today());
        String keyword = query == null ? "" : query.trim();
        return groupMapper.selectAdminGroups(weekStart, keyword);
    }

    /** 管理后台：小组详情 + 成员本周时长与加入时间 */
    public AdminGroupDetailView adminGroupDetail(String groupId) {
        if (groupId == null || groupId.isBlank()) {
            throw ApiException.badRequest("缺少小组 id");
        }
        LocalDate weekStart = ShanghaiTime.weekStart(ShanghaiTime.today());
        AdminGroupDetailRow group = groupMapper.selectAdminGroup(groupId, weekStart);
        if (group == null) {
            throw ApiException.notFound("小组不存在");
        }
        List<AdminGroupDetailView.Member> members =
                groupMapper.selectAdminGroupMembers(groupId, weekStart).stream()
                        .map(row -> new AdminGroupDetailView.Member(
                                row.getUserId(),
                                row.getNickname(),
                                row.getGender(),
                                row.getWeeklyMinutes() == null ? 0 : row.getWeeklyMinutes(),
                                row.getJoinedAt(),
                                group.getOwnerId() != null
                                        && group.getOwnerId().equals(row.getUserId())))
                        .toList();
        return new AdminGroupDetailView(
                group.getId(),
                group.getName(),
                group.getInviteCode(),
                group.getOwnerId(),
                group.getOwnerNickname(),
                group.getMemberCount() == null ? 0 : group.getMemberCount(),
                group.getWeekMinutes() == null ? 0 : group.getWeekMinutes(),
                group.getCreatedAt(),
                members);
    }

    /** 创建者移出成员；创建者本人需通过退出/解散处理 */
    public GroupView kick(String userId, String targetUserId) {
        SportGroup group = groupMapper.selectByMember(userId);
        if (group == null) {
            throw ApiException.badRequest("你还没有加入班级/社团");
        }
        if (!userId.equals(group.getOwnerId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "只有创建者可以移出成员");
        }
        if (targetUserId == null || targetUserId.isBlank()) {
            throw ApiException.badRequest("缺少成员 id");
        }
        if (targetUserId.equals(userId)) {
            throw ApiException.badRequest("不能移出自己，请使用退出功能");
        }
        if (groupMapper.deleteMember(group.getId(), targetUserId) == 0) {
            throw ApiException.notFound("该成员不在小组中");
        }
        return loadView(group, userId);
    }

    /** 管理后台：移出小组普通成员，创建者需通过解散小组处理 */
    public void adminKickMember(String groupId, String userId) {
        if (groupId == null || groupId.isBlank()) {
            throw ApiException.badRequest("缺少小组 id");
        }
        if (userId == null || userId.isBlank()) {
            throw ApiException.badRequest("缺少成员 id");
        }
        AdminGroupDetailRow group = groupMapper.selectAdminGroup(
                groupId, ShanghaiTime.weekStart(ShanghaiTime.today()));
        if (group == null) {
            throw ApiException.notFound("小组不存在");
        }
        if (userId.equals(group.getOwnerId())) {
            throw ApiException.badRequest("创建者不能被移出，请直接解散小组");
        }
        if (groupMapper.deleteMember(groupId, userId) == 0) {
            throw ApiException.notFound("该成员不在小组中");
        }
    }

    /** 管理后台：解散小组，成员关系级联删除 */
    public void dissolve(String groupId) {
        if (groupId == null || groupId.isBlank()) {
            throw ApiException.badRequest("缺少小组 id");
        }
        groupMapper.deleteGroup(groupId);
    }

    private GroupView loadView(SportGroup group, String userId) {
        List<GroupMemberRow> rows = new ArrayList<>(groupMapper.selectMemberRank(
                group.getId(), ShanghaiTime.weekStart(ShanghaiTime.today())));
        rows.sort(Comparator
                .comparingLong((GroupMemberRow row) ->
                        row.getWeeklyMinutes() == null ? 0 : row.getWeeklyMinutes())
                .reversed()
                .thenComparing(row -> row.getNickname() == null ? "" : row.getNickname()));

        List<GroupView.Member> members = new ArrayList<>(rows.size());
        int myRank = 0;
        long myMinutes = 0;
        for (int index = 0; index < rows.size(); index++) {
            GroupMemberRow row = rows.get(index);
            long minutes = row.getWeeklyMinutes() == null ? 0 : row.getWeeklyMinutes();
            boolean me = userId.equals(row.getUserId());
            if (me) {
                myRank = index + 1;
                myMinutes = minutes;
            }
            members.add(new GroupView.Member(
                    row.getUserId(), row.getNickname(), row.getGender(), minutes, me));
        }
        return new GroupView(true, userId.equals(group.getOwnerId()),
                group.getId(), group.getName(), group.getInviteCode(),
                members.size(), myRank == 0 ? null : myRank, myMinutes, members);
    }

    private String nextInviteCode() {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder code = new StringBuilder(CODE_LENGTH);
            ThreadLocalRandom random = ThreadLocalRandom.current();
            for (int index = 0; index < CODE_LENGTH; index++) {
                code.append(CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length())));
            }
            if (groupMapper.selectByCode(code.toString()) == null) {
                return code.toString();
            }
        }
        throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "邀请码生成失败，请重试");
    }

    private static GroupView emptyView() {
        return new GroupView(false, false, null, null, null, 0, null, 0, List.of());
    }
}
