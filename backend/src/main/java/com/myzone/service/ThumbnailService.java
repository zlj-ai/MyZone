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
import java.nio.charset.StandardCharsets;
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

    /** 在调用线程同步执行(供哈希补算等维护任务逐个处理)。 */
    public void processSync(long fileId) {
        processFile(fileId, false);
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
            Boolean playableResult = null;
            if (image && file.getSize() > 0) {
                byte[] jpeg = imageThumbnail(head.toByteArray());
                if (jpeg != null) {
                    String key = saveThumb(file, jpeg);
                    thumbKey = key;
                    thumbSize = (long) jpeg.length;
                }
            } else if (video && file.getSize() > 0) {
                // 抽帧与编码探测共用同一个解密头部临时文件
                Path temp = null;
                try {
                    temp = Files.createTempFile("myzone-video-", ".bin");
                    Files.write(temp, head.toByteArray());
                    playableResult = probePlayable(temp);
                    byte[] jpeg = runFfmpegThumbnail(temp);
                    if (jpeg != null) {
                        String key = saveThumb(file, jpeg);
                        thumbKey = key;
                        thumbSize = (long) jpeg.length;
                    }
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

            FileInfo latest = fileMapper.selectById(fileId);
            if (latest != null) {
                latest.setSha256(sha256);
                if (playableResult != null) {
                    latest.setPlayable(playableResult);
                }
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

    /** ffprobe 探测编码:视频流 h264/vp8/vp9/av1 且音频流(如有)aac/mp3/opus/vorbis/flac → 浏览器可直播。 */
    private Boolean probePlayable(Path temp) {
        try {
            ProcessBuilder pb = new ProcessBuilder(properties.getFfmpegPath().replace("ffmpeg", "ffprobe"),
                    "-v", "error", "-print_format", "json", "-show_streams", temp.toString());
            pb.redirectErrorStream(true);
            Process process = pb.start();
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            String json = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            com.fasterxml.jackson.databind.JsonNode root =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
            boolean hasVideo = false, videoOk = true, audioOk = true;
            Set<String> okVideo = Set.of("h264", "vp8", "vp9", "av1");
            Set<String> okAudio = Set.of("aac", "mp3", "opus", "vorbis", "flac");
            for (com.fasterxml.jackson.databind.JsonNode stream : root.path("streams")) {
                String type = stream.path("codec_type").asText();
                String codec = stream.path("codec_name").asText("").toLowerCase();
                if ("video".equals(type)) {
                    hasVideo = true;
                    if (!okVideo.contains(codec)) {
                        videoOk = false;
                    }
                } else if ("audio".equals(type)) {
                    if (!okAudio.contains(codec)) {
                        audioOk = false;
                    }
                }
            }
            return hasVideo && videoOk && audioOk;
        } catch (Exception e) {
            log.debug("ffprobe 探测失败: {}", e.getMessage());
            return null;
        }
    }

    private byte[] runFfmpegThumbnail(Path temp) {
        try {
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
