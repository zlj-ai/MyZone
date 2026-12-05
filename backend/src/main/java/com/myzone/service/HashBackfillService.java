package com.myzone.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.myzone.entity.FileInfo;
import com.myzone.mapper.FileInfoMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 旧文件 SHA-256 补算:早期版本上传后的后台任务曾静默失效,导致部分文件 sha256 为空,
 * 无法参与秒传与重复文件检测。启动后延迟在维护线程中逐个补算(顺带补生成缩略图/播放能力探测)。
 */
@Slf4j
@Service
public class HashBackfillService {

    private static final int BATCH = 50;
    /** 启动后延迟,避开启动期的桶检查与健康检查。 */
    private static final long STARTUP_DELAY_MS = 30_000;

    private final FileInfoMapper fileMapper;
    private final ThumbnailService thumbnailService;
    private final ThreadPoolTaskExecutor executor;

    /** 已排队或运行中(防止重复触发把统计清零)。 */
    private final AtomicBoolean active = new AtomicBoolean();
    private volatile boolean running;
    private volatile int processed;
    private volatile int failed;
    private volatile LocalDateTime startedAt;
    private volatile LocalDateTime finishedAt;

    public HashBackfillService(FileInfoMapper fileMapper, ThumbnailService thumbnailService,
                               @Qualifier("maintenanceExecutor") ThreadPoolTaskExecutor executor) {
        this.fileMapper = fileMapper;
        this.thumbnailService = thumbnailService;
        this.executor = executor;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        executor.execute(() -> {
            try {
                Thread.sleep(STARTUP_DELAY_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            startAsync();
        });
    }

    /** 异步触发一次补算;已排队或运行中则返回 false。 */
    public boolean startAsync() {
        if (!active.compareAndSet(false, true)) {
            return false;
        }
        try {
            executor.execute(() -> {
                try {
                    runAll();
                } finally {
                    active.set(false);
                }
            });
        } catch (RuntimeException e) {
            active.set(false);
            throw e;
        }
        return true;
    }

    /** 尚未补算的文件数(含回收站中的)。 */
    public long pendingCount() {
        return fileMapper.selectCount(pendingQuery(null));
    }

    public Map<String, Object> status() {
        Map<String, Object> m = new HashMap<>();
        // 已排队但尚未开始执行也视为运行中,便于前端持续轮询
        m.put("running", running || active.get());
        m.put("pending", pendingCount());
        m.put("processed", processed);
        m.put("failed", failed);
        m.put("startedAt", startedAt);
        m.put("finishedAt", finishedAt);
        return m;
    }

    private void runAll() {
        running = true;
        processed = 0;
        failed = 0;
        startedAt = LocalDateTime.now();
        finishedAt = null;
        long lastId = 0;
        try {
            while (true) {
                // 游标分页:补算成功的行会退出结果集,按 id 递增推进避免漏项
                List<FileInfo> batch = fileMapper.selectList(pendingQuery(lastId));
                if (batch.isEmpty()) {
                    break;
                }
                for (FileInfo f : batch) {
                    lastId = f.getId();
                    thumbnailService.processSync(f.getId());
                    FileInfo after = fileMapper.selectById(f.getId());
                    if (after != null && after.getSha256() != null) {
                        processed++;
                    } else {
                        failed++;
                    }
                }
                log.info("哈希补算进行中: 已处理 {} 失败 {}", processed, failed);
            }
        } catch (Exception e) {
            log.warn("哈希补算中断: {}", e.toString());
        } finally {
            running = false;
            finishedAt = LocalDateTime.now();
            log.info("哈希补算结束: 处理 {} 失败 {} 剩余 {}", processed, failed, pendingCount());
        }
    }

    private LambdaQueryWrapper<FileInfo> pendingQuery(Long afterId) {
        LambdaQueryWrapper<FileInfo> w = new LambdaQueryWrapper<FileInfo>()
                .isNull(FileInfo::getSha256)
                .eq(FileInfo::getIsFolder, false)
                .isNotNull(FileInfo::getStorageKey);
        if (afterId != null) {
            w.gt(FileInfo::getId, afterId);
        }
        return w.orderByAsc(FileInfo::getId).last("LIMIT " + BATCH);
    }
}
