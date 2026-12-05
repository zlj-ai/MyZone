package com.myzone.controller;

import com.myzone.common.ApiException;
import com.myzone.common.ApiResponse;
import com.myzone.service.HashBackfillService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理员维护工具:旧文件哈希补算的状态查看与手动触发。
 */
@RestController
@RequestMapping("/api/admin/maintenance")
@RequiredArgsConstructor
public class MaintenanceController {

    private final HashBackfillService hashBackfillService;

    @GetMapping("/hash-backfill")
    public ApiResponse<Map<String, Object>> hashBackfillStatus() {
        return ApiResponse.ok(hashBackfillService.status());
    }

    @PostMapping("/hash-backfill/run")
    public ApiResponse<Map<String, Object>> runHashBackfill() {
        if (!hashBackfillService.startAsync()) {
            throw new ApiException("补算任务正在进行中");
        }
        return ApiResponse.ok(hashBackfillService.status());
    }
}
