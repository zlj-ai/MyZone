package com.myzone.controller;

import com.myzone.common.ApiResponse;
import com.myzone.security.SecurityUtils;
import com.myzone.service.InviteService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 所有登录用户可用的邀请码接口(普通用户有数量上限,管理员不限)。
 */
@RestController
@RequestMapping("/api/invites")
@RequiredArgsConstructor
public class InviteController {

    private final InviteService inviteService;

    public record GenerateRequest(@Min(1) @Max(20) int count) {
    }

    @GetMapping("/my")
    public ApiResponse<List<Map<String, Object>>> my() {
        return ApiResponse.ok(inviteService.myInvites(SecurityUtils.currentUser().id()));
    }

    @PostMapping("/generate")
    public ApiResponse<List<String>> generate(@Valid @RequestBody GenerateRequest req) {
        return ApiResponse.ok(inviteService.generateForUser(SecurityUtils.currentUser().id(), req.count()));
    }
}
