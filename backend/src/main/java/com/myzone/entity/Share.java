package com.myzone.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("share")
public class Share {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long fileId;

    private String token;

    private String extractCode;

    private LocalDateTime expireAt;

    /** 0 有效 1 已取消 */
    private Integer status;

    private Integer viewCount;

    private Integer downloadCount;

    private LocalDateTime createdAt;
}
