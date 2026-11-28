package com.myzone.controller;

import com.myzone.common.ApiResponse;
import com.myzone.dto.FileItem;
import com.myzone.dto.InstantUploadRequest;
import com.myzone.dto.UploadInitRequest;
import com.myzone.dto.UploadInitResponse;
import com.myzone.security.SecurityUtils;
import com.myzone.service.UploadService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * 分片上传接口:分片为原始字节流(application/octet-stream),非 multipart。
 */
@Slf4j
@RestController
@RequestMapping("/api/upload")
@RequiredArgsConstructor
public class UploadController {

    private final UploadService uploadService;

    @PostMapping("/init")
    public ApiResponse<UploadInitResponse> init(@Valid @RequestBody UploadInitRequest req) {
        return ApiResponse.ok(uploadService.init(SecurityUtils.currentUser().id(), req));
    }

    /** 秒传:命中返回文件记录,未命中返回 null(客户端回退分片上传)。 */
    @PostMapping("/instant")
    public ApiResponse<FileItem> instant(@Valid @RequestBody InstantUploadRequest req) {
        return ApiResponse.ok(uploadService.instant(SecurityUtils.currentUser().id(), req));
    }

    @PostMapping("/{uploadId}/chunk")
    public ApiResponse<Integer> chunk(@PathVariable String uploadId,
                                      @RequestParam int index,
                                      HttpServletRequest request) throws IOException {
        long userId = SecurityUtils.currentUser().id();
        byte[] body = request.getInputStream().readAllBytes();
        if (body.length > 64 * 1024 * 1024) {
            return ApiResponse.error(400, "分片过大");
        }
        return ApiResponse.ok(uploadService.chunk(userId, uploadId, index, body));
    }

    @GetMapping("/{uploadId}/status")
    public ApiResponse<UploadInitResponse> status(@PathVariable String uploadId) {
        return ApiResponse.ok(uploadService.status(SecurityUtils.currentUser().id(), uploadId));
    }

    @PostMapping("/{uploadId}/complete")
    public ApiResponse<FileItem> complete(@PathVariable String uploadId) {
        return ApiResponse.ok(uploadService.complete(SecurityUtils.currentUser().id(), uploadId));
    }

    @DeleteMapping("/{uploadId}")
    public ApiResponse<Void> cancel(@PathVariable String uploadId) {
        uploadService.cancel(SecurityUtils.currentUser().id(), uploadId);
        return ApiResponse.ok();
    }
}
