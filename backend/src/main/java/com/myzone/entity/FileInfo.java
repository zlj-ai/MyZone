package com.myzone.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("file_info")
public class FileInfo {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** NULL 表示位于用户根目录 */
    private Long parentId;

    private String name;

    private Boolean isFolder;

    private Long size;

    private String mime;

    /** IMAGE / VIDEO / AUDIO / DOCUMENT / OTHER / FOLDER */
    private String category;

    /** MinIO 对象键(仅文件) */
    private String storageKey;

    /** 文件加密随机数(base64, 12B) */
    private String nonce;

    /** 明文 SHA-256(后台异步计算) */
    private String sha256;

    /** 缩略图对象键 */
    private String thumbKey;

    /** 缩略图明文大小 */
    private Long thumbSize;

    /** 浏览器可直播(ffprobe 探测):true 可播,false 需转码,null 未探测 */
    private Boolean playable;

    /** 转码:NULL/0 无,1 排队,2 进行中,3 完成,4 失败 */
    private Integer transcodeStatus;

    /** 转码进度 0-100 */
    private Integer transcodeProgress;

    /** 转码版对象键 */
    private String transcodeKey;

    /** 转码版随机数 */
    private String transcodeNonce;

    /** 转码版明文大小 */
    private Long transcodeSize;

    /** 0 正常 1 回收站 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    private LocalDateTime deletedAt;
}
