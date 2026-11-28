package com.myzone.storage;

import com.myzone.common.ApiException;
import com.myzone.config.AppProperties;
import io.minio.BucketExistsArgs;
import io.minio.ComposeObjectArgs;
import io.minio.ComposeSource;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.RemoveObjectsArgs;
import io.minio.Result;
import io.minio.errors.ErrorResponseException;
import io.minio.messages.DeleteError;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 基于 MinIO(S3 兼容)的对象存储实现。
 */
@Slf4j
@Component
public class MinioStorageClient implements StorageClient {

    private final AppProperties properties;
    private final MinioClient client;

    public MinioStorageClient(AppProperties properties) {
        this.properties = properties;
        this.client = MinioClient.builder()
                .endpoint(properties.getMinio().getEndpoint())
                .credentials(properties.getMinio().getAccessKey(), properties.getMinio().getSecretKey())
                .build();
    }

    @PostConstruct
    void initBuckets() {
        ensureBucket(properties.getMinio().getBucketFiles());
        ensureBucket(properties.getMinio().getBucketParts());
        ensureBucket(properties.getMinio().getBucketThumbs());
    }

    @Override
    public void ensureBucket(String bucket) {
        try {
            boolean exists = client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
            if (!exists) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                log.info("已创建对象存储桶: {}", bucket);
            }
        } catch (Exception e) {
            throw new ApiException(500, "连接对象存储失败,请检查 MinIO 配置: " + e.getMessage());
        }
    }

    @Override
    public void put(String bucket, String key, InputStream stream, long size) {
        try {
            client.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(key)
                    .stream(stream, size, -1)
                    .build());
        } catch (Exception e) {
            throw new ApiException(500, "写入对象存储失败: " + e.getMessage());
        }
    }

    @Override
    public InputStream get(String bucket, String key, long offset, long length) {
        try {
            GetObjectArgs.Builder builder = GetObjectArgs.builder().bucket(bucket).object(key);
            if (offset > 0) {
                builder.offset(offset);
            }
            if (length >= 0) {
                builder.length(length);
            }
            return client.getObject(builder.build());
        } catch (ErrorResponseException e) {
            if (e.errorResponse() != null && "NoSuchKey".equals(e.errorResponse().code())) {
                throw new ApiException(404, "对象不存在: " + key);
            }
            throw new ApiException(500, "读取对象存储失败: " + e.getMessage());
        } catch (Exception e) {
            throw new ApiException(500, "读取对象存储失败: " + e.getMessage());
        }
    }

    @Override
    public void compose(String targetBucket, String targetKey, List<PartRef> parts) {
        if (parts.isEmpty()) {
            throw new ApiException(400, "没有可合并的分片");
        }
        try {
            List<ComposeSource> sources = new ArrayList<>();
            for (PartRef part : parts) {
                sources.add(ComposeSource.builder()
                        .bucket(part.bucket())
                        .object(part.key())
                        .build());
            }
            client.composeObject(ComposeObjectArgs.builder()
                    .bucket(targetBucket)
                    .object(targetKey)
                    .sources(sources)
                    .build());
        } catch (Exception e) {
            throw new ApiException(500, "合并分片失败: " + e.getMessage());
        }
    }

    @Override
    public void delete(String bucket, String key) {
        try {
            client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(key).build());
        } catch (Exception e) {
            log.warn("删除对象失败 {}/{}: {}", bucket, key, e.getMessage());
        }
    }

    @Override
    public void deleteBatch(String bucket, List<String> keys) {
        if (keys.isEmpty()) {
            return;
        }
        try {
            List<io.minio.messages.DeleteObject> objects = keys.stream()
                    .map(io.minio.messages.DeleteObject::new)
                    .toList();
            Iterable<Result<DeleteError>> results =
                    client.removeObjects(RemoveObjectsArgs.builder().bucket(bucket).objects(objects).build());
            for (Result<DeleteError> result : results) {
                DeleteError error = result.get();
                if (error != null) {
                    log.warn("批量删除对象失败 {}: {}", error.objectName(), error.message());
                }
            }
        } catch (Exception e) {
            log.warn("批量删除对象失败: {}", e.getMessage());
        }
    }
}
