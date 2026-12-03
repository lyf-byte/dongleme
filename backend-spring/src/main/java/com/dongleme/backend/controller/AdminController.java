package com.dongleme.backend.controller;

import com.dongleme.backend.common.ApiException;
import com.dongleme.backend.security.AuthUser;
import com.dongleme.backend.service.AdminService;
import com.dongleme.backend.service.GroupService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminService adminService;
    private final GroupService groupService;

    public AdminController(AdminService adminService, GroupService groupService) {
        this.adminService = adminService;
        this.groupService = groupService;
    }

    @GetMapping
    public Object get(
            @RequestParam(name = "action", required = false) String action,
            @RequestParam(name = "query", required = false) String query,
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "filter", required = false) String filter,
            @RequestParam(name = "sort", required = false) String sort,
            @RequestParam(name = "scope", required = false) String scope,
            @RequestParam(name = "id", required = false) String id,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "20") int pageSize,
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        String normalized = action == null || action.isBlank() ? "overview" : action;
        return switch (normalized) {
            case "overview" -> adminService.overview();
            case "users" -> adminService.users(query, filter, sort, page, pageSize);
            case "user" -> adminService.userDetail(requireId(id));
            case "records" -> adminService.records(query, type, from, to, page, pageSize);
            case "flagged" -> adminService.flagged(page, pageSize);
            case "routes" -> adminService.routes(query, type, from, to, page, pageSize);
            case "rank" -> adminService.rank(scope);
            case "groups" -> groupService.adminGroups(query);
            case "group" -> groupService.adminGroupDetail(requireId(id));
            case "types" -> Map.of("types", adminService.types());
            default -> throw new ApiException(HttpStatus.NOT_FOUND, "未知的后台操作");
        };
    }

    @DeleteMapping
    public Map<String, Object> delete(
            @AuthenticationPrincipal AuthUser principal,
            @RequestParam(name = "action", required = false) String action,
            @RequestParam(name = "id", required = false) String id,
            @RequestParam(name = "userId", required = false) String userId) {
        if (principal == null) {
            throw ApiException.unauthorized("登录已过期，请重新登录");
        }
        if ("groupMember".equals(action)) {
            groupService.adminKickMember(id, userId);
            return Map.of("ok", true);
        }
        if ("group".equals(action)) {
            groupService.dissolve(id);
            return Map.of("ok", true);
        }
        return adminService.delete(action == null ? "" : action, id, principal.id());
    }

    @PostMapping
    public Map<String, Object> post(
            @AuthenticationPrincipal AuthUser principal,
            @RequestParam(name = "action", required = false) String action,
            @RequestParam(name = "id", required = false) String id) {
        if (principal == null) {
            throw ApiException.unauthorized("登录已过期，请重新登录");
        }
        if ("approve".equals(action)) {
            return adminService.approve(id);
        }
        throw new ApiException(HttpStatus.NOT_FOUND, "未知的后台操作");
    }

    private static String requireId(String id) {
        if (id == null || id.isBlank()) {
            throw ApiException.badRequest("缺少 id");
        }
        return id;
    }
}
