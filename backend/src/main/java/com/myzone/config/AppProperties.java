package com.myzone.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * MyZone 应用配置(全部支持环境变量覆盖)。
 */
@Data
@ConfigurationProperties(prefix = "myzone")
public class AppProperties {

    private Jwt jwt = new Jwt();
    private String dataDir = "./data";
    /** 回收站保留天数,超过自动彻底清理;0 = 关闭 */
    private int trashRetentionDays = 30;
    private Upload upload = new Upload();
    private Minio minio = new Minio();
    private Thumbnail thumbnail = new Thumbnail();
    private String ffmpegPath = "ffmpeg";
    private InitAdmin initAdmin = new InitAdmin();

    @Data
    public static class Jwt {
        private String secret;
        private int expireDays = 7;
        private int shareTokenHours = 4;
    }

    @Data
    public static class Upload {
        private long chunkSize = 8 * 1024 * 1024;
        /** 未完成的上传任务超过多少小时无进展后自动清理(分片与任务记录);0 = 关闭 */
        private int staleHours = 24;
    }

    @Data
    public static class Minio {
        private String endpoint;
        private String accessKey;
        private String secretKey;
        private String bucketFiles = "myzone-files";
        private String bucketParts = "myzone-parts";
        private String bucketThumbs = "myzone-thumbs";
    }

    @Data
    public static class Thumbnail {
        private int width = 320;
        private int height = 320;
        private long maxSourceSizeMb = 100;
    }

    @Data
    public static class InitAdmin {
        private String username = "admin";
        private String password = "admin123";
    }
}
