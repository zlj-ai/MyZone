package com.myzone.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.myzone.common.ApiException;
import com.myzone.common.PageResult;
import com.myzone.config.AppProperties;
import com.myzone.dto.FileItem;
import com.myzone.dto.MkdirRequest;
import com.myzone.dto.RenameRequest;
import com.myzone.entity.FileInfo;
import com.myzone.mapper.FileInfoMapper;
import com.myzone.mapper.UserMapper;
import com.myzone.storage.StorageClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 文件与文件夹管理:树形浏览、搜索、重命名、移动、回收站、批量打包。
 */
@Service
@RequiredArgsConstructor
public class FileService {

    public static final int STATUS_NORMAL = 0;
    public static final int STATUS_TRASH = 1;

    private final FileInfoMapper fileMapper;
    private final UserMapper userMapper;
    private final StorageClient storage;
    private final AppProperties properties;
    private final DekResolver dekResolver;

    // ---------- 查询 ----------

    public PageResult<FileItem> list(long userId, Long parentId, String category, String keyword,
                                     long page, long size, String sortBy, String sortOrder,
                                     Long minSize, Long maxSize, Integer recentDays) {
        LambdaQueryWrapper<FileInfo> qw = new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getUserId, userId)
                .eq(FileInfo::getStatus, STATUS_NORMAL);
        if (minSize != null) {
            qw.gt(FileInfo::getSize, minSize);
        }
        if (maxSize != null) {
            qw.lt(FileInfo::getSize, maxSize);
        }
        if (recentDays != null && recentDays > 0) {
            qw.ge(FileInfo::getCreatedAt, LocalDateTime.now().minusDays(recentDays));
        }
        boolean searching = StringUtils.hasText(keyword);
        if (searching) {
            qw.like(FileInfo::getName, keyword.trim());
        } else {
            if (parentId == null) {
                qw.isNull(FileInfo::getParentId);
            } else {
                qw.eq(FileInfo::getParentId, parentId);
            }
            if (StringUtils.hasText(category) && !"ALL".equalsIgnoreCase(category)) {
                qw.eq(FileInfo::getCategory, category.toUpperCase());
            }
        }
        boolean asc = !"desc".equalsIgnoreCase(sortOrder);
        qw.orderByDesc(FileInfo::getIsFolder)
                .orderBy(true, asc, "size".equals(sortBy) ? FileInfo::getSize
                        : "createdAt".equals(sortBy) ? FileInfo::getCreatedAt : FileInfo::getName);
        Page<FileInfo> result = fileMapper.selectPage(new Page<>(page, size), qw);

