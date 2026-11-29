package com.myzone.controller;

import com.myzone.common.ApiResponse;
import com.myzone.common.PageResult;
import com.myzone.dto.BatchMoveRequest;
import com.myzone.dto.BatchRequest;
import com.myzone.dto.FileItem;
import com.myzone.dto.MkdirRequest;
import com.myzone.dto.MoveRequest;
import com.myzone.dto.RenameRequest;
import com.myzone.dto.UpdateContentRequest;
import com.myzone.security.SecurityUtils;
import com.myzone.service.FileService;
import com.myzone.service.MediaService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class FileController {

    private final FileService fileService;
    private final MediaService mediaService;
    private final com.myzone.service.TranscodeService transcodeService;

    @GetMapping("/list")
    public ApiResponse<PageResult<FileItem>> list(
            @RequestParam(required = false) Long parentId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "50") long size,
            @RequestParam(defaultValue = "name") String sortBy,
            @RequestParam(defaultValue = "asc") String sortOrder,
            @RequestParam(required = false) Long minSize,
            @RequestParam(required = false) Long maxSize,
            @RequestParam(required = false) Integer recentDays) {
        return ApiResponse.ok(fileService.list(SecurityUtils.currentUser().id(), parentId,
                category, keyword, page, Math.min(size, 200), sortBy, sortOrder,
                minSize, maxSize, recentDays));
    }

    @PostMapping("/folder")
    public ApiResponse<FileItem> mkdir(@Valid @RequestBody MkdirRequest req) {
        return ApiResponse.ok(fileService.mkdir(SecurityUtils.currentUser().id(), req));
    }

    @GetMapping("/tree")
    public ApiResponse<List<Map<String, Object>>> tree() {
        return ApiResponse.ok(fileService.folderTree(SecurityUtils.currentUser().id()));
    }

    @GetMapping("/breadcrumbs/{id}")
    public ApiResponse<List<Map<String, Object>>> breadcrumbs(@PathVariable long id) {
        return ApiResponse.ok(fileService.breadcrumbs(SecurityUtils.currentUser().id(), id));
    }

    @PutMapping("/{id}/name")
    public ApiResponse<FileItem> rename(@PathVariable long id, @Valid @RequestBody RenameRequest req) {
        return ApiResponse.ok(fileService.rename(SecurityUtils.currentUser().id(), id, req));
    }

    @PutMapping("/{id}/content")
    public ApiResponse<FileItem> updateContent(@PathVariable long id,
                                               @Valid @RequestBody UpdateContentRequest req) {
        return ApiResponse.ok(fileService.updateTextContent(
                SecurityUtils.currentUser().id(), id, req.content()));
    }

    @PutMapping("/{id}/move")
    public ApiResponse<Void> move(@PathVariable long id, @RequestBody MoveRequest req) {
        fileService.move(SecurityUtils.currentUser().id(), List.of(id), req.targetParentId());
        return ApiResponse.ok();
    }

    @PostMapping("/batch/trash")
    public ApiResponse<Void> batchTrash(@Valid @RequestBody BatchRequest req) {
        fileService.toTrash(SecurityUtils.currentUser().id(), req.ids());
        return ApiResponse.ok();
    }

    @PostMapping("/batch/move")
    public ApiResponse<Void> batchMove(@Valid @RequestBody BatchMoveRequest req) {
        fileService.move(SecurityUtils.currentUser().id(), req.ids(), req.targetParentId());
        return ApiResponse.ok();
    }

    // ---------- 视频转码 ----------

    @PostMapping("/{id}/transcode")
    public ApiResponse<Void> startTranscode(@PathVariable long id) {
        transcodeService.start(SecurityUtils.currentUser().id(), id);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}/transcode")
    public ApiResponse<Void> cancelTranscode(@PathVariable long id) {
        transcodeService.cancel(SecurityUtils.currentUser().id(), id);
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/transcode")
    public ApiResponse<Map<String, Object>> transcodeStatus(@PathVariable long id) {
        return ApiResponse.ok(transcodeService.status(SecurityUtils.currentUser().id(), id));
    }

    @GetMapping("/duplicates")
    public ApiResponse<List<Map<String, Object>>> duplicates() {
        return ApiResponse.ok(fileService.findDuplicates(SecurityUtils.currentUser().id()));
    }

    @GetMapping("/zip")
    public void zip(@RequestParam("ids") List<Long> ids, HttpServletResponse response) {
        List<FileService.ZipEntry> entries = fileService.collectZipEntries(
                SecurityUtils.currentUser().id(), ids);
        mediaService.writeZip(SecurityUtils.currentUser().id(), entries, response);
    }

    // ---------- 回收站 ----------

    @GetMapping("/trash/list")
    public ApiResponse<PageResult<FileItem>> trashList(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "50") long size) {
        return ApiResponse.ok(fileService.trashList(SecurityUtils.currentUser().id(),
                page, Math.min(size, 200)));
    }

    @PutMapping("/trash/{id}/restore")
    public ApiResponse<Void> restore(@PathVariable long id) {
        fileService.restore(SecurityUtils.currentUser().id(), id);
        return ApiResponse.ok();
    }

    @DeleteMapping("/trash/{id}")
    public ApiResponse<Map<String, Object>> purge(@PathVariable long id) {
        long freed = fileService.purge(SecurityUtils.currentUser().id(), id);
        return ApiResponse.ok(Map.of("freedBytes", freed));
    }

    @DeleteMapping("/trash")
    public ApiResponse<Map<String, Object>> emptyTrash() {
        long freed = fileService.emptyTrash(SecurityUtils.currentUser().id());
        return ApiResponse.ok(Map.of("freedBytes", freed));
    }
}
