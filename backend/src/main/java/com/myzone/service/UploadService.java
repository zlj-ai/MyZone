package com.myzone.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.myzone.common.ApiException;
import com.myzone.dto.InstantUploadRequest;
import com.myzone.config.AppProperties;
import com.myzone.crypto.ChunkCrypto;
import com.myzone.crypto.EncryptedStreams;
import com.myzone.crypto.GcmCipher;
import com.myzone.dto.FileItem;
import com.myzone.dto.UploadInitRequest;
import com.myzone.dto.UploadInitResponse;
import com.myzone.entity.FileInfo;
import com.myzone.entity.UploadTask;
import com.myzone.entity.User;
import com.myzone.mapper.FileInfoMapper;
import com.myzone.mapper.UploadTaskMapper;
import com.myzone.mapper.UserMapper;
import com.myzone.storage.StorageClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.crypto.SecretKey;
import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 分片上传:加密后以分片对象直传 MinIO 暂存桶,完成后服务端合并,支持断点续传。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadService {

    private final UploadTaskMapper taskMapper;
    private final FileInfoMapper fileMapper;
    private final UserMapper userMapper;
    private final FileService fileService;
    private final DekResolver dekResolver;
    private final StorageClient storage;
    private final AppProperties properties;
    private final ThumbnailService thumbnailService;

    // ---------- 初始化 ----------

    @Transactional
    public UploadInitResponse init(long userId, UploadInitRequest req) {
        long chunkSize = properties.getUpload().getChunkSize();
        if (chunkSize % ChunkCrypto.BLOCK_SIZE != 0) {
            throw new ApiException(500, "分片大小必须是加密块(1MiB)的整数倍");
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new ApiException(401, "用户不存在");
        }
        long used = user.getUsedBytes() == null ? 0 : user.getUsedBytes();
        long quota = user.getQuotaBytes() == null ? 0 : user.getQuotaBytes();
        if (used + req.size() > quota) {
            throw new ApiException("空间不足:已用 " + human(used) + ",配额 " + human(quota)
                    + ",无法再存入 " + human(req.size()));
        }
        if (req.parentId() != null) {
            FileInfo parent = fileService.getOwned(userId, req.parentId());
            if (!Boolean.TRUE.equals(parent.getIsFolder())) {
                throw new ApiException("目标位置不是文件夹");
            }
        }
        String name = FileService.sanitizeName(req.name());
        String uploadId = UUID.randomUUID().toString().replace("-", "");
        String objectKey = "u" + userId + "/" + uploadId;
        byte[] nonce = GcmCipher.randomBytes(ChunkCrypto.NONCE_LENGTH);
        int totalChunks = (int) ((req.size() + chunkSize - 1) / chunkSize);

        UploadTask task = new UploadTask();
        task.setId(uploadId);
        task.setUserId(userId);
        task.setName(name);
        task.setParentId(req.parentId());
        task.setTotalSize(req.size());
        task.setChunkSize(chunkSize);
        task.setTotalChunks(totalChunks);
        task.setUploaded("");
        task.setObjectKey(objectKey);
        task.setNonce(Base64.getEncoder().encodeToString(nonce));
        task.setStatus(0);
        task.setCreatedAt(LocalDateTime.now());
        task.setUpdatedAt(LocalDateTime.now());
        taskMapper.insert(task);

        log.info("上传任务创建: user={} file={} size={} chunks={}", userId, name, req.size(), totalChunks);
        return new UploadInitResponse(uploadId, chunkSize, totalChunks, List.of());
    }

    // ---------- 分片上传 ----------

    /** 返回已上传的分片数。 */
    public int chunk(long userId, String uploadId, int index, byte[] body) {
        UploadTask task = requireTask(userId, uploadId);
        if (task.getStatus() != 0) {
            throw new ApiException("上传任务已结束,请重新发起");
        }
        Set<Integer> uploaded = parseUploaded(task.getUploaded());
        if (uploaded.contains(index)) {
            return uploaded.size(); // 幂等:重复上传直接成功
        }
        if (index < 0 || index >= task.getTotalChunks()) {
            throw new ApiException("分片序号越界");
        }
        // 要求按顺序上传,保证分片 0 携带文件头且合并顺序正确
        if (index > 0 && !uploaded.contains(index - 1)) {
            throw new ApiException("请按顺序上传分片(前一分片尚未上传)");
        }
        long expected = expectedChunkLength(task, index);
        if (body == null || body.length != expected) {
            throw new ApiException("分片数据长度不正确,期望 " + expected + " 字节,实际 "
                    + (body == null ? 0 : body.length));
        }

        SecretKey dek = dekResolver.resolve(userId);
        byte[] fileNonce = Base64.getDecoder().decode(task.getNonce());
        long startBlock = (long) index * (task.getChunkSize() / ChunkCrypto.BLOCK_SIZE);
        byte[] ciphertext = EncryptedStreams.encryptChunk(dek, fileNonce, startBlock, body, 0, body.length);
        Arrays.fill(body, (byte) 0); // 尽快清除内存中的明文

        // 分片 0 携带文件头,合并后最终对象 = [header][块0][块1]...
        if (index == 0) {
            byte[] header = EncryptedStreams.buildHeader(fileNonce);
            byte[] withHeader = new byte[header.length + ciphertext.length];
            System.arraycopy(header, 0, withHeader, 0, header.length);
            System.arraycopy(ciphertext, 0, withHeader, header.length, ciphertext.length);
            Arrays.fill(ciphertext, (byte) 0);
            ciphertext = withHeader;
        }

        String partKey = task.getObjectKey() + ".part-" + index;
        storage.put(properties.getMinio().getBucketParts(), partKey,
                new ByteArrayInputStream(ciphertext), ciphertext.length);

        uploaded.add(index);
        task.setUploaded(joinUploaded(uploaded));
        task.setUpdatedAt(LocalDateTime.now());
        taskMapper.updateById(task);
        return uploaded.size();
    }

    public UploadInitResponse status(long userId, String uploadId) {
        UploadTask task = requireTask(userId, uploadId);
        List<Integer> uploaded = new ArrayList<>(parseUploaded(task.getUploaded()));
        uploaded.sort(Integer::compareTo);
        return new UploadInitResponse(task.getId(), task.getChunkSize(), task.getTotalChunks(), uploaded);
    }

    // ---------- 完成 ----------

    @Transactional
    public FileItem complete(long userId, String uploadId) {
        UploadTask task = requireTask(userId, uploadId);
        if (task.getStatus() != 0) {
            throw new ApiException("上传任务已结束,请勿重复提交");
        }
        Set<Integer> uploaded = parseUploaded(task.getUploaded());
        if (uploaded.size() != task.getTotalChunks()) {
            throw new ApiException("还有 " + (task.getTotalChunks() - uploaded.size()) + " 个分片未上传");
        }

        byte[] fileNonce = Base64.getDecoder().decode(task.getNonce());
        String filesBucket = properties.getMinio().getBucketFiles();
        String partsBucket = properties.getMinio().getBucketParts();
        long size = task.getTotalSize();

        if (size == 0) {
            // 空文件:对象只含文件头
            storage.put(filesBucket, task.getObjectKey(),
                    new ByteArrayInputStream(EncryptedStreams.buildHeader(fileNonce)),
                    ChunkCrypto.HEADER_LENGTH);
        } else {
            List<StorageClient.PartRef> parts = new ArrayList<>();
            for (int i = 0; i < task.getTotalChunks(); i++) {
                long chunkLen = expectedChunkLength(task, i);
                long blocks = ChunkCrypto.blockCount(chunkLen);
                long partSize = chunkLen + blocks * ChunkCrypto.TAG_LENGTH
                        + (i == 0 ? ChunkCrypto.HEADER_LENGTH : 0);
                parts.add(new StorageClient.PartRef(partsBucket,
                        task.getObjectKey() + ".part-" + i, partSize));
            }
            storage.compose(filesBucket, task.getObjectKey(), parts);
        }

        // 清理分片对象与任务
        List<String> partKeys = new ArrayList<>();
        for (int i = 0; i < task.getTotalChunks(); i++) {
            partKeys.add(task.getObjectKey() + ".part-" + i);
        }
        storage.deleteBatch(partsBucket, partKeys);
        taskMapper.deleteById(uploadId);

        // 建立文件元数据(同名自动加后缀)
        String finalName = fileService.autoRenameName(userId, task.getParentId(), task.getName());
        String mime = MimeUtil.detect(finalName);
        FileInfo file = new FileInfo();
        file.setUserId(userId);
        file.setParentId(task.getParentId());
        file.setName(finalName);
        file.setIsFolder(false);
        file.setSize(size);
        file.setMime(mime);
        file.setCategory(MimeUtil.categoryOf(mime, finalName));
        file.setStorageKey(task.getObjectKey());
        file.setNonce(task.getNonce());
        file.setStatus(FileService.STATUS_NORMAL);
        file.setCreatedAt(LocalDateTime.now());
        file.setUpdatedAt(LocalDateTime.now());
        fileMapper.insert(file);

        userMapper.addUsedBytes(userId, size);
        log.info("上传完成: user={} file={} size={} -> {}", userId, finalName, size, task.getObjectKey());

        // 后台任务:计算 SHA-256、生成缩略图
        triggerPostProcess(file.getId());
        return FileItem.from(file, null);
    }

    public void cancel(long userId, String uploadId) {
        UploadTask task = requireTask(userId, uploadId);
        discard(task);
    }

    // ---------- 维护:未完成任务清理 ----------

    /** 未完成的上传任务统计:pending=上传中,stale=其中超过清理时限无进展的。 */
    public Map<String, Object> pendingStats() {
        int hours = properties.getUpload().getStaleHours();
        long pending = taskMapper.selectCount(new LambdaQueryWrapper<UploadTask>()
                .eq(UploadTask::getStatus, 0));
        // 功能关闭(时限 <= 0)时不统计超时
        long stale = hours <= 0 ? 0 : taskMapper.selectCount(new LambdaQueryWrapper<UploadTask>()
                .eq(UploadTask::getStatus, 0)
                .lt(UploadTask::getUpdatedAt, LocalDateTime.now().minusHours(hours)));
        return Map.<String, Object>of("pending", pending, "stale", stale, "staleHours", hours);
    }

    /** 清理超过清理时限无进展的上传任务(分片 + 任务记录),返回清理条数。 */
    public int purgeStale() {
        int hours = properties.getUpload().getStaleHours();
        if (hours <= 0) {
            return 0;
        }
        List<UploadTask> stale = taskMapper.selectList(new LambdaQueryWrapper<UploadTask>()
                .eq(UploadTask::getStatus, 0)
                .lt(UploadTask::getUpdatedAt, LocalDateTime.now().minusHours(hours)));
        for (UploadTask task : stale) {
            try {
                discard(task);
            } catch (Exception e) {
                log.warn("清理过期上传任务失败 id={} file={}: {}", task.getId(), task.getName(), e.toString());
            }
        }
        return stale.size();
    }

    /** 删除任务的全部暂存分片与任务记录(未上传的分片不存在,删除时忽略即可)。 */
    private void discard(UploadTask task) {
        List<String> partKeys = new ArrayList<>();
        int chunks = task.getTotalChunks() == null ? 0 : task.getTotalChunks();
        for (int i = 0; i < chunks; i++) {
            partKeys.add(task.getObjectKey() + ".part-" + i);
        }
        storage.deleteBatch(properties.getMinio().getBucketParts(), partKeys);
        taskMapper.deleteById(task.getId());
    }

    // ---------- 秒传(同用户内容去重) ----------

    /**
     * 秒传:客户端流式计算明文 SHA-256,若同一用户已有相同内容的文件,
     * 直接复用其密文对象建立新记录(同 DEK 同明文 = 同密文,无密码学问题),跳过上传。
     * 未命中返回 null,客户端回退到正常分片上传。
     */
    @Transactional
    public FileItem instant(long userId, com.myzone.dto.InstantUploadRequest req) {
        if (req.size() == 0) {
            return null; // 空文件走正常上传,对象只有文件头
        }
        FileInfo hit = fileMapper.selectOne(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getUserId, userId)
                .eq(FileInfo::getSha256, req.sha256().toLowerCase())
                .eq(FileInfo::getIsFolder, false)
                .eq(FileInfo::getStatus, FileService.STATUS_NORMAL)
                .isNotNull(FileInfo::getStorageKey)
                .last("LIMIT 1"));
        log.info("秒传查询: userId={} sha={} size={} hit={}", userId,
                req.sha256().substring(0, 8) + "…", req.size(), hit == null ? "null" : hit.getId());
        if (hit == null || hit.getSize() == null || !hit.getSize().equals(req.size())
                || hit.getNonce() == null || hit.getSha256() == null) {
            return null;
        }

        User user = userMapper.selectById(userId);
        long used = user.getUsedBytes() == null ? 0 : user.getUsedBytes();
        long quota = user.getQuotaBytes() == null ? 0 : user.getQuotaBytes();
        if (used + req.size() > quota) {
            throw new ApiException("空间不足:已用 " + human(used) + ",配额 " + human(quota)
                    + ",无法再存入 " + human(req.size()));
        }
        if (req.parentId() != null) {
            FileInfo parent = fileService.getOwned(userId, req.parentId());
            if (!Boolean.TRUE.equals(parent.getIsFolder())) {
                throw new ApiException("目标位置不是文件夹");
            }
        }
        String name = FileService.sanitizeName(req.name());
        String finalName = fileService.autoRenameName(userId, req.parentId(), name);
        String mime = MimeUtil.detect(finalName);

        FileInfo file = new FileInfo();
        file.setUserId(userId);
        file.setParentId(req.parentId());
        file.setName(finalName);
        file.setIsFolder(false);
        file.setSize(req.size());
        file.setMime(mime);
        file.setCategory(MimeUtil.categoryOf(mime, finalName));
        file.setStorageKey(hit.getStorageKey());
        file.setNonce(hit.getNonce());
        file.setSha256(hit.getSha256());
        file.setStatus(FileService.STATUS_NORMAL);
        file.setCreatedAt(LocalDateTime.now());
        file.setUpdatedAt(LocalDateTime.now());
        fileMapper.insert(file);
        userMapper.addUsedBytes(userId, req.size());
        log.info("秒传命中: user={} file={} size={} sha256={}", userId, finalName, req.size(),
                req.sha256().substring(0, 8) + "…");
        triggerPostProcess(file.getId());
        return FileItem.from(file, null);
    }

    // ---------- 工具 ----------

    private UploadTask requireTask(long userId, String uploadId) {
        UploadTask task = taskMapper.selectById(uploadId);
        if (task == null || task.getUserId() != userId) {
            throw new ApiException(404, "上传任务不存在");
        }
        return task;
    }

    /** 第 index 个分片的明文长度。 */
    private long expectedChunkLength(UploadTask task, int index) {
        long chunkSize = task.getChunkSize();
        long start = (long) index * chunkSize;
        long total = task.getTotalSize();
        if (index < task.getTotalChunks() - 1) {
            return chunkSize;
        }
        return total - start;
    }

    private Set<Integer> parseUploaded(String csv) {
        if (csv == null || csv.isBlank()) {
            return new java.util.TreeSet<>();
        }
        Set<Integer> set = new java.util.TreeSet<>();
        for (String s : csv.split(",")) {
            if (!s.isBlank()) {
                set.add(Integer.parseInt(s.trim()));
            }
        }
        return set;
    }

    private String joinUploaded(Set<Integer> uploaded) {
        StringBuilder sb = new StringBuilder();
        for (Integer i : uploaded) {
            if (!sb.isEmpty()) {
                sb.append(',');
            }
            sb.append(i);
        }
        return sb.toString();
    }

    /** 事务内触发后台收尾:注册 afterCommit,避免异步线程读到未提交数据。 */
    private void triggerPostProcess(Long fileId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    thumbnailService.postProcess(fileId);
                }
            });
        } else {
            thumbnailService.postProcess(fileId);
        }
    }

    private static String human(long bytes) {
        if (bytes < 1024) {
            return bytes + "B";
        }
        double v = bytes;
        for (String unit : new String[]{"KB", "MB", "GB", "TB"}) {
            v /= 1024;
            if (v < 1024) {
                return String.format("%.1f%s", v, unit);
            }
        }
        return String.format("%.1fPB", v / 1024);
    }
}
