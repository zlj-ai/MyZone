package com.myzone.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.myzone.common.ApiException;
import com.myzone.common.PageResult;
import com.myzone.config.AppProperties;
import com.myzone.dto.UserInfo;
import com.myzone.entity.FileInfo;
import com.myzone.entity.InviteCode;
import com.myzone.entity.Share;
import com.myzone.entity.UploadTask;
import com.myzone.entity.User;
import com.myzone.mapper.FileInfoMapper;
import com.myzone.mapper.InviteCodeMapper;
import com.myzone.mapper.ShareMapper;
import com.myzone.mapper.UploadTaskMapper;
import com.myzone.mapper.UserMapper;
import com.myzone.storage.StorageClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 管理员:用户管理(配额/禁用/重置密码/删除并销毁密钥)、邀请码、统计。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] ALPHANUM = "abcdefghjkmnpqrstuvwxyz23456789".toCharArray();

    private final UserMapper userMapper;
    private final FileInfoMapper fileInfoMapper;
    private final ShareMapper shareMapper;
    private final UploadTaskMapper taskMapper;
    private final InviteCodeMapper inviteCodeMapper;
    private final StorageClient storage;
    private final AppProperties properties;
    private final com.myzone.crypto.KeyHierarchyService keyHierarchy;

    // ---------- 用户 ----------

    public PageResult<UserInfo> users(long page, long size, String keyword) {
        LambdaQueryWrapper<User> qw = new LambdaQueryWrapper<User>()
                .like(StringUtils.hasText(keyword), User::getUsername, keyword)
                .orderByAsc(User::getId);
        Page<User> result = userMapper.selectPage(new Page<>(page, size), qw);
        List<UserInfo> items = result.getRecords().stream()
                .map(u -> new UserInfo(u.getId(), u.getUsername(), u.getRole(),
                        u.getQuotaBytes(), u.getUsedBytes(), u.getStatus(), u.getCreatedAt()))
                .toList();
        return new PageResult<>(items, result.getTotal());
    }

    @Transactional
    public void updateUser(long id, Long quotaBytes, Integer status, String newPassword) {
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new ApiException(404, "用户不存在");
        }
        if (quotaBytes != null) {
            if (quotaBytes < 0) {
                throw new ApiException("配额不能为负");
            }
            if (quotaBytes < (user.getUsedBytes() == null ? 0 : user.getUsedBytes())) {
                throw new ApiException("配额不能低于当前已用空间");
            }
            user.setQuotaBytes(quotaBytes);
        }
        if (status != null) {
            if ("ADMIN".equals(user.getRole()) && status != 1) {
                throw new ApiException("不能禁用管理员账号");
            }
            user.setStatus(status);
        }
        if (StringUtils.hasText(newPassword)) {
            user.setPasswordHash(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
                    .encode(newPassword.trim()));
            // 重置密码后使该用户所有旧令牌失效
            user.setTokenVersion((user.getTokenVersion() == null ? 0 : user.getTokenVersion()) + 1);
        }
        if (status != null && status != 1) {
            // 禁用后使所有旧令牌立即失效
            user.setTokenVersion((user.getTokenVersion() == null ? 0 : user.getTokenVersion()) + 1);
        }
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);
    }

    /** 删除用户并销毁其密钥:该用户所有文件永久不可读;对象异步批量清除。 */
    @Transactional
    public void deleteUser(long operatorId, long id) {
        if (operatorId == id) {
            throw new ApiException("不能删除自己");
        }
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new ApiException(404, "用户不存在");
        }
        if ("ADMIN".equals(user.getRole())
                && userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getRole, "ADMIN")) <= 1) {
            throw new ApiException("系统需要保留至少一个管理员");
        }

        // 删除该用户全部文件对象(文件 + 缩略图 + 转码版)与分片
        List<String> fileKeys = fileInfoMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                        .eq(FileInfo::getUserId, id).isNotNull(FileInfo::getStorageKey))
                .stream().map(FileInfo::getStorageKey).toList();
        List<String> transcodeKeys = fileInfoMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                        .eq(FileInfo::getUserId, id).isNotNull(FileInfo::getTranscodeKey))
                .stream().map(FileInfo::getTranscodeKey).toList();
        List<String> thumbKeys = fileInfoMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                        .eq(FileInfo::getUserId, id).isNotNull(FileInfo::getThumbKey))
                .stream().map(FileInfo::getThumbKey).toList();
        storage.deleteBatch(properties.getMinio().getBucketFiles(), fileKeys);
        if (!transcodeKeys.isEmpty()) {
            storage.deleteBatch(properties.getMinio().getBucketFiles(), transcodeKeys);
        }
        storage.deleteBatch(properties.getMinio().getBucketThumbs(), thumbKeys);
        List<UploadTask> tasks = taskMapper.selectList(new LambdaQueryWrapper<UploadTask>()
                .eq(UploadTask::getUserId, id));
        if (!tasks.isEmpty()) {
            List<String> partKeys = tasks.stream()
                    .flatMap(t -> java.util.stream.IntStream.range(0, t.getTotalChunks())
                            .mapToObj(i -> t.getObjectKey() + ".part-" + i))
                    .toList();
            storage.deleteBatch(properties.getMinio().getBucketParts(), partKeys);
            taskMapper.delete(new LambdaQueryWrapper<UploadTask>().eq(UploadTask::getUserId, id));
        }
        fileInfoMapper.delete(new LambdaQueryWrapper<FileInfo>().eq(FileInfo::getUserId, id));
        shareMapper.delete(new LambdaQueryWrapper<Share>().eq(Share::getUserId, id));
        userMapper.deleteById(id);
        keyHierarchy.evictDek(id); // 销毁解包缓存,密钥随行删除,文件永久不可读
        log.warn("用户已删除且密钥销毁: id={} username={}", id, user.getUsername());
    }

    // ---------- 邀请码 ----------

    public List<Map<String, Object>> inviteCodes() {
        return inviteCodeMapper.selectList(new LambdaQueryWrapper<InviteCode>()
                        .orderByDesc(InviteCode::getCreatedAt)).stream()
                .map(c -> {
                    Map<String, Object> item = new HashMap<>();
                    item.put("id", c.getId());
                    item.put("code", c.getCode());
                    item.put("usedBy", c.getUsedBy());
                    item.put("usedAt", c.getUsedAt());
                    item.put("createdAt", c.getCreatedAt());
                    return item;
                })
                .toList();
    }

    public List<String> generateInviteCodes(long operatorId, int count) {
        if (count < 1 || count > 20) {
            throw new ApiException("一次生成 1~20 个邀请码");
        }
        List<String> codes = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            String code;
            do {
                code = randomCode();
            } while (inviteCodeMapper.selectCount(new LambdaQueryWrapper<InviteCode>()
                    .eq(InviteCode::getCode, code)) > 0);
            InviteCode invite = new InviteCode();
            invite.setCode(code);
            invite.setCreatedBy(operatorId);
            invite.setCreatedAt(LocalDateTime.now());
            inviteCodeMapper.insert(invite);
            codes.add(code);
        }
        return codes;
    }

    public void deleteInviteCode(long id) {
        InviteCode invite = inviteCodeMapper.selectById(id);
        if (invite == null) {
            throw new ApiException(404, "邀请码不存在");
        }
        if (invite.getUsedBy() != null) {
            throw new ApiException("已使用的邀请码不能删除");
        }
        inviteCodeMapper.deleteById(id);
    }

    // ---------- 统计 ----------

    public Map<String, Object> stats() {
        long userCount = userMapper.selectCount(null);
        long folderCount = fileInfoMapper.selectCount(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getIsFolder, true));
        long fileCount = fileInfoMapper.selectCount(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getIsFolder, false).eq(FileInfo::getStatus, FileService.STATUS_NORMAL));
        long trashCount = fileInfoMapper.selectCount(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getIsFolder, false).eq(FileInfo::getStatus, FileService.STATUS_TRASH));

        Map<String, Long> categorySize = fileInfoMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                        .select(FileInfo::getCategory, FileInfo::getSize)
                        .eq(FileInfo::getStatus, FileService.STATUS_NORMAL)
                        .eq(FileInfo::getIsFolder, false))
                .stream()
                .collect(Collectors.groupingBy(FileInfo::getCategory,
                        Collectors.summingLong(f -> f.getSize() == null ? 0 : f.getSize())));

        List<User> users = userMapper.selectList(null);
        List<Map<String, Object>> perUser = users.stream()
                .map(u -> {
                    Map<String, Object> item = new HashMap<>();
                    item.put("username", u.getUsername());
                    item.put("usedBytes", u.getUsedBytes());
                    item.put("quotaBytes", u.getQuotaBytes());
                    return item;
                })
                .sorted((a, b) -> Long.compare((Long) b.get("usedBytes"), (Long) a.get("usedBytes")))
                .toList();

        Map<String, Object> stats = new HashMap<>();
        stats.put("userCount", userCount);
        stats.put("fileCount", fileCount);
        stats.put("folderCount", folderCount);
        stats.put("trashCount", trashCount);
        stats.put("categorySize", categorySize);
        stats.put("perUser", perUser);
        return stats;
    }

    private String randomCode() {
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            sb.append(ALPHANUM[RANDOM.nextInt(ALPHANUM.length)]);
        }
        return sb.toString();
    }
}
