package com.myzone.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * 健康检查(免鉴权):供 Docker healthcheck 与监控使用,校验数据库连通性。
 */
@RestController
@RequiredArgsConstructor
public class HealthController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/api/health")
    public Map<String, Object> health() {
        boolean dbOk;
        try {
            jdbcTemplate.execute("SELECT 1");
            dbOk = true;
        } catch (Exception e) {
            dbOk = false;
        }
        Map<String, Object> result = new HashMap<>();
        result.put("status", dbOk ? "ok" : "degraded");
        result.put("db", dbOk);
        return result;
    }
}
