package com.myzone.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.myzone.crypto.KeyHierarchyService;
import com.myzone.entity.User;
import com.myzone.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 启动初始化:轻量 schema 迁移(老库补列)+ 首次启动创建初始管理员。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserMapper userMapper;
    private final KeyHierarchyService keyHierarchy;
    private final AppProperties properties;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(String... args) {
        migrateSchema();
        ensureAdmin();
    }

    /** CREATE TABLE IF NOT EXISTS 不会修改已存在的表,新增列在此补齐。 */
    private void migrateSchema() {
        addColumnIfMissing("`user`", "token_version",
                "ALTER TABLE `user` ADD COLUMN `token_version` INT NOT NULL DEFAULT 0 COMMENT '令牌版本号'");
        addColumnIfMissing("file_info", "playable",
                "ALTER TABLE file_info ADD COLUMN `playable` TINYINT(1) NULL COMMENT '浏览器可直播'");
        addColumnIfMissing("file_info", "transcode_status",
                "ALTER TABLE file_info ADD COLUMN `transcode_status` TINYINT NULL COMMENT '转码状态'");
        addColumnIfMissing("file_info", "transcode_progress",
                "ALTER TABLE file_info ADD COLUMN `transcode_progress` INT NULL COMMENT '转码进度'");
        addColumnIfMissing("file_info", "transcode_key",
                "ALTER TABLE file_info ADD COLUMN `transcode_key` VARCHAR(128) NULL");
        addColumnIfMissing("file_info", "transcode_nonce",
                "ALTER TABLE file_info ADD COLUMN `transcode_nonce` VARCHAR(24) NULL");
        addColumnIfMissing("file_info", "transcode_size",
                "ALTER TABLE file_info ADD COLUMN `transcode_size` BIGINT NULL");
    }

    private void addColumnIfMissing(String table, String column, String ddl) {
        try {
            List<Integer> found = jdbcTemplate.query(
                    "SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() " +
                            "AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                    (rs, i) -> 1, table.replace("`", ""), column);
            if (found.isEmpty()) {
                jdbcTemplate.execute(ddl);
                log.info("schema 迁移:已为 {} 添加列 {}", table, column);
            }
        } catch (Exception e) {
            log.warn("schema 迁移检查失败({}.{}): {}", table, column, e.getMessage());
        }
    }

    private void ensureAdmin() {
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
        admin.setTokenVersion(0);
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
