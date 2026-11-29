package com.myzone.service;

import com.myzone.common.ApiException;
import com.myzone.config.AppProperties;
import com.myzone.crypto.ChunkCrypto;
import com.myzone.crypto.EncryptedStreams;
import com.myzone.entity.FileInfo;
import com.myzone.entity.Share;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 流式解密输出:整文件下载、HTTP Range 视频播放、zip 打包、缩略图。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaService {

    private final DekResolver dekResolver;
    private final com.myzone.storage.StorageClient storage;
    private final AppProperties properties;
    private final FileService fileService;
    private final ThumbnailService thumbnailService;

    /**
     * 预览输出(支持 Range)。file 需为当前用户所有。
     */
    public void writePreview(long userId, FileInfo file, HttpServletRequest request,
                             HttpServletResponse response) {
        writeStream(dekResolver.resolve(userId), file, request, response, false);
    }

    /**
     * 下载输出(强制 attachment)。
     */
    public void writeDownload(long userId, FileInfo file, HttpServletResponse response) {
        writeStream(dekResolver.resolve(userId), file, null, response, true);
    }

    /** 分享预览输出(支持 Range)。 */
    public void writeSharePreview(javax.crypto.SecretKey dek, FileInfo file,
                                  HttpServletRequest request, HttpServletResponse response) {
        writeStream(dek, file, request, response, false);
    }

    /** 分享下载输出。 */
    public void writeShareDownload(javax.crypto.SecretKey dek, FileInfo file, HttpServletResponse response) {
        writeStream(dek, file, null, response, true);
    }

    /** 分享缩略图输出。 */
    public void writeShareThumb(javax.crypto.SecretKey dek, FileInfo file, HttpServletResponse response) {
        writeThumbWithDek(dek, file, response);
    }

    /**
     * 缩略图输出。若无缩略图则触发异步生成并返回 404。
     */
    public void writeThumb(long userId, FileInfo file, HttpServletResponse response) {
        if (file.getThumbKey() == null) {
            boolean ready = thumbnailService.ensureThumb(file.getId());
            if (!ready) {
                throw new ApiException(404, "缩略图生成中,请稍后刷新");
            }
            file = fileService.getOwned(userId, file.getId());
        }
        writeThumbWithDek(dekResolver.resolve(userId), file, response);
    }

    private void writeThumbWithDek(SecretKey dek, FileInfo file, HttpServletResponse response) {
        if (file.getThumbKey() == null) {
            throw new ApiException(404, "暂无缩略图");
        }
        InputStream ciphertext = storage.get(properties.getMinio().getBucketThumbs(),
                file.getThumbKey(), 0, -1);
        response.setContentType("image/jpeg");
        try (InputStream plain = EncryptedStreams.decryptingStream(dek, ciphertext,
                file.getThumbSize() == null ? 0 : file.getThumbSize())) {
            plain.transferTo(response.getOutputStream());
            response.getOutputStream().flush();
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(500, "缩略图读取失败: " + e.getMessage());
        }
    }

    /**
     * 多选打包下载:边解密边写入 zip 流。
     */
    public void writeZip(long userId, List<FileService.ZipEntry> entries, HttpServletResponse response) {
        writeZipWithDek(dekResolver.resolve(userId), entries, response);
    }

    /** 分享打包下载(免登录,凭分享访问令牌)。 */
    public void writeShareZip(SecretKey dek, List<FileService.ZipEntry> entries, HttpServletResponse response) {
        writeZipWithDek(dek, entries, response);
    }

    private void writeZipWithDek(SecretKey dek, List<FileService.ZipEntry> entries, HttpServletResponse response) {
        if (entries.isEmpty()) {
            throw new ApiException("没有可下载的文件");
        }
        response.setContentType("application/zip");
        response.setHeader("Content-Disposition", attachment("MyZone-Files.zip"));
        try (ZipOutputStream zip = new ZipOutputStream(response.getOutputStream(), StandardCharsets.UTF_8)) {
            for (FileService.ZipEntry entry : entries) {
                FileInfo f = entry.file();
                if (f.getStorageKey() == null) {
                    continue;
                }
                zip.putNextEntry(new ZipEntry(entry.zipPath()));
                InputStream ciphertext = storage.get(properties.getMinio().getBucketFiles(),
                        f.getStorageKey(), 0, -1);
                try (InputStream plain = EncryptedStreams.decryptingStream(dek, ciphertext, f.getSize())) {
                    plain.transferTo(zip);
                }
                zip.closeEntry();
            }
            zip.finish();
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            log.warn("zip 打包中断: {}", e.getMessage());
        }
    }

    // ---------- 内部 ----------

    private void writeStream(SecretKey dek, FileInfo file, HttpServletRequest request,
                             HttpServletResponse response, boolean attachment) {
        writeStream(dek, file.getStorageKey(), file.getNonce(), file.getSize(), file.getName(),
                request, response, attachment);
    }

    /** 按对象键/随机数/明文大小输出(支持转码版)。 */
    private void writeStream(SecretKey dek, String storageKey, String nonceBase64, Long sizeObj,
                             String filename, HttpServletRequest request,
                             HttpServletResponse response, boolean attachment) {
        long size = sizeObj == null ? 0 : sizeObj;
        String rangeHeader = request == null ? null : request.getHeader("Range");

        response.setHeader("Accept-Ranges", "bytes");
        response.setHeader("ETag", '"' + Base64.getEncoder().encodeToString(
                ("f" + storageKey + "-" + size).getBytes(StandardCharsets.UTF_8)) + '"');
        if (attachment) {
            response.setHeader("Content-Disposition", attachment(filename));
        } else {
            response.setHeader("Content-Disposition", "inline");
        }

        try {
            if (rangeHeader != null && rangeHeader.matches("bytes=\\d+-\\d*")) {
                String[] parts = rangeHeader.substring(6).split("-", 2);
                long start = Long.parseLong(parts[0]);
                long end = parts[1].isEmpty() ? size - 1 : Math.min(Long.parseLong(parts[1]), size - 1);
                if (start > end || start >= size) {
                    response.setStatus(416);
                    response.setHeader("Content-Range", "bytes */" + size);
                    return;
                }
                long length = end - start + 1;
                long firstBlock = start >>> ChunkCrypto.BLOCK_BITS;
                long lastBlock = end >>> ChunkCrypto.BLOCK_BITS;
                long skip = start & (ChunkCrypto.BLOCK_SIZE - 1);
                long ctOffset = ChunkCrypto.blockCiphertextOffset(firstBlock);
                long ctEnd = Math.min(
                        ChunkCrypto.blockCiphertextOffset(lastBlock) + ChunkCrypto.CT_BLOCK_SIZE,
                        ChunkCrypto.ciphertextSize(size));
                InputStream ciphertext = storage.get(properties.getMinio().getBucketFiles(),
                        storageKey, ctOffset, ctEnd - ctOffset);
                byte[] fileNonce = Base64.getDecoder().decode(nonceBase64);
                response.setStatus(206);
                response.setHeader("Content-Range", "bytes " + start + "-" + end + "/" + size);
                response.setContentLengthLong(length);
                try (InputStream plain = EncryptedStreams.decryptingStream(dek, ciphertext, size,
                        firstBlock, fileNonce, skip, length)) {
                    plain.transferTo(response.getOutputStream());
                    response.getOutputStream().flush();
                }
                return;
            }

            // 整文件输出
            response.setStatus(200);
            response.setContentLengthLong(size);
            InputStream ciphertext = storage.get(properties.getMinio().getBucketFiles(),
                    storageKey, 0, -1);
            try (InputStream plain = EncryptedStreams.decryptingStream(dek, ciphertext, size)) {
                plain.transferTo(response.getOutputStream());
                response.getOutputStream().flush();
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            // 客户端中断(视频拖动/取消下载)会触发 IOException,静默处理
            log.debug("流输出中断: {}", e.getMessage());
        }
    }

    /** 转码版流式输出(支持 Range)。 */
    public void writeTranscodePreview(long userId, FileInfo file, HttpServletRequest request,
                                      HttpServletResponse response) {
        writeTranscodeWithDek(dekResolver.resolve(userId), file, request, response);
    }

    /** 分享端转码版输出。 */
    public void writeShareTranscode(SecretKey dek, FileInfo file, HttpServletRequest request,
                                    HttpServletResponse response) {
        writeTranscodeWithDek(dek, file, request, response);
    }

    private void writeTranscodeWithDek(SecretKey dek, FileInfo file, HttpServletRequest request,
                                       HttpServletResponse response) {
        if (file.getTranscodeKey() == null || file.getTranscodeNonce() == null) {
            throw new ApiException(404, "转码版尚未生成");
        }
        String baseName = file.getName();
        int dot = baseName.lastIndexOf('.');
        if (dot > 0) {
            baseName = baseName.substring(0, dot);
        }
        writeStream(dek, file.getTranscodeKey(), file.getTranscodeNonce(),
                file.getTranscodeSize(), baseName + "-transcoded.mp4", request, response, false);
    }

    private static String attachment(String filename) {
        String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        return "attachment; filename=\"file_" + System.currentTimeMillis() + "\"; filename*=UTF-8''" + encoded;
    }
}
