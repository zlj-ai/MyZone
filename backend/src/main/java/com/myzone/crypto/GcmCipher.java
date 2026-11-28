package com.myzone.crypto;

import com.myzone.common.ApiException;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;

/**
 * 分块 AES-256-GCM 加解密原语。
 */
public final class GcmCipher {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private GcmCipher() {
    }

    public static SecretKey newDek() {
        byte[] key = new byte[32];
        RANDOM.nextBytes(key);
        return new SecretKeySpec(key, "AES");
    }

    public static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    public static byte[] encrypt(SecretKey key, byte[] nonce, byte[] aad, byte[] plaintext, int off, int len) {
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(ChunkCrypto.TAG_LENGTH * 8, nonce));
            if (aad != null) {
                cipher.updateAAD(aad);
            }
            return cipher.doFinal(plaintext, off, len);
        } catch (GeneralSecurityException e) {
            throw new ApiException(500, "加密失败: " + e.getMessage());
        }
    }

    public static byte[] decrypt(SecretKey key, byte[] nonce, byte[] aad, byte[] ciphertext, int off, int len) {
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(ChunkCrypto.TAG_LENGTH * 8, nonce));
            if (aad != null) {
                cipher.updateAAD(aad);
            }
            return cipher.doFinal(ciphertext, off, len);
        } catch (GeneralSecurityException e) {
            // 密文被篡改或密钥不匹配时抛出 AEADBadTagException
            throw new ApiException(422, "文件完整性校验失败,密文可能已损坏或密钥不匹配");
        }
    }

    /** 块 Nonce = fileNonce 前 4 字节 + 8 字节大端块序号。 */
    public static byte[] blockNonce(byte[] fileNonce, long blockIndex) {
        byte[] nonce = new byte[ChunkCrypto.NONCE_LENGTH];
        System.arraycopy(fileNonce, 0, nonce, 0, 4);
        ByteBuffer.wrap(nonce, 4, 8).putLong(blockIndex);
        return nonce;
    }

    /** 块 AAD = 文件头(17B) + 8 字节大端块序号。 */
    public static byte[] blockAad(byte[] fileNonce, long blockIndex) {
        byte[] aad = new byte[ChunkCrypto.HEADER_LENGTH + 8];
        System.arraycopy(ChunkCrypto.MAGIC, 0, aad, 0, ChunkCrypto.MAGIC.length);
        aad[ChunkCrypto.MAGIC.length] = (byte) ChunkCrypto.VERSION;
        System.arraycopy(fileNonce, 0, aad, ChunkCrypto.MAGIC.length + 1, ChunkCrypto.NONCE_LENGTH);
        ByteBuffer.wrap(aad, ChunkCrypto.HEADER_LENGTH, 8).putLong(blockIndex);
        return aad;
    }
}
