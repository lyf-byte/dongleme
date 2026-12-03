package com.dongleme.backend.dto;

import lombok.Data;

@Data
public class AdminGroupRow {
    private String id;
    private String name;
    private String inviteCode;
    private Integer memberCount;
    private Long weekMinutes;
}
