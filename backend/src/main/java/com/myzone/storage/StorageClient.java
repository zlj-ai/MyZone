package com.myzone.storage;

import java.io.InputStream;
import java.util.List;

/**
 * 对象存储抽象:面向加密密文的读写,便于将来替换为 S3/OSS 等实现。
 */
public interface StorageClient {

    /** 上传对象(密文),size 为字节数,-1 表示未知(流式)。 */
    void put(String bucket, String key, InputStream stream, long size);

    /** 读取对象,从 offset 开始,length<0 表示读到末尾。 */
    InputStream get(String bucket, String key, long offset, long length);

    /** 服务端合并多个对象为一个对象(源对象保持顺序拼接)。 */
    void compose(String targetBucket, String targetKey, List<PartRef> parts);

    /** 删除单个对象。 */
    void delete(String bucket, String key);

    /** 批量删除对象(尽力而为,不因个别不存在而失败)。 */
    void deleteBatch(String bucket, List<String> keys);

    /** 启动时确保桶存在。 */
    void ensureBucket(String bucket);

    record PartRef(String bucket, String key, long size) {
    }
}
