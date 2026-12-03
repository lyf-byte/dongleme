package com.dongleme.backend.dto;

import java.util.List;

/** 我的班级 / 社团：加入状态、邀请码、组内周榜与我的名次 */
public record GroupView(
        boolean inGroup,
        boolean owner,
        String id,
        String name,
        String inviteCode,
        int memberCount,
        Integer myRank,
        long myMinutes,
        List<Member> members
) {
    public record Member(String id, String nickname, String gender, long minutes, boolean me) {
    }
}
