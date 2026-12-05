package com.myzone.controller;

import com.myzone.common.ApiException;
import com.myzone.common.ApiResponse;
import com.myzone.common.PageResult;
import com.myzone.dto.FileItem;
import com.myzone.dto.ShareCreateRequest;
import com.myzone.dto.ShareVerifyRequest;
import com.myzone.entity.FileInfo;
import com.myzone.entity.Share;
import com.myzone.security.JwtService;
import com.myzone.security.SecurityUtils;
import com.myzone.service.FileService;
import com.myzone.service.MediaService;
import com.myzone.service.ShareService;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.SecretKey;
import java.util.List;
import java.util.Map;

/**
 * 分享管理(需登录)与公开访问(免登录)。
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ShareController {

    private final ShareService shareService;
    private final MediaService mediaService;
    private final JwtService jwtService;
    private final com.myzone.security.RateLimiter rateLimiter;

    // ---------- 需登录 ----------

    @GetMapping("/shares/list")
    public ApiResponse<PageResult<Map<String, Object>>> list(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "50") long size,
            @RequestParam(required = false) String filter) {
        return ApiResponse.ok(shareService.list(SecurityUtils.currentUser().id(),
                page, Math.min(size, 200), filter));
    }

    @GetMapping("/shares/stats")
    public ApiResponse<Map<String, Object>> stats() {
        return ApiResponse.ok(shareService.stats(SecurityUtils.currentUser().id()));
    }

    @PostMapping("/shares/create")
    public ApiResponse<Map<String, Object>> create(@Valid @RequestBody ShareCreateRequest req) {
        return ApiResponse.ok(shareService.create(SecurityUtils.currentUser().id(), req));
    }

    @DeleteMapping("/shares/{id}")
    public ApiResponse<Void> cancel(@PathVariable long id) {
        shareService.cancel(SecurityUtils.currentUser().id(), id);
        return ApiResponse.ok();
    }

    @DeleteMapping("/shares/expired")
    public ApiResponse<Integer> purgeInvalid() {
        return ApiResponse.ok(shareService.purgeInvalid(SecurityUtils.currentUser().id()));
    }

    @DeleteMapping("/shares/{id}/record")
    public ApiResponse<Void> removeRecord(@PathVariable long id) {
        shareService.removeRecord(SecurityUtils.currentUser().id(), id);
        return ApiResponse.ok();
    }

    // ---------- 公开访问(免登录) ----------

    @GetMapping("/public/share/{token}")
    public ApiResponse<Map<String, Object>> info(@PathVariable String token) {
        return ApiResponse.ok(shareService.shareInfo(token));
    }

    @PostMapping("/public/share/{token}/verify")
    public ApiResponse<Map<String, Object>> verify(@PathVariable String token,
                                                   @Valid @RequestBody ShareVerifyRequest req,
                                                   jakarta.servlet.http.HttpServletRequest request) {
        rateLimiter.checkShareVerify(token, request);
        return ApiResponse.ok(shareService.verify(token, req.code()));
    }

    @GetMapping("/public/share/{token}/list")
    public ApiResponse<List<FileItem>> sharedChildren(@PathVariable String token,
                                                      @RequestParam String st,
                                                      @RequestParam(required = false) Long id) {
        Claims claims = jwtService.parse(st, JwtService.TYPE_SHARE);
        long shareId = Long.parseLong(claims.getSubject());
        Share share = shareService.requireActiveShare(token);
        if (share.getId() != shareId) {
            throw new ApiException(401, "访问令牌与分享不匹配");
        }
        return ApiResponse.ok(shareService.sharedChildren(share, id));
    }

    @GetMapping("/public/share/{token}/raw")
    public void raw(@PathVariable String token, @RequestParam String st,
                    @RequestParam(required = false) Long id,
                    HttpServletRequest request, HttpServletResponse response) {
        ResolvedShare ctx = resolve(token, st, id);
        mediaService.writeSharePreview(ctx.dek, ctx.file, request, response);
    }

    @GetMapping("/public/share/{token}/download")
    public void download(@PathVariable String token, @RequestParam String st,
                         @RequestParam(required = false) Long id,
                         HttpServletResponse response) {
        ResolvedShare ctx = resolve(token, st, id);
        shareService.addDownloadCount(ctx.share);
        mediaService.writeShareDownload(ctx.dek, ctx.file, response);
    }

    @GetMapping("/public/share/{token}/thumb")
    public void thumb(@PathVariable String token, @RequestParam String st,
                      @RequestParam(required = false) Long id,
                      HttpServletResponse response) {
        ResolvedShare ctx = resolve(token, st, id);
        mediaService.writeShareThumb(ctx.dek, ctx.file, response);
    }

    @GetMapping("/public/share/{token}/transcode-raw")
    public void transcodeRaw(@PathVariable String token, @RequestParam String st,
                             @RequestParam(required = false) Long id,
                             HttpServletRequest request, HttpServletResponse response) {
        ResolvedShare ctx = resolve(token, st, id);
        mediaService.writeShareTranscode(ctx.dek, ctx.file, request, response);
    }

    /** 分享打包下载:ids 为空时打包整个分享(文件夹递归)。 */
    @GetMapping("/public/share/{token}/zip")
    public void zip(@PathVariable String token, @RequestParam String st,
                    @RequestParam(required = false) List<Long> ids,
                    HttpServletResponse response) {
        Claims claims = jwtService.parse(st, JwtService.TYPE_SHARE);
        long shareId = Long.parseLong(claims.getSubject());
        Share share = shareService.requireActiveShare(token);
        if (share.getId() != shareId) {
            throw new ApiException(401, "访问令牌与分享不匹配");
        }
        List<FileService.ZipEntry> entries = shareService.collectShareZipEntries(share, ids);
        shareService.addDownloadCount(share);
        mediaService.writeShareZip(shareService.ownerDek(share), entries, response);
    }

    private record ResolvedShare(Share share, FileInfo file, SecretKey dek) {
    }

    private ResolvedShare resolve(String token, String st, Long fileId) {
        Claims claims = jwtService.parse(st, JwtService.TYPE_SHARE);
        long shareId = Long.parseLong(claims.getSubject());
        Share share = shareService.requireActiveShare(token);
        if (share.getId() != shareId) {
            throw new ApiException(401, "访问令牌与分享不匹配");
        }
        FileInfo file = shareService.resolveSharedFile(share, fileId);
        return new ResolvedShare(share, file, shareService.ownerDek(share));
    }
}
