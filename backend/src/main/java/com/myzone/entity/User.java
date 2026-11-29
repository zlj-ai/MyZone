package com.myzone.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("`user`")
public class User {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    private String passwordHash;

    /** ADMIN / USER */
    private String role;

    private Long quotaBytes;

    private Long usedBytes;

    /** 被根密钥包裹的 DEK(base64) */
    private String dekWrapped;

    /** 1 启用 0 禁用 */
    private Integer status;

    /** 令牌版本号:改密/登出/禁用时递增,使旧 JWT 全部失效 */
    private Integer tokenVersion;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
