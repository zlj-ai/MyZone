package com.myzone.controller;

import com.myzone.common.ApiException;
import com.myzone.common.ApiResponse;
import com.myzone.service.HashBackfillService;
import com.myzone.service.UploadService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * 管理员维护工具:旧文件哈希补算、未完成上传任务清理的状态查看与手动触发。
 */
@RestController
@RequestMapping("/api/admin/maintenance")
@RequiredArgsConstructor
public class MaintenanceController {

    private final HashBackfillService hashBackfillService;
    private final UploadService uploadService;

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

    @GetMapping("/upload-tasks")
    public ApiResponse<Map<String, Object>> uploadTaskStats() {
        return ApiResponse.ok(uploadService.pendingStats());
    }

    /** 立即清理超过时限无进展的上传任务。 */
    @PostMapping("/upload-tasks/purge")
    public ApiResponse<Map<String, Object>> purgeUploadTasks() {
        Map<String, Object> result = new HashMap<>(uploadService.pendingStats());
        result.put("removed", uploadService.purgeStale());
        return ApiResponse.ok(result);
    }
}
