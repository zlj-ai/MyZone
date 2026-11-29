package com.myzone.controller;

import com.myzone.common.ApiResponse;
import com.myzone.dto.ChangePasswordRequest;
import com.myzone.dto.LoginRequest;
import com.myzone.dto.RegisterRequest;
import com.myzone.dto.UserInfo;
import com.myzone.security.SecurityUtils;
import com.myzone.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final com.myzone.security.RateLimiter rateLimiter;

    @PostMapping("/register")
    public ApiResponse<Map<String, Object>> register(@Valid @RequestBody RegisterRequest req,
                                                     jakarta.servlet.http.HttpServletRequest request) {
        rateLimiter.checkRegister(request);
        return ApiResponse.ok(authService.register(req));
    }

    @PostMapping("/login")
    public ApiResponse<Map<String, Object>> login(@Valid @RequestBody LoginRequest req,
                                                  jakarta.servlet.http.HttpServletRequest request) {
        rateLimiter.checkLogin(request);
        return ApiResponse.ok(authService.login(req));
    }

    @GetMapping("/me")
    public ApiResponse<UserInfo> me() {
        return ApiResponse.ok(authService.me(SecurityUtils.currentUser().id()));
    }

    @PostMapping("/password")
    public ApiResponse<Void> changePassword(@Valid @RequestBody ChangePasswordRequest req) {
        authService.changePassword(SecurityUtils.currentUser().id(), req.oldPassword(), req.newPassword());
        return ApiResponse.ok();
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout() {
        authService.logout(SecurityUtils.currentUser().id());
        return ApiResponse.ok();
    }
}
