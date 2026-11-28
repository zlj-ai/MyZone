package com.myzone.service;

import com.myzone.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时任务:回收站超过保留期(默认 30 天,配置 trash-retention-days,0=关闭)的文件自动彻底清理。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TrashScheduler {

    private final FileService fileService;
    private final AppProperties properties;

    @Scheduled(cron = "0 0 3 * * ?")
    public void purgeExpiredTrash() {
        int days = properties.getTrashRetentionDays();
        if (days <= 0) {
            return;
        }
        try {
            int count = fileService.purgeExpiredTrash(days);
            if (count > 0) {
                log.info("回收站自动清理完成:彻底删除 {} 个顶层项(保留期 {} 天)", count, days);
            }
        } catch (Exception e) {
            log.warn("回收站自动清理失败: {}", e.getMessage());
        }
    }
}
