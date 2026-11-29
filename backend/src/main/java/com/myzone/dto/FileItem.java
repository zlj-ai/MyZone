package com.myzone.dto;

import java.time.LocalDateTime;

/**
 * 文件/文件夹条目。path 仅在搜索、回收站等非目录树场景返回。
 */
public record FileItem(
        Long id,
        Long parentId,
        String name,
        Boolean isFolder,
        Long size,
        String mime,
        String category,
        Boolean hasThumb,
        String sha256,
        Boolean playable,
        Integer transcodeStatus,
        Integer transcodeProgress,
        LocalDateTime updatedAt,
        String path) {

    public static FileItem from(com.myzone.entity.FileInfo f, String path) {
        return new FileItem(f.getId(), f.getParentId(), f.getName(), f.getIsFolder(), f.getSize(),
                f.getMime(), f.getCategory(), f.getThumbKey() != null, f.getSha256(),
                f.getPlayable(), f.getTranscodeStatus(), f.getTranscodeProgress(),
                f.getUpdatedAt(), path);
    }
}
