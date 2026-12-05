package com.myzone.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.myzone.common.ApiException;
import com.myzone.common.PageResult;
import com.myzone.dto.FileItem;
import com.myzone.dto.ShareCreateRequest;
import com.myzone.entity.FileInfo;
import com.myzone.entity.Share;
import com.myzone.entity.User;
import com.myzone.mapper.FileInfoMapper;
import com.myzone.mapper.ShareMapper;
import com.myzone.mapper.UserMapper;
import com.myzone.security.JwtService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 分享链接:创建(提取码/有效期)、管理、公开访问校验。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ShareService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] ALPHANUM = "abcdefghjkmnpqrstuvwxyz23456789".toCharArray();

    private final ShareMapper shareMapper;
    private final FileInfoMapper fileInfoMapper;
    private final UserMapper userMapper;
    private final FileService fileService;
    private final JwtService jwtService;
    private final DekResolver dekResolver;

    // ---------- 管理 ----------

    public Map<String, Object> create(long userId, ShareCreateRequest req) {
        FileInfo file = fileService.getOwned(userId, req.fileId());
        Share share = new Share();
        share.setUserId(userId);
        share.setFileId(file.getId());
        share.setToken(newToken());
        if (req.extractCode() != null && !req.extractCode().isBlank()) {
            String code = req.extractCode().trim();
            if (!code.matches("[A-Za-z0-9]{4,8}")) {
                throw new ApiException("提取码需为 4~8 位字母或数字");
            }
            share.setExtractCode(code.toLowerCase());
        }
        int days = req.expireDays() == null ? 0 : req.expireDays();
        share.setExpireAt(days > 0 ? LocalDateTime.now().plusDays(days) : null);
        share.setStatus(0);
        share.setViewCount(0);
        share.setDownloadCount(0);
        share.setCreatedAt(LocalDateTime.now());
        shareMapper.insert(share);
        return Map.of("id", share.getId(), "token", share.getToken(),
                "extractCode", share.getExtractCode() == null ? "" : share.getExtractCode());
    }

    /**
     * @param filter all=全部 / active=生效中 / invalid=已取消或已过期
     */
    public PageResult<Map<String, Object>> list(long userId, long page, long size, String filter) {
        LambdaQueryWrapper<Share> wrapper = new LambdaQueryWrapper<Share>().eq(Share::getUserId, userId);
        LocalDateTime now = LocalDateTime.now();
        if ("active".equals(filter)) {
            wrapper.and(w -> w.eq(Share::getStatus, 0)
                    .and(x -> x.isNull(Share::getExpireAt).or().ge(Share::getExpireAt, now)));
        } else if ("invalid".equals(filter)) {
            wrapper.and(w -> w.ne(Share::getStatus, 0)
                    .or(x -> x.isNotNull(Share::getExpireAt).lt(Share::getExpireAt, now)));
        }
        wrapper.orderByDesc(Share::getCreatedAt);
        Page<Share> result = shareMapper.selectPage(new Page<>(page, size), wrapper);
        List<Map<String, Object>> items = result.getRecords().stream().map(this::toItem).toList();
        return new PageResult<>(items, result.getTotal());
    }

    /** 各状态数量(用于筛选页签角标)。 */
    public Map<String, Object> stats(long userId) {
        List<Share> shares = userShares(userId);
        long active = shares.stream().filter(s -> effectiveStatus(s) == 0).count();
        long invalid = shares.size() - active;
        return Map.of("total", (long) shares.size(), "active", active, "invalid", invalid);
    }

    public void cancel(long userId, long shareId) {
        Share share = requireOwned(userId, shareId);
        share.setStatus(1);
        shareMapper.updateById(share);
    }

    /** 删除一条已失效(已取消/已过期)的分享记录;生效中的需先取消。 */
    public void removeRecord(long userId, long shareId) {
        Share share = requireOwned(userId, shareId);
        if (effectiveStatus(share) == 0) {
            throw new ApiException("分享仍在生效中,请先取消分享");
        }
        shareMapper.deleteById(shareId);
    }

    /** 清理当前用户全部已失效分享,返回清理条数。 */
    public int purgeInvalid(long userId) {
        List<Long> ids = userShares(userId).stream()
                .filter(s -> effectiveStatus(s) != 0)
                .map(Share::getId)
                .toList();
        if (ids.isEmpty()) {
            return 0;
        }
        shareMapper.delete(new LambdaQueryWrapper<Share>().in(Share::getId, ids));
        return ids.size();
    }

    private List<Share> userShares(long userId) {
        return shareMapper.selectList(new LambdaQueryWrapper<Share>().eq(Share::getUserId, userId));
    }

    private Share requireOwned(long userId, long shareId) {
        Share share = shareMapper.selectById(shareId);
        if (share == null || share.getUserId() != userId) {
            throw new ApiException(404, "分享不存在");
        }
        return share;
    }

    private Map<String, Object> toItem(Share share) {
        FileInfo file = fileInfoMapper.selectById(share.getFileId());
        Map<String, Object> item = new HashMap<>();
        item.put("id", share.getId());
        item.put("token", share.getToken());
        item.put("fileId", share.getFileId());
        item.put("fileName", file == null ? "(已删除)" : file.getName());
        item.put("fileExists", file != null);
        item.put("isFolder", file != null && Boolean.TRUE.equals(file.getIsFolder()));
        item.put("size", file == null ? 0 : file.getSize());
        item.put("extractCode", share.getExtractCode());
        item.put("expireAt", share.getExpireAt());
        item.put("status", effectiveStatus(share));
        item.put("viewCount", share.getViewCount());
        item.put("downloadCount", share.getDownloadCount());
        item.put("createdAt", share.getCreatedAt());
        return item;
    }

    // ---------- 公开访问 ----------

    public Share requireActiveShare(String token) {
        Share share = shareMapper.selectOne(new LambdaQueryWrapper<Share>().eq(Share::getToken, token));
        if (share == null) {
            throw new ApiException(404, "分享不存在或已被取消");
        }
        if (share.getStatus() != 0) {
            throw new ApiException(410, "分享已被取消");
        }
        if (share.getExpireAt() != null && share.getExpireAt().isBefore(LocalDateTime.now())) {
            throw new ApiException(410, "分享已过期");
        }
        return share;
    }

    public Map<String, Object> shareInfo(String token) {
        Share share = requireActiveShare(token);
        FileInfo file = requireSharedFile(share);
        share.setViewCount(share.getViewCount() + 1);
        shareMapper.updateById(share);
        Map<String, Object> info = new HashMap<>();
        info.put("name", file.getName());
        info.put("isFolder", file.getIsFolder());
        info.put("size", file.getSize());
        info.put("category", file.getCategory());
        info.put("needCode", share.getExtractCode() != null);
        return info;
    }

    /** 校验提取码,签发短时效访问令牌;文件夹则同时返回子项列表。 */
    public Map<String, Object> verify(String token, String code) {
        Share share = requireActiveShare(token);
        if (share.getExtractCode() != null) {
            if (code == null || !share.getExtractCode().equals(code.trim().toLowerCase())) {
                throw new ApiException("提取码错误");
            }
        }
        FileInfo file = requireSharedFile(share);
        Map<String, Object> result = new HashMap<>();
        result.put("st", jwtService.createShareToken(share.getId(), share.getUserId()));
        result.put("needCode", share.getExtractCode() != null);
        result.put("name", file.getName());
        result.put("isFolder", file.getIsFolder());
        result.put("size", file.getSize());
        result.put("category", file.getCategory());
        if (Boolean.TRUE.equals(file.getIsFolder())) {
            List<FileInfo> children = fileInfoMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                    .eq(FileInfo::getParentId, file.getId())
                    .eq(FileInfo::getUserId, share.getUserId())
                    .eq(FileInfo::getStatus, FileService.STATUS_NORMAL)
                    .orderByDesc(FileInfo::getIsFolder)
                    .orderByAsc(FileInfo::getName));
            result.put("items", children.stream().map(f -> FileItem.from(f, null)).toList());
        } else {
            result.put("items", List.of());
        }
        return result;
    }

    /** 公开流式访问需要文件属主的 DEK。 */
    public SecretKey ownerDek(Share share) {
        User owner = userMapper.selectById(share.getUserId());
        if (owner == null || owner.getDekWrapped() == null) {
            throw new ApiException(410, "分享内容不可访问(所有者数据已销毁)");
        }
        return dekResolver.resolve(share.getUserId());
    }

    /** 列出分享范围内某个文件夹的直接子项(文件夹分享浏览用)。 */
    public List<FileItem> sharedChildren(Share share, Long folderId) {
        FileInfo folder = resolveSharedFile(share, folderId);
        if (!Boolean.TRUE.equals(folder.getIsFolder())) {
            throw new ApiException("该分享不是文件夹");
        }
        List<FileInfo> children = fileInfoMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getParentId, folder.getId())
                .eq(FileInfo::getUserId, share.getUserId())
                .eq(FileInfo::getStatus, FileService.STATUS_NORMAL)
                .orderByDesc(FileInfo::getIsFolder)
                .orderByAsc(FileInfo::getName));
        return children.stream().map(f -> FileItem.from(f, null)).toList();
    }

    /** 收集分享范围内要打包的文件(文件夹分享默认整包;ids 必须都在分享范围内)。 */
    public List<FileService.ZipEntry> collectShareZipEntries(Share share, List<Long> ids) {
        FileInfo root = requireSharedFile(share);
        List<FileService.ZipEntry> entries = new ArrayList<>();
        Set<String> usedNames = new HashSet<>();
        if (ids != null && !ids.isEmpty()) {
            for (Long id : ids) {
                FileInfo f = resolveSharedFile(share, id);
                if (Boolean.TRUE.equals(f.getIsFolder())) {
                    String prefix = relativePathWithin(share, root, f);
                    collectShareFolder(share, f, prefix, entries, usedNames, root);
                } else {
                    addShareEntry(entries, usedNames, relativePathWithin(share, root, f), f);
                }
            }
            return entries;
        }
        if (!Boolean.TRUE.equals(root.getIsFolder())) {
            addShareEntry(entries, usedNames, root.getName(), root);
            return entries;
        }
        collectShareFolder(share, root, root.getName(), entries, usedNames, root);
        return entries;
    }

    private void collectShareFolder(Share share, FileInfo folder, String prefix,
                                    List<FileService.ZipEntry> entries, Set<String> usedNames, FileInfo root) {
        List<FileInfo> children = fileInfoMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getUserId, share.getUserId())
                .eq(FileInfo::getParentId, folder.getId())
                .eq(FileInfo::getStatus, FileService.STATUS_NORMAL)
                .orderByDesc(FileInfo::getIsFolder)
                .orderByAsc(FileInfo::getName));
        for (FileInfo child : children) {
            String path = prefix + "/" + child.getName();
            if (Boolean.TRUE.equals(child.getIsFolder())) {
                collectShareFolder(share, child, path, entries, usedNames, root);
            } else {
                addShareEntry(entries, usedNames, path, child);
            }
        }
    }

    /** 分享根目录内的相对路径(如 电影/片段01.mp4)。 */
    private String relativePathWithin(Share share, FileInfo root, FileInfo f) {
        if (f.getId().equals(root.getId())) {
            return f.getName();
        }
        java.util.Deque<String> names = new java.util.ArrayDeque<>();
        Long cur = f.getParentId();
        int depth = 0;
        while (cur != null && depth++ < 100) {
            if (cur.equals(root.getId())) {
                break;
            }
            FileInfo parent = fileInfoMapper.selectById(cur);
            if (parent == null) {
                throw new ApiException(403, "该文件不在分享范围内");
            }
            names.push(parent.getName());
            cur = parent.getParentId();
        }
        if (cur == null) {
            throw new ApiException(403, "该文件不在分享范围内");
        }
        String prefix = String.join("/", names);
        return prefix.isEmpty() ? f.getName() : prefix + "/" + f.getName();
    }

    private void addShareEntry(List<FileService.ZipEntry> entries, Set<String> usedNames, String path, FileInfo file) {
        String unique = path;
        int i = 1;
        while (!usedNames.add(unique)) {
            int dot = path.lastIndexOf('.');
            unique = dot > 0 && dot > path.lastIndexOf('/')
                    ? path.substring(0, dot) + " (" + i + ")" + path.substring(dot)
                    : path + " (" + i + ")";
            i++;
        }
        entries.add(new FileService.ZipEntry(unique, file));
    }

    public void addDownloadCount(Share share) {
        share.setDownloadCount(share.getDownloadCount() + 1);
        shareMapper.updateById(share);
    }

    public FileInfo requireSharedFile(Share share) {
        FileInfo file = fileInfoMapper.selectById(share.getFileId());
        if (file == null) {
            throw new ApiException(410, "分享的文件已被删除");
        }
        return file;
    }

    /**
     * 解析公开访问的目标文件:默认为分享根文件;指定 id 时必须是根文件的子孙后代。
     */
    public FileInfo resolveSharedFile(Share share, Long fileId) {
        FileInfo root = requireSharedFile(share);
        if (fileId == null || fileId.equals(root.getId())) {
            return root;
        }
        FileInfo f = fileInfoMapper.selectById(fileId);
        if (f == null || f.getUserId() == null || !f.getUserId().equals(share.getUserId())
                || f.getStatus() != FileService.STATUS_NORMAL) {
            throw new ApiException(404, "文件不存在");
        }
        Long cur = f.getParentId();
        int depth = 0;
        while (cur != null && depth++ < 100) {
            if (cur.equals(root.getId())) {
                return f;
            }
            FileInfo parent = fileInfoMapper.selectById(cur);
            cur = parent == null ? null : parent.getParentId();
        }
        throw new ApiException(403, "该文件不在分享范围内");
    }

    private int effectiveStatus(Share share) {
        if (share.getStatus() != 0) {
            return 1; // 已取消
        }
        if (share.getExpireAt() != null && share.getExpireAt().isBefore(LocalDateTime.now())) {
            return 2; // 已过期
        }
        return 0;
    }

    private String newToken() {
        byte[] bytes = new byte[20];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
