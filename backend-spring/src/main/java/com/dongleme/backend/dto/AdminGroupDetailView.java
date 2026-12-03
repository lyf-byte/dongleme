package com.dongleme.backend.dto;

import java.time.LocalDateTime;
import java.util.List;

/** 管理后台：小组详情与成员明细 */
public record AdminGroupDetailView(
        String id,
        String name,
        String inviteCode,
        String ownerId,
        String ownerNickname,
        int memberCount,
        long weekMinutes,
        LocalDateTime createdAt,
        List<Member> members
) {
    public record Member(
            String id,
            String nickname,
            String gender,
            long minutes,
            LocalDateTime joinedAt,
            boolean owner
    ) {
    }
}
