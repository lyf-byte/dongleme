package com.dongleme.backend.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AdminGroupDetailRow {
    private String id;
    private String name;
    private String inviteCode;
    private String ownerId;
    private String ownerNickname;
    private Integer memberCount;
    private Long weekMinutes;
    private LocalDateTime createdAt;
}
