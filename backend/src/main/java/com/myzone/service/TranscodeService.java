package com.myzone.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.myzone.common.ApiException;
import com.myzone.config.AppProperties;
import com.myzone.crypto.ChunkCrypto;
import com.myzone.crypto.EncryptedStreams;
import com.myzone.crypto.GcmCipher;
import com.myzone.entity.FileInfo;
import com.myzone.mapper.FileInfoMapper;
import com.myzone.mapper.UserMapper;
import com.myzone.storage.StorageClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 视频转码管线:不可直播(H.265/mkv/avi 等)的视频后台转 H.264/AAC MP4。
 * 单线程队列避免拖垮在线服务;支持进度查询与取消;转码版同样加密落 MinIO。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TranscodeService {

    private static final Set<Integer> ACTIVE_STATUS = Set.of(1, 2); // 排队中/进行中

    private final FileInfoMapper fileMapper;
    private final UserMapper userMapper;
    private final DekResolver dekResolver;
    private final StorageClient storage;
    private final AppProperties properties;
    private final org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor transcodeExecutor;

    /** 正在运行的 ffmpeg 进程,用于取消。 */
    private final ConcurrentHashMap<Long, Process> running = new ConcurrentHashMap<>();
    private final Set<Long> cancelled = ConcurrentHashMap.newKeySet();

    // ---------- 对外接口 ----------

    /** 发起转码(校验后置为排队状态并投入异步队列)。 */
    public void start(long userId, long fileId) {
        FileInfo file = requireOwned(userId, fileId);
        if (!"VIDEO".equals(file.getCategory())) {
            throw new ApiException("仅视频支持转码");
        }
        if (Boolean.TRUE.equals(file.getPlayable())) {
            throw new ApiException("该视频浏览器可直接播放,无需转码");
        }
        if (file.getTranscodeStatus() != null && ACTIVE_STATUS.contains(file.getTranscodeStatus())) {
            throw new ApiException("转码已在进行中");
        }
        if (file.getTranscodeStatus() != null && file.getTranscodeStatus() == 3) {
            throw new ApiException("转码版已存在");
        }
        markStatus(fileId, 1, null);
        runTranscodeAsync(fileId);
    }

    public void cancel(long userId, long fileId) {
        FileInfo file = requireOwned(userId, fileId);
        if (file.getTranscodeStatus() == null || !ACTIVE_STATUS.contains(file.getTranscodeStatus())) {
            throw new ApiException("当前没有进行中的转码");
        }
        cancelled.add(fileId);
        Process process = running.get(fileId);
        if (process != null) {
            process.destroyForcibly();
        }
        markStatus(fileId, 4, null);
        log.info("转码已取消: file={}", fileId);
    }

    public Map<String, Object> status(long userId, long fileId) {
        FileInfo file = requireOwned(userId, fileId);
        Map<String, Object> result = new HashMap<>();
        result.put("status", file.getTranscodeStatus());
        result.put("progress", file.getTranscodeProgress());
        result.put("ready", file.getTranscodeStatus() != null && file.getTranscodeStatus() == 3);
        return result;
    }

    // ---------- 管线 ----------

    @Async("transcodeExecutor")
    public void runTranscodeAsync(long fileId) {
        FileInfo file = fileMapper.selectById(fileId);
        if (file == null || file.getStorageKey() == null) {
            return;
        }
        Path source = null;
        Path output = null;
        try {
            markStatus(fileId, 2, 0);
            SecretKey dek = dekResolver.resolve(file.getUserId());

            // 1. 解密原片到临时文件
            byte[] fileNonce = Base64.getDecoder().decode(file.getNonce());
            InputStream ciphertext = storage.get(properties.getMinio().getBucketFiles(),
                    file.getStorageKey(), 0, -1);
            source = Files.createTempFile("myzone-src-", ".bin");
            try (InputStream plain = EncryptedStreams.decryptingStream(dek, ciphertext, file.getSize())) {
                Files.copy(plain, source, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }

            // 2. 读取总时长用于进度
            double totalSeconds = probeDuration(source);

            // 3. ffmpeg 转码 H.264/AAC MP4(faststart 便于边下边播)
            output = Files.createTempFile("myzone-out-", ".mp4");
            ProcessBuilder pb = new ProcessBuilder(
                    properties.getFfmpegPath(), "-y", "-i", source.toString(),
                    "-c:v", "libx264", "-preset", "veryfast", "-crf", "23",
                    "-c:a", "aac", "-b:a", "128k",
                    "-movflags", "+faststart",
                    "-progress", "pipe:1", "-nostats", output.toString());
            pb.redirectErrorStream(true);
            Process process = pb.start();
            running.put(fileId, process);

            long lastUpdate = 0;
            try (var reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (cancelled.contains(fileId)) {
                        process.destroyForcibly();
                        markStatus(fileId, 4, null);
                        return;
                    }
                    if (line.startsWith("out_time_us=") && totalSeconds > 0) {
                        long us = Long.parseLong(line.substring("out_time_us=".length()).trim());
                        int progress = (int) Math.min(99, us / 1_000_000.0 / totalSeconds * 100);
                        long now = System.currentTimeMillis();
                        if (now - lastUpdate > 2000) {
                            lastUpdate = now;
                            markStatus(fileId, 2, progress);
                        }
                    }
                }
            }
            if (!process.waitFor(6, TimeUnit.HOURS)) {
                process.destroyForcibly();
                markStatus(fileId, 4, null);
                return;
            }
            if (process.exitValue() != 0 || !Files.exists(output) || Files.size(output) == 0) {
                markStatus(fileId, 4, null);
                log.warn("转码失败 file={} ffmpeg exit={}", fileId, process.exitValue());
                return;
            }

            // 4. 加密转码版并上传(惰性加密流,内存仅占一个块)
            SecretKey dek2 = dekResolver.resolve(file.getUserId());
            byte[] nonce = GcmCipher.randomBytes(ChunkCrypto.NONCE_LENGTH);
            long outSize = Files.size(output);
            long blocks = ChunkCrypto.blockCount(outSize);
            long totalCt = ChunkCrypto.HEADER_LENGTH + outSize + blocks * ChunkCrypto.TAG_LENGTH;

            String transcodeKey = file.getStorageKey() + ".transcode";
            try (InputStream in = Files.newInputStream(output);
                 InputStream encrypted = new EncryptingInputStream(in, dek2, nonce)) {
                storage.put(properties.getMinio().getBucketFiles(), transcodeKey, encrypted, totalCt);
            }

            FileInfo latest = fileMapper.selectById(fileId);
            if (latest != null) {
                latest.setTranscodeStatus(3);
                latest.setTranscodeProgress(100);
                latest.setTranscodeKey(transcodeKey);
                latest.setTranscodeNonce(Base64.getEncoder().encodeToString(nonce));
                latest.setTranscodeSize(outSize);
                latest.setUpdatedAt(LocalDateTime.now());
                fileMapper.updateById(latest);
            }
            userMapper.addUsedBytes(file.getUserId(), outSize);
            log.info("转码完成 file={} 原始 {}B → MP4 {}B", fileId, file.getSize(), outSize);
        } catch (Exception e) {
            log.warn("转码异常 file={}: {}", fileId, e.getMessage());
            markStatus(fileId, 4, null);
        } finally {
            running.remove(fileId);
            cancelled.remove(fileId);
            cleanup(source);
            cleanup(output);
        }
    }

    /**
     * 惰性加密流:按块读取明文文件并加密,输出 [header][块密文...] 与完整加密对象逐字节一致。
     */
    private static final class EncryptingInputStream extends InputStream {

        private final InputStream in;
        private final SecretKey dek;
        private final byte[] fileNonce;
        private long blockIndex = 0;
        private byte[] current = null;
        private int pos = 0;
        private boolean headerPending = true;
        private boolean eof = false;

        EncryptingInputStream(InputStream in, SecretKey dek, byte[] fileNonce) {
            this.in = in;
            this.dek = dek;
            this.fileNonce = fileNonce;
        }

        @Override
        public int read() throws java.io.IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n == -1 ? -1 : (one[0] & 0xff);
        }

        @Override
        public int read(byte[] buf, int off, int len) throws java.io.IOException {
            if (eof) {
                return -1;
            }
            if (headerPending) {
                current = EncryptedStreams.buildHeader(fileNonce);
                pos = 0;
                headerPending = false;
                return take(buf, off, len);
            }
            if (current == null || pos >= current.length) {
                byte[] plain = new byte[ChunkCrypto.BLOCK_SIZE];
                int n = in.readNBytes(plain, 0, ChunkCrypto.BLOCK_SIZE);
                if (n == 0) {
                    eof = true;
                    return -1;
                }
                current = EncryptedStreams.encryptChunk(dek, fileNonce, blockIndex++, plain, 0, n);
                pos = 0;
            }
            return take(buf, off, len);
        }

        private int take(byte[] buf, int off, int len) {
            int n = Math.min(len, current.length - pos);
            System.arraycopy(current, pos, buf, off, n);
            pos += n;
            return n;
        }
    }

    private double probeDuration(Path file) {
        try {
            ProcessBuilder pb = new ProcessBuilder(properties.getFfmpegPath().replace("ffmpeg", "ffprobe"),
                    "-v", "error", "-show_entries", "format=duration", "-print_format", "json", file.toString());
            pb.redirectErrorStream(true);
            Process process = pb.start();
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return 0;
            }
            String json = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            com.fasterxml.jackson.databind.JsonNode node = new com.fasterxml.jackson.databind.ObjectMapper()
                    .readTree(json).path("format").path("duration");
            return node.isMissingNode() ? 0 : node.asDouble();
        } catch (Exception e) {
            return 0;
        }
    }

    private void markStatus(long fileId, Integer status, Integer progress) {
        FileInfo latest = fileMapper.selectById(fileId);
        if (latest != null) {
            latest.setTranscodeStatus(status);
            if (progress != null) {
                latest.setTranscodeProgress(progress);
            }
            latest.setUpdatedAt(LocalDateTime.now());
            fileMapper.updateById(latest);
        }
    }

    private FileInfo requireOwned(long userId, long fileId) {
        FileInfo f = fileMapper.selectById(fileId);
        if (f == null || f.getUserId() == null || f.getUserId() != userId) {
            throw new ApiException(404, "文件不存在或无权访问");
        }
        return f;
    }

    private void cleanup(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (Exception ignored) {
            }
        }
    }
}
