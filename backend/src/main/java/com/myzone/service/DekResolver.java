package com.myzone.service;

import com.myzone.common.ApiException;
import com.myzone.crypto.KeyHierarchyService;
import com.myzone.entity.User;
import com.myzone.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;

/**
 * 解析用户数据加密密钥(DEK):读取用户包裹密钥 → 解包(内部带缓存)。
 */
@Service
@RequiredArgsConstructor
public class DekResolver {

    private final UserMapper userMapper;
    private final KeyHierarchyService keyHierarchy;

    public SecretKey resolve(long userId) {
        User user = userMapper.selectById(userId);
        if (user == null || user.getDekWrapped() == null) {
            throw new ApiException(404, "用户加密密钥不存在");
        }
        return keyHierarchy.unwrapDek(userId, user.getDekWrapped());
    }
}
