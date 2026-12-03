package com.dongleme.backend.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class GroupMemberRow {
    private String userId;
    private String nickname;
    private String gender;
    private Long weeklyMinutes;
    private LocalDateTime joinedAt;
}
