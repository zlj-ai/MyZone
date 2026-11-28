package com.myzone.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("upload_task")
public class UploadTask {

    @TableId(type = IdType.INPUT)
    private String id;

    private Long userId;

    private String name;

    private Long parentId;

    private Long totalSize;

    private Long chunkSize;

    private Integer totalChunks;

    /** 已上传分片序号 CSV */
    private String uploaded;

    private String objectKey;

    private String nonce;

    /** 0 上传中 1 已完成 2 已取消 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
