package com.dongleme.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 班级 / 社团小组 */
@Data
@TableName("sport_groups")
public class SportGroup {

    @TableId(type = IdType.INPUT)
    private String id;

    private String name;

    @TableField("invite_code")
    private String inviteCode;

    @TableField("owner_id")
    private String ownerId;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