        Map<Long, FileInfo> folders = searching ? folderMap(userId, false) : Map.of();
        List<FileItem> items = result.getRecords().stream()
                .map(f -> FileItem.from(f, searching ? pathOf(f, folders) : null))
                .toList();
        return new PageResult<>(items, result.getTotal());
    }

    public List<Map<String, Object>> breadcrumbs(long userId, Long id) {
        List<Map<String, Object>> path = new ArrayList<>();
        Map<String, Object> root = new HashMap<>();
        root.put("id", null);
        root.put("name", "全部文件");
        path.add(root);
        if (id == null) {
            return path;
        }
        Map<Long, FileInfo> folders = folderMap(userId, false);
        Deque<FileInfo> chain = new ArrayDeque<>();
        Long cur = id;
        int depth = 0;
        while (cur != null && folders.containsKey(cur) && depth++ < 50) {
            FileInfo folder = folders.get(cur);
            chain.push(folder);
            cur = folder.getParentId();
        }
        for (FileInfo folder : chain) {
            path.add(Map.of("id", folder.getId(), "name", folder.getName()));
        }
        return path;
    }

    /** 文件夹树(移动对话框用)。 */
    public List<Map<String, Object>> folderTree(long userId) {
        Map<Long, FileInfo> folders = folderMap(userId, false);
        List<Map<String, Object>> roots = new ArrayList<>();
        Map<Long, Map<String, Object>> nodeById = new HashMap<>();
        for (FileInfo f : folders.values()) {
            List<Map<String, Object>> children = new ArrayList<>();
            Map<String, Object> node = new HashMap<>();
            node.put("id", f.getId());
            node.put("name", f.getName());
            node.put("children", children);
            nodeById.put(f.getId(), node);
        }
        for (FileInfo f : folders.values()) {
            Map<String, Object> node = nodeById.get(f.getId());
            Map<String, Object> parent = f.getParentId() == null ? null : nodeById.get(f.getParentId());
            if (parent != null && parent != node) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> children = (List<Map<String, Object>>) parent.get("children");
                children.add(node);
            } else {
                roots.add(node);
            }
        }
        return roots;
    }

    // ---------- 写操作 ----------

    public FileItem mkdir(long userId, MkdirRequest req) {
        String name = sanitizeName(req.name());
        if (req.parentId() != null) {
            FileInfo parent = getOwned(userId, req.parentId());
            if (!Boolean.TRUE.equals(parent.getIsFolder())) {
                throw new ApiException("目标位置不是文件夹");
            }
        }
        if (!isNameAvailable(userId, req.parentId(), name, null)) {
            throw new ApiException("同名文件或文件夹已存在");
        }
        FileInfo folder = new FileInfo();
        folder.setUserId(userId);
        folder.setParentId(req.parentId());
        folder.setName(name);
        folder.setIsFolder(true);
        folder.setSize(0L);
        folder.setCategory("FOLDER");
        folder.setStatus(STATUS_NORMAL);
        folder.setCreatedAt(LocalDateTime.now());
        folder.setUpdatedAt(LocalDateTime.now());
        fileMapper.insert(folder);
        return FileItem.from(folder, null);
    }

    public FileItem rename(long userId, long id, RenameRequest req) {
        FileInfo f = getOwned(userId, id);
        String name = sanitizeName(req.name());
        if (!name.equals(f.getName()) && !isNameAvailable(userId, f.getParentId(), name, id)) {
            throw new ApiException("同名文件或文件夹已存在");
        }
        f.setName(name);
        f.setUpdatedAt(LocalDateTime.now());
        fileMapper.updateById(f);
        return FileItem.from(f, null);
    }

    public void move(long userId, List<Long> ids, Long targetParentId) {
        if (targetParentId != null) {
            FileInfo target = getOwned(userId, targetParentId);
            if (!Boolean.TRUE.equals(target.getIsFolder())) {
                throw new ApiException("目标位置不是文件夹");
            }
        }
        Set<Long> idSet = new HashSet<>(ids);
        Map<Long, FileInfo> folders = folderMap(userId, false);
        for (Long id : idSet) {
            FileInfo f = getOwned(userId, id);
            if (id.equals(targetParentId)) {
                throw new ApiException("不能把「" + f.getName() + "」移动到自身");
            }
            if (Boolean.TRUE.equals(f.getIsFolder()) && targetParentId != null
                    && isDescendant(targetParentId, id, folders)) {
                throw new ApiException("不能把文件夹移动到其子文件夹内");
            }
            if (!isNameAvailable(userId, targetParentId, f.getName(), id)) {
                throw new ApiException("「" + f.getName() + "」在目标文件夹已存在同名项");
            }
        }
        LocalDateTime now = LocalDateTime.now();
        for (Long id : idSet) {
            // updateById 会忽略 null 字段:移到根目录(parent_id = NULL)必须显式写入
            fileMapper.update(null, new LambdaUpdateWrapper<FileInfo>()
                    .eq(FileInfo::getId, id)
                    .set(FileInfo::getParentId, targetParentId)
                    .set(FileInfo::getUpdatedAt, now));
        }
    }

    /** 文本文件在线编辑保存:生成新文件随机数(防 GCM Nonce 复用)整体重加密写回。 */
    public FileItem updateTextContent(long userId, long id, String content) {
        FileInfo f = getOwned(userId, id);
        if (Boolean.TRUE.equals(f.getIsFolder())) {
            throw new ApiException("文件夹不支持在线编辑");
        }
        if (f.getStatus() != STATUS_NORMAL) {
            throw new ApiException("回收站中的文件不支持在线编辑");
        }
        String mime = f.getMime() == null ? "" : f.getMime().toLowerCase();
        boolean textLike = mime.startsWith("text/")
                || mime.equals("application/json") || mime.equals("application/xml");
        if (!textLike) {
            throw new ApiException("仅文本类文件支持在线编辑");
        }
        if (f.getSize() != null && f.getSize() > MAX_EDIT_BYTES) {
            throw new ApiException("文件超过 2MB,请下载后编辑");
        }
        byte[] plain = content.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (plain.length > MAX_EDIT_BYTES) {
            throw new ApiException("编辑后的内容超过 2MB");
        }
        if (f.getStorageKey() == null) {
            throw new ApiException("文件数据缺失");
        }

        javax.crypto.SecretKey dek = dekResolver.resolve(userId);
        byte[] nonce = com.myzone.crypto.GcmCipher.randomBytes(com.myzone.crypto.ChunkCrypto.NONCE_LENGTH);
        byte[] header = com.myzone.crypto.EncryptedStreams.buildHeader(nonce);
        byte[] ct = plain.length == 0 ? new byte[0]
                : com.myzone.crypto.EncryptedStreams.encryptChunk(dek, nonce, 0, plain, 0, plain.length);
        byte[] blob = new byte[header.length + ct.length];
        System.arraycopy(header, 0, blob, 0, header.length);
        System.arraycopy(ct, 0, blob, header.length, ct.length);
        java.util.Arrays.fill(plain, (byte) 0);

        storage.put(properties.getMinio().getBucketFiles(), f.getStorageKey(),
                new java.io.ByteArrayInputStream(blob), blob.length);

        long oldSize = f.getSize() == null ? 0 : f.getSize();
        String sha256 = com.myzone.crypto.KeyHierarchyService.toHex(
                com.myzone.crypto.KeyHierarchyService.sha256().digest(content.getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        f.setNonce(java.util.Base64.getEncoder().encodeToString(nonce));
        f.setSize((long) plain.length);
        f.setSha256(sha256);
        f.setUpdatedAt(LocalDateTime.now());
        // 旧缩略图不再匹配新内容,清除
        boolean thumbCleared = false;
        if (f.getThumbKey() != null) {
            storage.deleteBatch(properties.getMinio().getBucketThumbs(), java.util.List.of(f.getThumbKey()));
            f.setThumbKey(null);
            f.setThumbSize(null);
            thumbCleared = true;
        }
        fileMapper.updateById(f);
        if (thumbCleared) {
            // 同上:置 NULL 需显式写入,否则库里仍指向已删除的缩略图对象
            fileMapper.update(null, new LambdaUpdateWrapper<FileInfo>()
                    .eq(FileInfo::getId, id)
                    .set(FileInfo::getThumbKey, null)
                    .set(FileInfo::getThumbSize, null));
        }
        userMapper.addUsedBytes(userId, plain.length - oldSize);
        return FileItem.from(f, null);
    }

    private static final long MAX_EDIT_BYTES = 2L * 1024 * 1024;

    // ---------- 回收站 ----------

    public PageResult<FileItem> trashList(long userId, long page, long size) {
        Page<FileInfo> result = fileMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<FileInfo>()
                        .eq(FileInfo::getUserId, userId)
                        .eq(FileInfo::getStatus, STATUS_TRASH)
                        .orderByDesc(FileInfo::getDeletedAt));
        Map<Long, FileInfo> folders = folderMap(userId, true);
        List<FileItem> items = result.getRecords().stream()
                .map(f -> FileItem.from(f, pathOf(f, folders)))
                .toList();
        return new PageResult<>(items, result.getTotal());
    }

    public void toTrash(long userId, List<Long> ids) {
        LocalDateTime now = LocalDateTime.now();
        for (Long id : ids) {
            FileInfo f = getOwned(userId, id);
            f.setStatus(STATUS_TRASH);
            f.setDeletedAt(now);
            f.setUpdatedAt(now);
            fileMapper.updateById(f);
            if (Boolean.TRUE.equals(f.getIsFolder())) {
                markSubtreeStatus(userId, f.getId(), STATUS_TRASH, now);
            }
        }
    }

    public void restore(long userId, long id) {
        FileInfo f = getOwned(userId, id);
        if (f.getStatus() != STATUS_TRASH) {
            throw new ApiException("该项不在回收站中");
        }
        // 父目录链已被删除时恢复到根目录
        Long parentId = f.getParentId();
        if (parentId != null) {
            FileInfo parent = fileMapper.selectById(parentId);
            if (parent == null || parent.getStatus() != STATUS_NORMAL) {
                parentId = null;
            }
        }
        LocalDateTime now = LocalDateTime.now();
        f.setStatus(STATUS_NORMAL);
        f.setUpdatedAt(now);
        fileMapper.updateById(f);
        // parent_id / deleted_at 可能需要写成 NULL(回到根目录、清除删除时间),显式写入
        fileMapper.update(null, new LambdaUpdateWrapper<FileInfo>()
                .eq(FileInfo::getId, id)
                .set(FileInfo::getParentId, parentId)
                .set(FileInfo::getDeletedAt, null));
        if (Boolean.TRUE.equals(f.getIsFolder())) {
            markSubtreeStatus(userId, f.getId(), STATUS_NORMAL, now);
        }
    }

    /** 彻底删除(含 MinIO 对象与缩略图),返回释放的字节数。 */
    public long purge(long userId, long id) {
        FileInfo f = getOwned(userId, id);
        List<FileInfo> subtree = new ArrayList<>();
        subtree.add(f);
        if (Boolean.TRUE.equals(f.getIsFolder())) {
            subtree.addAll(collectDescendants(userId, f.getId(), STATUS_TRASH));
        }
        return purgeList(userId, subtree);
    }

    public long emptyTrash(long userId) {
        List<FileInfo> all = fileMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getUserId, userId)
                .eq(FileInfo::getStatus, STATUS_TRASH));
        Set<Long> deletedIds = new HashSet<>();
        for (FileInfo f : all) {
            deletedIds.add(f.getId());
        }
        long freed = 0;
        for (FileInfo f : all) {
            // 只从“顶层已删除项”开始清理,避免重复处理
            if (f.getParentId() == null || !deletedIds.contains(f.getParentId())) {
                List<FileInfo> subtree = new ArrayList<>();
                subtree.add(f);
                if (Boolean.TRUE.equals(f.getIsFolder())) {
                    subtree.addAll(collectDescendants(userId, f.getId(), STATUS_TRASH));
                }
                freed += purgeList(userId, subtree);
            }
        }
        return freed;
    }

    /** 重复文件检测:按 SHA-256 分组,返回含 2 个以上文件且非空的组(按大小降序)。 */
    public List<Map<String, Object>> findDuplicates(long userId) {
        List<FileInfo> files = fileMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getUserId, userId)
                .eq(FileInfo::getStatus, STATUS_NORMAL)
                .eq(FileInfo::getIsFolder, false)
                .isNotNull(FileInfo::getSha256)
                .gt(FileInfo::getSize, 0));
        Map<Long, FileInfo> folders = folderMap(userId, false);
        Map<String, List<FileInfo>> groups = new HashMap<>();
        for (FileInfo f : files) {
            groups.computeIfAbsent(f.getSha256(), k -> new ArrayList<>()).add(f);
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (List<FileInfo> group : groups.values()) {
            if (group.size() < 2) {
                continue;
            }
            Map<String, Object> g = new HashMap<>();
            g.put("sha256", group.get(0).getSha256());
            g.put("size", group.get(0).getSize());
            g.put("items", group.stream().map(f -> FileItem.from(f, pathOf(f, folders))).toList());
            result.add(g);
        }
        result.sort((a, b) -> Long.compare((Long) b.get("size"), (Long) a.get("size")));
        return result;
    }

    /** 清理超过保留期的回收站项(跨全部用户),返回清理的顶层项数量。 */
    public int purgeExpiredTrash(int days) {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(days);
        List<FileInfo> expired = fileMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getStatus, STATUS_TRASH)
                .lt(FileInfo::getDeletedAt, cutoff));
        if (expired.isEmpty()) {
            return 0;
        }
        Set<Long> deletedIds = new HashSet<>();
        for (FileInfo f : expired) {
            deletedIds.add(f.getId());
        }
        int count = 0;
        for (FileInfo f : expired) {
            if (f.getParentId() != null && deletedIds.contains(f.getParentId())) {
                continue; // 由顶层项统一清理
            }
            List<FileInfo> subtree = new ArrayList<>();
            subtree.add(f);
            if (Boolean.TRUE.equals(f.getIsFolder())) {
                subtree.addAll(collectDescendants(f.getUserId(), f.getId(), STATUS_TRASH));
            }
            purgeList(f.getUserId(), subtree);
            count++;
        }
        return count;
    }

    // ---------- 打包下载 ----------

    public record ZipEntry(String zipPath, FileInfo file) {
    }

    public List<ZipEntry> collectZipEntries(long userId, List<Long> ids) {
        List<ZipEntry> entries = new ArrayList<>();
        Set<String> usedNames = new HashSet<>();
        for (Long id : ids) {
            FileInfo f = getOwned(userId, id);
            if (Boolean.TRUE.equals(f.getIsFolder())) {
                addFolderEntries(userId, f, f.getName(), entries, usedNames);
            } else {
                addFileEntry(entries, usedNames, f.getName(), f);
            }
        }
        return entries;
    }

    private void addFolderEntries(long userId, FileInfo folder, String prefix,
                                  List<ZipEntry> entries, Set<String> usedNames) {
        List<FileInfo> children = fileMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getUserId, userId)
                .eq(FileInfo::getParentId, folder.getId())
                .eq(FileInfo::getStatus, STATUS_NORMAL));
        for (FileInfo child : children) {
            String path = prefix + "/" + child.getName();
            if (Boolean.TRUE.equals(child.getIsFolder())) {
                addFolderEntries(userId, child, path, entries, usedNames);
            } else {
                addFileEntry(entries, usedNames, path, child);
            }
        }
    }

    private void addFileEntry(List<ZipEntry> entries, Set<String> usedNames, String path, FileInfo file) {
        String unique = path;
        int i = 1;
        while (!usedNames.add(unique)) {
            int dot = path.lastIndexOf('.');
            unique = dot > 0 && dot > path.lastIndexOf('/')
                    ? path.substring(0, dot) + " (" + i + ")" + path.substring(dot)
                    : path + " (" + i + ")";
            i++;
        }
        entries.add(new ZipEntry(unique, file));
    }

    // ---------- 内部工具 ----------

    /** 删除一批密文对象与缩略图对象,并删除元数据行,返回释放字节数。 */
    public long purgeList(long userId, List<FileInfo> subtree) {
        List<String> fileKeys = new ArrayList<>();
        List<String> thumbKeys = new ArrayList<>();
        List<Long> rowIds = new ArrayList<>();
        long freed = 0;
        for (FileInfo f : subtree) {
            rowIds.add(f.getId());
            if (Boolean.TRUE.equals(f.getIsFolder())) {
                continue;
            }
            if (f.getStorageKey() != null) {
                fileKeys.add(f.getStorageKey());
            }
            if (f.getTranscodeKey() != null) {
                fileKeys.add(f.getTranscodeKey());
            }
            if (f.getThumbKey() != null) {
                thumbKeys.add(f.getThumbKey());
            }
            freed += f.getSize() == null ? 0 : f.getSize();
        }
        storage.deleteBatch(properties.getMinio().getBucketFiles(), fileKeys);
        storage.deleteBatch(properties.getMinio().getBucketThumbs(), thumbKeys);
        rowIds.forEach(fileMapper::deleteById);
        if (freed > 0) {
            userMapper.addUsedBytes(userId, -freed);
        }
        return freed;
    }

    private void markSubtreeStatus(long userId, Long folderId, int status, LocalDateTime time) {
        List<Long> level = List.of(folderId);
        while (!level.isEmpty()) {
            List<FileInfo> children = fileMapper.selectList(new LambdaQueryWrapper<FileInfo>()
                    .eq(FileInfo::getUserId, userId)
                    .in(FileInfo::getParentId, level));
            if (children.isEmpty()) {
                break;
            }
            for (FileInfo child : children) {
                child.setStatus(status);
                child.setUpdatedAt(time);
                child.setDeletedAt(status == STATUS_TRASH ? time : null);
                fileMapper.updateById(child);
            }
            level = children.stream().filter(c -> Boolean.TRUE.equals(c.getIsFolder()))
                    .map(FileInfo::getId).toList();
        }
    }

    /** 收集某文件夹的全部后代(可按状态过滤)。 */
    public List<FileInfo> collectDescendants(long userId, Long folderId, Integer statusFilter) {
        List<FileInfo> all = new ArrayList<>();
        List<Long> level = List.of(folderId);
        while (!level.isEmpty()) {
            LambdaQueryWrapper<FileInfo> qw = new LambdaQueryWrapper<FileInfo>()
                    .eq(FileInfo::getUserId, userId)
                    .in(FileInfo::getParentId, level);
            if (statusFilter != null) {
                qw.eq(FileInfo::getStatus, statusFilter);
            }
            List<FileInfo> children = fileMapper.selectList(qw);
            if (children.isEmpty()) {
                break;
            }
            all.addAll(children);
            level = children.stream().filter(c -> Boolean.TRUE.equals(c.getIsFolder()))
                    .map(FileInfo::getId).toList();
        }
        return all;
    }

    public FileInfo getOwned(long userId, long id) {
        FileInfo f = fileMapper.selectById(id);
        if (f == null || f.getUserId() == null || f.getUserId() != userId) {
            throw new ApiException(404, "文件不存在或无权访问");
        }
        return f;
    }

    private boolean isNameAvailable(long userId, Long parentId, String name, Long excludeId) {
        LambdaQueryWrapper<FileInfo> qw = new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getUserId, userId)
                .eq(FileInfo::getName, name)
                .eq(FileInfo::getStatus, STATUS_NORMAL);
        if (parentId == null) {
            qw.isNull(FileInfo::getParentId);
        } else {
            qw.eq(FileInfo::getParentId, parentId);
        }
        if (excludeId != null) {
            qw.ne(FileInfo::getId, excludeId);
        }
        return fileMapper.selectCount(qw) == 0;
    }

    private Map<Long, FileInfo> folderMap(long userId, boolean includeDeleted) {
        LambdaQueryWrapper<FileInfo> qw = new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getUserId, userId)
                .eq(FileInfo::getIsFolder, true);
        if (!includeDeleted) {
            qw.eq(FileInfo::getStatus, STATUS_NORMAL);
        }
        Map<Long, FileInfo> map = new HashMap<>();
        fileMapper.selectList(qw).forEach(f -> map.put(f.getId(), f));
        return map;
    }

    private String pathOf(FileInfo f, Map<Long, FileInfo> folders) {
        Deque<String> names = new ArrayDeque<>();
        Long cur = f.getParentId();
        int depth = 0;
        while (cur != null && folders.containsKey(cur) && depth++ < 50) {
            FileInfo folder = folders.get(cur);
            names.push(folder.getName());
            cur = folder.getParentId();
        }
        String prefix = String.join("/", names);
        return prefix.isEmpty() ? "/" + f.getName() : "/" + prefix + "/" + f.getName();
    }

    /** 上传完成时自动重命名,避免覆盖。 */
    public String autoRenameName(long userId, Long parentId, String baseName) {
        String name = baseName;
        int i = 1;
        while (!isNameAvailable(userId, parentId, name, null)) {
            int dot = baseName.lastIndexOf('.');
            name = dot > 0
                    ? baseName.substring(0, dot) + " (" + i + ")" + baseName.substring(dot)
                    : baseName + " (" + i + ")";
            i++;
        }
        return name;
    }

    public static String sanitizeName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty()) {
            throw new ApiException("名称不能为空");
        }
        name = name.replaceAll("[\\r\\n\\t/\\\\]", "_");
        if (".".equals(name) || "..".equals(name) || name.length() > 255) {
            throw new ApiException("名称不合法");
        }
        return name;
    }

    private boolean isDescendant(Long candidateChildId, Long ancestorId, Map<Long, FileInfo> folders) {
        Long cur = candidateChildId;
        int depth = 0;
        while (cur != null && folders.containsKey(cur) && depth++ < 100) {
            if (cur.equals(ancestorId)) {
                return true;
            }
            cur = folders.get(cur).getParentId();
        }
        return false;
    }
}
