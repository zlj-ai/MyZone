package com.myzone.controller;

import com.myzone.common.ApiResponse;
import com.myzone.common.PageResult;
import com.myzone.dto.UserInfo;
import com.myzone.security.SecurityUtils;
import com.myzone.service.AdminService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;

    public record UpdateUserRequest(Long quotaBytes, Integer status,
                                    @Size(min = 6, max = 64, message = "密码长度 6~64 位") String newPassword) {
    }

    public record GenerateInviteRequest(@Min(1) @Max(20) int count) {
    }

    @GetMapping("/users")
    public ApiResponse<PageResult<UserInfo>> users(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(adminService.users(page, Math.min(size, 100), keyword));
    }

    @PutMapping("/users/{id}")
    public ApiResponse<Void> updateUser(@PathVariable long id,
                                        @Valid @RequestBody UpdateUserRequest req) {
        adminService.updateUser(id, req.quotaBytes(), req.status(), req.newPassword());
        return ApiResponse.ok();
    }

    @DeleteMapping("/users/{id}")
    public ApiResponse<Void> deleteUser(@PathVariable long id) {
        adminService.deleteUser(SecurityUtils.currentUser().id(), id);
        return ApiResponse.ok();
    }

    @GetMapping("/invites")
    public ApiResponse<List<Map<String, Object>>> invites() {
        return ApiResponse.ok(adminService.inviteCodes());
    }

    @PostMapping("/invites")
    public ApiResponse<List<String>> generateInvites(@Valid @RequestBody GenerateInviteRequest req) {
        return ApiResponse.ok(adminService.generateInviteCodes(SecurityUtils.currentUser().id(), req.count()));
    }

    @DeleteMapping("/invites/{id}")
    public ApiResponse<Void> deleteInvite(@PathVariable long id) {
        adminService.deleteInviteCode(id);
        return ApiResponse.ok();
    }

    @GetMapping("/stats")
    public ApiResponse<Map<String, Object>> stats() {
        return ApiResponse.ok(adminService.stats());
    }
}
