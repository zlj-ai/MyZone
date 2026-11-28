package com.myzone.service;

import com.myzone.common.ApiException;
import com.myzone.config.AppProperties;
import com.myzone.crypto.EncryptedStreams;
import com.myzone.crypto.GcmCipher;
import com.myzone.crypto.KeyHierarchyService;
import com.myzone.entity.FileInfo;
import com.myzone.mapper.FileInfoMapper;
import com.myzone.storage.StorageClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import net.coobird.thumbnailator.Thumbnails;

/**
 * 上传后的异步收尾:单次解密流中顺带完成明文 SHA-256 与缩略图生成(缩略图同样加密落盘)。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ThumbnailService {

    private static final Set<String> IMAGE_MIMES = Set.of("image/jpeg", "image/png", "image/gif",
            "image/webp", "image/bmp");
    private static final Set<String> VIDEO_MIMES = Set.of("video/mp4", "video/webm", "video/quicktime",
            "video/x-msvideo", "video/x-matroska");
    /** 视频抽帧只需要文件头部若干 MB。 */
    private static final long VIDEO_HEAD_BYTES = 8L * 1024 * 1024;

    private final FileInfoMapper fileMapper;
    private final DekResolver dekResolver;
    private final StorageClient storage;
    private final AppProperties properties;

    /** 正在处理的文件,防止重复触发。 */
    private final Set<Long> processing = ConcurrentHashMap.newKeySet();
    private volatile Boolean ffmpegAvailable;

    /** 上传完成后异步执行:计算 SHA-256 + 生成缩略图。 */
    @Async("backgroundExecutor")
    public void postProcess(long fileId) {
        processFile(fileId, true);
    }

    /** 预览请求触发惰性生成;返回当前是否已有缩略图。 */
    public boolean ensureThumb(long fileId) {
        FileInfo file = fileMapper.selectById(fileId);
        if (file == null) {
            return false;
        }
        if (file.getThumbKey() != null) {
            return true;
        }
        if (!processing.contains(fileId)) {
            processFile(fileId, false);
        }
        return false;
    }

    private void processFile(long fileId, boolean required) {
        if (!processing.add(fileId)) {
            return;
        }
        try {
            FileInfo file = fileMapper.selectById(fileId);
            if (file == null || file.getStorageKey() == null) {
                return;
            }
            boolean image = file.getMime() != null && IMAGE_MIMES.contains(file.getMime().toLowerCase());
            boolean video = file.getMime() != null && VIDEO_MIMES.contains(file.getMime().toLowerCase());
            if (video && !ffmpegDetected()) {
                video = false;
            }
            long headLimit = image
                    ? Math.min(file.getSize(), properties.getThumbnail().getMaxSourceSizeMb() * 1024L * 1024L)
                    : video ? Math.min(file.getSize(), VIDEO_HEAD_BYTES) : 0;
            if (!image && !video && file.getSha256() != null) {
                return; // 无事可做
            }

            SecretKey dek = dekResolver.resolve(file.getUserId());
            InputStream ciphertext = storage.get(properties.getMinio().getBucketFiles(),
                    file.getStorageKey(), 0, -1);
            MessageDigest digest = KeyHierarchyService.sha256();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            try (InputStream plain = EncryptedStreams.decryptingStream(dek, ciphertext, file.getSize())) {
                byte[] buf = new byte[64 * 1024];
                long consumed = 0;
                int n;
                while ((n = plain.read(buf)) > 0) {
                    digest.update(buf, 0, n);
                    if (consumed < headLimit) {
                        head.write(buf, 0, (int) Math.min(n, headLimit - consumed));
                    }
                    consumed += n;
                }
            } catch (ApiException e) {
                log.warn("解密失败 file={}: {}", fileId, e.getMessage());
                return;
            }

            String sha256 = KeyHierarchyService.toHex(digest.digest());
            String thumbKey = null;
            Long thumbSize = null;
            if (image && file.getSize() > 0) {
                byte[] jpeg = imageThumbnail(head.toByteArray());
                if (jpeg != null) {
                    String key = saveThumb(file, jpeg);
                    thumbKey = key;
                    thumbSize = (long) jpeg.length;
                }
            } else if (video && file.getSize() > 0) {
                byte[] jpeg = videoThumbnail(head.toByteArray());
                if (jpeg != null) {
                    String key = saveThumb(file, jpeg);
                    thumbKey = key;
                    thumbSize = (long) jpeg.length;
                }
            }

            FileInfo latest = fileMapper.selectById(fileId);
            if (latest != null) {
                latest.setSha256(sha256);
                if (thumbKey != null) {
                    latest.setThumbKey(thumbKey);
                    latest.setThumbSize(thumbSize);
                }
                fileMapper.updateById(latest);
            }
            log.info("后台处理完成 file={} sha256={} thumb={}", fileId,
                    sha256.substring(0, Math.min(8, sha256.length())) + "…", thumbKey != null);
        } catch (Throwable e) {
            log.warn("上传收尾处理失败 file={}: {}", fileId, e.toString(), e);
        } finally {
            processing.remove(fileId);
        }
    }

    private byte[] imageThumbnail(byte[] source) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Thumbnails.of(new ByteArrayInputStream(source))
                    .size(properties.getThumbnail().getWidth(), properties.getThumbnail().getHeight())
                    .outputFormat("jpg")
                    .toOutputStream(out);
            return out.toByteArray();
        } catch (Exception e) {
            log.warn("图片缩略图生成失败: {}", e.getMessage());
            return null;
        }
    }

    private byte[] videoThumbnail(byte[] headBytes) {
        Path temp = null;
        try {
            temp = Files.createTempFile("myzone-thumb-", ".bin");
            Files.write(temp, headBytes);
            Path jpg = temp.resolveSibling(temp.getFileName() + ".jpg");
            ProcessBuilder pb = new ProcessBuilder(
                    properties.getFfmpegPath(), "-y", "-ss", "1", "-i", temp.toString(),
                    "-frames:v", "1", "-vf", "scale=" + properties.getThumbnail().getWidth() + ":-2",
                    "-f", "image2", "-vcodec", "mjpeg", jpg.toString());
            pb.redirectErrorStream(true);
            Process process = pb.start();
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            if (Files.exists(jpg) && Files.size(jpg) > 0) {
                return Files.readAllBytes(jpg);
            }
            return null;
        } catch (Exception e) {
            log.warn("视频缩略图生成失败: {}", e.getMessage());
            return null;
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                    Files.deleteIfExists(temp.resolveSibling(temp.getFileName() + ".jpg"));
                } catch (Exception ignored) {
                }
            }
        }
    }

    private String saveThumb(FileInfo file, byte[] jpeg) {
        SecretKey dek = dekResolver.resolve(file.getUserId());
        byte[] nonce = GcmCipher.randomBytes(com.myzone.crypto.ChunkCrypto.NONCE_LENGTH);
        byte[] header = EncryptedStreams.buildHeader(nonce);
        byte[] ct = EncryptedStreams.encryptChunk(dek, nonce, 0, jpeg, 0, jpeg.length);
        byte[] blob = new byte[header.length + ct.length];
        System.arraycopy(header, 0, blob, 0, header.length);
        System.arraycopy(ct, 0, blob, header.length, ct.length);

        String thumbKey = "u" + file.getUserId() + "/" + file.getId() + "-t"
                + System.currentTimeMillis() + ".enc";
        storage.put(properties.getMinio().getBucketThumbs(), thumbKey,
                new ByteArrayInputStream(blob), blob.length);
        return thumbKey;
    }

    private boolean ffmpegDetected() {
        Boolean detected = ffmpegAvailable;
        if (detected == null) {
            synchronized (this) {
                if (ffmpegAvailable == null) {
                    try {
                        Process p = new ProcessBuilder(properties.getFfmpegPath(), "-version")
                                .redirectErrorStream(true).start();
                        ffmpegAvailable = p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
                    } catch (Exception e) {
                        ffmpegAvailable = false;
                    }
                    if (!ffmpegAvailable) {
                        log.info("未检测到 ffmpeg,视频缩略图功能已降级(不影响其他功能)");
                    }
                }
                detected = ffmpegAvailable;
            }
        }
        return detected;
    }
}
