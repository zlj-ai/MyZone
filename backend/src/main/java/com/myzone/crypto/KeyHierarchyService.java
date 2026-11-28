package com.myzone.crypto;

import com.myzone.common.ApiException;
import com.myzone.config.AppProperties;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * 两层密钥体系:
 * <ul>
 *   <li>根密钥 KEK(32B):来自环境变量 MYZONE_MASTER_KEY(base64)或本地密钥文件,首次启动自动生成;</li>
 *   <li>用户数据密钥 DEK(32B):注册时随机生成,用 KEK 以 AES-256-GCM 包裹(AAD 绑定用户 ID)后存库;
 *       解包结果在内存 LRU 缓存。密码不参与任何加密链路。</li>
 * </ul>
 */
@Slf4j
@Component
public class KeyHierarchyService {

    private static final String DEK_AAD_PREFIX = "myzone-dek-v1:";
    private static final int CACHE_MAX = 256;
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private final AppProperties properties;
    private final Environment environment;

    private SecretKey rootKey;
    /** 简单 LRU:解包后的用户 DEK 缓存。 */
    private final Map<Long, SecretKey> dekCache =
            Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, SecretKey> eldest) {
                    return size() > CACHE_MAX;
                }
            });
    private final ReadWriteLock lock = new ReentrantReadWriteLock();

    public KeyHierarchyService(AppProperties properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
    }

    @PostConstruct
    void loadRootKey() {
        String envKey = environment.getProperty("MYZONE_MASTER_KEY");
        if (envKey != null && !envKey.isBlank()) {
            this.rootKey = parseKey(envKey.trim(), "环境变量 MYZONE_MASTER_KEY");
            log.info("根密钥已从环境变量加载");
            return;
        }
        Path keyFile = Path.of(properties.getDataDir(), "keys", "master.key");
        try {
            if (Files.exists(keyFile)) {
                this.rootKey = parseKey(Files.readString(keyFile).trim(), keyFile.toString());
                log.info("根密钥已从文件加载: {}", keyFile);
            } else {
                SecretKey key = GcmCipher.newDek();
                Files.createDirectories(keyFile.getParent());
                Files.writeString(keyFile, Base64.getEncoder().encodeToString(key.getEncoded()));
                this.rootKey = key;
                log.warn("已生成新的根密钥并写入 {},请务必妥善备份,丢失将导致所有文件无法解密!", keyFile);
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(500, "加载根密钥失败: " + e.getMessage());
        }
    }

    private SecretKey parseKey(String base64, String source) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new ApiException(500, "根密钥(" + source + ")不是合法的 base64");
        }
        if (bytes.length != 32) {
            throw new ApiException(500, "根密钥(" + source + ")长度必须为 32 字节,当前 " + bytes.length);
        }
        return new SecretKeySpec(bytes, "AES");
    }

    /** 注册用户时生成新的 DEK 并用根密钥包裹,返回 base64(nonce + 密文) 存库。 */
    public String generateWrappedDek(long userId) {
        SecretKey dek = GcmCipher.newDek();
        return wrapDek(userId, dek);
    }

    /** 用根密钥重新包裹一个已有 DEK(密钥轮换用)。 */
    public String wrapDek(long userId, SecretKey dek) {
        byte[] nonce = GcmCipher.randomBytes(ChunkCrypto.NONCE_LENGTH);
        byte[] aad = (DEK_AAD_PREFIX + userId).getBytes(StandardCharsets.UTF_8);
        byte[] ct = GcmCipher.encrypt(rootKey, nonce, aad, dek.getEncoded(), 0, dek.getEncoded().length);
        byte[] out = new byte[nonce.length + ct.length];
        System.arraycopy(nonce, 0, out, 0, nonce.length);
        System.arraycopy(ct, 0, out, nonce.length, ct.length);
        return Base64.getEncoder().encodeToString(out);
    }

    /** 解包用户 DEK(带缓存)。 */
    public SecretKey unwrapDek(long userId, String wrappedBase64) {
        lock.readLock().lock();
        try {
            SecretKey cached = dekCache.get(userId);
            if (cached != null) {
                return cached;
            }
        } finally {
            lock.readLock().unlock();
        }
        lock.writeLock().lock();
        try {
            SecretKey cached = dekCache.get(userId);
            if (cached != null) {
                return cached;
            }
            byte[] all = Base64.getDecoder().decode(wrappedBase64);
            if (all.length <= ChunkCrypto.NONCE_LENGTH) {
                throw new ApiException(500, "用户密钥数据损坏");
            }
            byte[] nonce = new byte[ChunkCrypto.NONCE_LENGTH];
            System.arraycopy(all, 0, nonce, 0, nonce.length);
            byte[] aad = (DEK_AAD_PREFIX + userId).getBytes(StandardCharsets.UTF_8);
            byte[] dekBytes = GcmCipher.decrypt(rootKey, nonce, aad, all, nonce.length, all.length - nonce.length);
            SecretKey dek = new SecretKeySpec(dekBytes, "AES");
            dekCache.put(userId, dek);
            return dek;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** 用户被删除时清除其解包缓存,防止已销毁密钥残留内存。 */
    public void evictDek(long userId) {
        lock.writeLock().lock();
        try {
            dekCache.remove(userId);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** 明文 SHA-256 的十六进制表示工具(后台校验用)。 */
    public static String toHex(byte[] digest) {
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(HEX[(b >> 4) & 0xf]).append(HEX[b & 0xf]);
        }
        return sb.toString();
    }

    public static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new ApiException(500, "SHA-256 不可用");
        }
    }
}
