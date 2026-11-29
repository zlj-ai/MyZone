package com.myzone.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.myzone.common.ApiException;
import com.myzone.entity.InviteCode;
import com.myzone.entity.User;
import com.myzone.mapper.InviteCodeMapper;
import com.myzone.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 普通用户的邀请码:每人最多生成 USER_MAX_CODES 个(终身计数),管理员不限。
 * 邀请码归属记录在 created_by,管理员后台可见,便于追责。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InviteService {

    public static final int USER_MAX_CODES = 5;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] ALPHANUM = "abcdefghjkmnpqrstuvwxyz23456789".toCharArray();

    private final InviteCodeMapper inviteCodeMapper;
    private final UserMapper userMapper;

    public List<Map<String, Object>> myInvites(long userId) {
        return inviteCodeMapper.selectList(new LambdaQueryWrapper<InviteCode>()
                        .eq(InviteCode::getCreatedBy, userId)
                        .orderByDesc(InviteCode::getCreatedAt)).stream()
                .map(c -> {
                    Map<String, Object> item = new HashMap<>();
                    item.put("id", c.getId());
                    item.put("code", c.getCode());
                    item.put("usedBy", c.getUsedBy());
                    item.put("usedAt", c.getUsedAt());
                    item.put("createdAt", c.getCreatedAt());
                    return item;
                })
                .toList();
    }

    @Transactional
    public List<String> generateForUser(long userId, int count) {
        if (count < 1 || count > 20) {
            throw new ApiException("一次生成 1~20 个邀请码");
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new ApiException(401, "用户不存在");
        }
        long generated = inviteCodeMapper.selectCount(new LambdaQueryWrapper<InviteCode>()
                .eq(InviteCode::getCreatedBy, userId));
        if (!"ADMIN".equals(user.getRole()) && generated + count > USER_MAX_CODES) {
            throw new ApiException("普通用户最多生成 " + USER_MAX_CODES + " 个邀请码,当前已生成 " + generated + " 个");
        }
        List<String> codes = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            InviteCode invite = new InviteCode();
            invite.setCode(newCode());
            invite.setCreatedBy(userId);
            invite.setCreatedAt(LocalDateTime.now());
            inviteCodeMapper.insert(invite);
            codes.add(invite.getCode());
        }
        log.info("用户生成邀请码: {} (id={}) x{}", user.getUsername(), userId, count);
        return codes;
    }

    private String newCode() {
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            sb.append(ALPHANUM[RANDOM.nextInt(ALPHANUM.length)]);
        }
        return sb.toString();
    }
}
