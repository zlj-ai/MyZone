package com.myzone.controller;

import com.myzone.security.SecurityUtils;
import com.myzone.service.FileService;
import com.myzone.service.MediaService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 媒体流端点:支持 ?token= 查询参数鉴权(供 video/img/a 标签直接引用)。
 */
@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class MediaController {

    private final FileService fileService;
    private final MediaService mediaService;

    @GetMapping("/{id}/raw")
    public void raw(@PathVariable long id, HttpServletRequest request, HttpServletResponse response) {
        long userId = SecurityUtils.currentUser().id();
        mediaService.writePreview(userId, fileService.getOwned(userId, id), request, response);
    }

    @GetMapping("/{id}/download")
    public void download(@PathVariable long id, HttpServletResponse response) {
        long userId = SecurityUtils.currentUser().id();
        mediaService.writeDownload(userId, fileService.getOwned(userId, id), response);
    }

    @GetMapping("/{id}/transcode-raw")
    public void transcodeRaw(@PathVariable long id, HttpServletRequest request, HttpServletResponse response) {
        long userId = SecurityUtils.currentUser().id();
        mediaService.writeTranscodePreview(userId, fileService.getOwned(userId, id), request, response);
    }

    @GetMapping("/{id}/thumb")
    public void thumb(@PathVariable long id, HttpServletResponse response) {
        long userId = SecurityUtils.currentUser().id();
        mediaService.writeThumb(userId, fileService.getOwned(userId, id), response);
    }
}
