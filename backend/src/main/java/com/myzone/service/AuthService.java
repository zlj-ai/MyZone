package com.myzone.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.myzone.common.ApiException;
import com.myzone.crypto.KeyHierarchyService;
import com.myzone.dto.LoginRequest;
import com.myzone.dto.RegisterRequest;
import com.myzone.dto.UserInfo;
import com.myzone.entity.InviteCode;
import com.myzone.entity.User;
import com.myzone.mapper.InviteCodeMapper;
import com.myzone.mapper.UserMapper;
import com.myzone.security.JwtService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    /** 新用户默认配额:20 GB */
    public static final long DEFAULT_QUOTA = 20L * 1024 * 1024 * 1024;

    private final UserMapper userMapper;
    private final InviteCodeMapper inviteCodeMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final KeyHierarchyService keyHierarchy;

    @Transactional
    public Map<String, Object> register(RegisterRequest req) {
        String username = req.username().trim();
        InviteCode invite = inviteCodeMapper.selectOne(new LambdaQueryWrapper<InviteCode>()
                .eq(InviteCode::getCode, req.inviteCode().trim()));
        if (invite == null) {
            throw new ApiException("邀请码无效");
        }
        if (invite.getUsedBy() != null) {
            throw new ApiException("邀请码已被使用");
        }
        if (userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getUsername, username)) > 0) {
            throw new ApiException("用户名已存在");
        }

        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setRole("USER");
        user.setQuotaBytes(DEFAULT_QUOTA);
        user.setUsedBytes(0L);
        user.setStatus(1);
        user.setTokenVersion(0);
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());
        user.setDekWrapped(null);
        userMapper.insert(user);
        // 先插入拿到用户 ID,再生成独立数据加密密钥并由根密钥包裹(AAD 绑定用户 ID)
        user.setDekWrapped(keyHierarchy.generateWrappedDek(user.getId()));
        userMapper.updateById(user);

        invite.setUsedBy(user.getId());
        invite.setUsedAt(LocalDateTime.now());
        inviteCodeMapper.updateById(invite);

        log.info("新用户注册: {} (id={})", username, user.getId());
        return Map.of("token", jwtService.createAccessToken(user.getId(), user.getUsername(), user.getRole(),
                        user.getTokenVersion()),
                "user", toUserInfo(user));
    }

    public Map<String, Object> login(LoginRequest req) {
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, req.username().trim()));
        if (user == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new ApiException("用户名或密码错误");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new ApiException("账号已被禁用,请联系管理员");
        }
        return Map.of("token", jwtService.createAccessToken(user.getId(), user.getUsername(), user.getRole(),
                        user.getTokenVersion() == null ? 0 : user.getTokenVersion()),
                "user", toUserInfo(user));
    }

    public UserInfo me(long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new ApiException(401, "用户不存在");
        }
        return toUserInfo(user);
    }

    /** 用户自助修改密码:校验旧密码;递增令牌版本号使所有旧令牌失效(需重新登录)。 */
    public void changePassword(long userId, String oldPassword, String newPassword) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new ApiException(401, "用户不存在");
        }
        if (!passwordEncoder.matches(oldPassword, user.getPasswordHash())) {
            throw new ApiException("原密码错误");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        bumpTokenVersion(user);
        userMapper.updateById(user);
        log.info("用户修改密码: {} (id={}),全部旧令牌已失效", user.getUsername(), userId);
    }

    /** 登出:递增令牌版本号,当前令牌立即失效。 */
    public void logout(long userId) {
        User user = userMapper.selectById(userId);
        if (user != null) {
            bumpTokenVersion(user);
            userMapper.updateById(user);
        }
    }

    private void bumpTokenVersion(User user) {
        user.setTokenVersion((user.getTokenVersion() == null ? 0 : user.getTokenVersion()) + 1);
        user.setUpdatedAt(LocalDateTime.now());
    }

    public UserInfo toUserInfo(User user) {
        return new UserInfo(user.getId(), user.getUsername(), user.getRole(),
                user.getQuotaBytes(), user.getUsedBytes(), user.getStatus(), user.getCreatedAt());
    }
}
