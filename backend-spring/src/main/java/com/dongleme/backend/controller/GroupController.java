package com.dongleme.backend.controller;

import com.dongleme.backend.common.ApiException;
import com.dongleme.backend.dto.GroupJoinRequest;
import com.dongleme.backend.dto.GroupKickRequest;
import com.dongleme.backend.dto.GroupNameRequest;
import com.dongleme.backend.dto.GroupView;
import com.dongleme.backend.security.AuthUser;
import com.dongleme.backend.service.GroupService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/group")
public class GroupController {

    private final GroupService groupService;

    public GroupController(GroupService groupService) {
        this.groupService = groupService;
    }

    @GetMapping("/mine")
    public GroupView mine(@AuthenticationPrincipal AuthUser principal) {
        return groupService.mine(require(principal));
    }

    @PostMapping("/create")
    public GroupView create(
            @AuthenticationPrincipal AuthUser principal,
            @RequestBody(required = false) GroupNameRequest request) {
        return groupService.create(require(principal), request == null ? null : request.name());
    }

    @PostMapping("/join")
    public GroupView join(
            @AuthenticationPrincipal AuthUser principal,
            @RequestBody(required = false) GroupJoinRequest request) {
        return groupService.join(require(principal), request == null ? null : request.code());
    }

    @PostMapping("/leave")
    public GroupView leave(@AuthenticationPrincipal AuthUser principal) {
        return groupService.leave(require(principal));
    }

    @PostMapping("/kick")
    public GroupView kick(
            @AuthenticationPrincipal AuthUser principal,
            @RequestBody(required = false) GroupKickRequest request) {
        return groupService.kick(require(principal), request == null ? null : request.userId());
    }

    private static String require(AuthUser principal) {
        if (principal == null) {
            throw ApiException.unauthorized("登录已过期，请重新登录");
        }
        return principal.id();
    }
}
