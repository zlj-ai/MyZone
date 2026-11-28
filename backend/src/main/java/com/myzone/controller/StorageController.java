package com.myzone.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.myzone.common.ApiResponse;
import com.myzone.entity.FileInfo;
import com.myzone.mapper.FileInfoMapper;
import com.myzone.security.SecurityUtils;
import com.myzone.service.AuthService;
import com.myzone.service.DekResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 当前用户存储概况。
 */
@RestController
@RequestMapping("/api/storage")
@RequiredArgsConstructor
public class StorageController {

    private final FileInfoMapper fileInfoMapper;
    private final DekResolver dekResolver;
    private final AuthService authService;

    @GetMapping("/summary")
    public ApiResponse<Map<String, Object>> summary() {
        long userId = SecurityUtils.currentUser().id();
        var user = authService.me(userId);

        Map<String, Long> categorySize = fileInfoMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                        .select(FileInfo::getCategory, FileInfo::getSize)
                        .eq(FileInfo::getUserId, userId)
                        .eq(FileInfo::getStatus, 0))
                .stream()
                .collect(Collectors.groupingBy(FileInfo::getCategory,
                        java.util.stream.Collectors.summingLong(f -> f.getSize() == null ? 0 : f.getSize())));

        long fileCount = fileInfoMapper.selectCount(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getUserId, userId)
                .eq(FileInfo::getIsFolder, false)
                .eq(FileInfo::getStatus, 0));
        long trashCount = fileInfoMapper.selectCount(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getUserId, userId)
                .eq(FileInfo::getStatus, 1));

        // 触发 DEK 解包缓存,提前暴露密钥问题
        dekResolver.resolve(userId);

        Map<String, Object> data = new HashMap<>();
        data.put("quotaBytes", user.quotaBytes());
        data.put("usedBytes", user.usedBytes());
        data.put("fileCount", fileCount);
        data.put("trashCount", trashCount);
        data.put("categorySize", categorySize);
        return ApiResponse.ok(data);
    }
}
