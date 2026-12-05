package com.myzone.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时任务:清理长时间无进展的上传任务(暂存分片 + 任务记录),避免半途而废的上传长期占用对象存储。
 * 回收站清理在 03:00 执行,错开半小时。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UploadTaskScheduler {

    private final UploadService uploadService;

    @Scheduled(cron = "0 30 3 * * ?")
    public void purgeStaleUploadTasks() {
        try {
            int count = uploadService.purgeStale();
            if (count > 0) {
                log.info("过期上传任务清理完成:删除 {} 个无进展任务及其分片", count);
            }
        } catch (Exception e) {
            log.warn("过期上传任务清理失败: {}", e.getMessage());
        }
    }
}
