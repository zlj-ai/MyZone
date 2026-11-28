package com.myzone.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.myzone.crypto.KeyHierarchyService;
import com.myzone.entity.User;
import com.myzone.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 首次启动时创建初始管理员账号(admin / admin123),提示修改默认密码。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserMapper userMapper;
    private final KeyHierarchyService keyHierarchy;
    private final AppProperties properties;

    @Override
    public void run(String... args) {
        String username = properties.getInitAdmin().getUsername();
        if (userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getUsername, username)) > 0) {
            return;
        }
        User admin = new User();
        admin.setUsername(username);
        admin.setPasswordHash(new BCryptPasswordEncoder().encode(properties.getInitAdmin().getPassword()));
        admin.setRole("ADMIN");
        admin.setQuotaBytes(100L * 1024 * 1024 * 1024); // 管理员默认 100GB
        admin.setUsedBytes(0L);
        admin.setStatus(1);
        admin.setCreatedAt(LocalDateTime.now());
        admin.setUpdatedAt(LocalDateTime.now());
        admin.setDekWrapped(null);
        userMapper.insert(admin);
        admin.setDekWrapped(keyHierarchy.generateWrappedDek(admin.getId()));
        userMapper.updateById(admin);
        log.warn("已创建初始管理员账号「{}」,默认密码 {},请登录后立即修改!", username,
                properties.getInitAdmin().getPassword());
    }
}
