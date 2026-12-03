package com.dongleme.backend.dto;

import lombok.Data;

@Data
public class GroupMemberRow {
    private String userId;
    private String nickname;
    private String gender;
    private Long weeklyMinutes;
}
