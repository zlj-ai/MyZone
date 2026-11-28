package com.myzone.crypto;

import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 加密核心单元测试:两层密钥、整文件加解密一致性、Range 随机读、篡改检测。
 * 纯 JUnit,不依赖 Spring 容器与外部存储。
 */
class CryptoTest {

    // ---------- 两层密钥体系 ----------

    @Test
    void dekWrapUnwrapRoundtrip() {
        KeyHierarchyService ks = newKeyService(GcmCipher.newDek());
        String wrapped = ks.generateWrappedDek(42L);
        SecretKey dek = ks.unwrapDek(42L, wrapped);
        assertEquals(32, dek.getEncoded().length);
        assertArrayEquals(dek.getEncoded(), ks.unwrapDek(42L, wrapped).getEncoded());
    }

    @Test
    void wrappedDekBoundToUser() {
        KeyHierarchyService ks = newKeyService(GcmCipher.newDek());
        String wrapped = ks.generateWrappedDek(1L);
        // 用错误用户 ID 解包(AAD 不匹配)必须失败
        assertThrows(RuntimeException.class, () -> ks.unwrapDek(2L, wrapped));
    }

    @Test
    void wrongKekCannotUnwrap() {
        String wrapped = newKeyService(GcmCipher.newDek()).generateWrappedDek(7L);
        KeyHierarchyService other = newKeyService(GcmCipher.newDek());
        assertThrows(RuntimeException.class, () -> other.unwrapDek(7L, wrapped));
    }

    // ---------- 加密格式与整文件往返 ----------

    @Test
    void blockMathConsistency() {
        assertEquals(0, ChunkCrypto.blockCount(0));
        assertEquals(1, ChunkCrypto.blockCount(1));
        assertEquals(1, ChunkCrypto.blockCount(ChunkCrypto.BLOCK_SIZE));
        assertEquals(2, ChunkCrypto.blockCount(ChunkCrypto.BLOCK_SIZE + 1));
        assertEquals(ChunkCrypto.BLOCK_SIZE, ChunkCrypto.blockPlaintextLength(ChunkCrypto.BLOCK_SIZE * 3, 1));
        assertEquals(123, ChunkCrypto.blockPlaintextLength(ChunkCrypto.BLOCK_SIZE * 2 + 123, 2));
        assertEquals(ChunkCrypto.BLOCK_SIZE,
                ChunkCrypto.blockPlaintextLength(ChunkCrypto.BLOCK_SIZE * 2, 1));
        assertEquals(ChunkCrypto.HEADER_LENGTH, ChunkCrypto.ciphertextSize(0));
        assertEquals(ChunkCrypto.HEADER_LENGTH + 10L + ChunkCrypto.TAG_LENGTH,
                ChunkCrypto.ciphertextSize(10));
    }

    @Test
    void fullRoundtripEmptyAndTiny() throws IOException {
        Blob empty = encryptBlob(new byte[0]);
        assertEquals(ChunkCrypto.HEADER_LENGTH, empty.data().length);
        assertArrayEquals(new byte[0], decryptAll(empty, 0));

        Blob one = encryptBlob(new byte[]{42});
        assertArrayEquals(new byte[]{42}, decryptAll(one, 1));
    }

    @Test
    void fullRoundtripAcrossBlockBoundary() throws IOException {
        byte[] plain = randomBytes(ChunkCrypto.BLOCK_SIZE - 24);
        Blob blob = encryptBlob(plain);
        assertEquals(ChunkCrypto.ciphertextSize(plain.length), blob.data().length);
        assertArrayEquals(plain, decryptAll(blob, plain.length));
    }

    @Test
    void fullRoundtripMultiBlock() throws IOException {
        byte[] plain = randomBytes(ChunkCrypto.BLOCK_SIZE * 5 + 12345);
        Blob blob = encryptBlob(plain);
        assertEquals(ChunkCrypto.HEADER_LENGTH + plain.length + 6L * ChunkCrypto.TAG_LENGTH,
                blob.data().length);
        assertArrayEquals(plain, decryptAll(blob, plain.length));
    }

    @Test
    void ciphertextDiffersFromPlaintext() {
        byte[] plain = "MyZone 敏感内容,落盘必须是密文".getBytes(StandardCharsets.UTF_8);
        Blob blob = encryptBlob(plain);
        assertFalse(Arrays.equals(plain, blob.data()));
    }

    // ---------- Range 随机读(视频拖动) ----------

    @Test
    void rangeDecryptMatchesFullRead() throws IOException {
        byte[] plain = randomBytes(ChunkCrypto.BLOCK_SIZE * 3 + 777);
        Blob blob = encryptBlob(plain);

        long[] starts = {0, 1, 512 * 1024, ChunkCrypto.BLOCK_SIZE - 1, ChunkCrypto.BLOCK_SIZE,
                ChunkCrypto.BLOCK_SIZE + 1, 2L * ChunkCrypto.BLOCK_SIZE - 7, plain.length - 10};
        Random rnd = new Random(7);
        for (long start : starts) {
            long len = Math.min(1 + rnd.nextInt(300_000), plain.length - start);
            byte[] got = readRange(blob, plain.length, start, (int) len);
            assertArrayEquals(Arrays.copyOfRange(plain, (int) start, (int) (start + len)), got,
                    "Range 起始偏移 " + start + " 不匹配");
        }
        byte[] tail = readRange(blob, plain.length, plain.length - 5, 5);
        assertArrayEquals(Arrays.copyOfRange(plain, plain.length - 5, plain.length), tail);
    }

    @Test
    void chunkEncryptionAtOffsetBlocks() throws IOException {
        // 模拟分片上传:第 2 片(块序号 8)加密后能被整体顺序解密读出
        SecretKey dek = GcmCipher.newDek();
        byte[] nonce = GcmCipher.randomBytes(ChunkCrypto.NONCE_LENGTH);
        byte[] chunk0 = randomBytes(ChunkCrypto.BLOCK_SIZE * 8);
        byte[] chunk1 = randomBytes(ChunkCrypto.BLOCK_SIZE * 4 + 99);

        byte[] header = EncryptedStreams.buildHeader(nonce);
        byte[] ct0 = EncryptedStreams.encryptChunk(dek, nonce, 0, chunk0, 0, chunk0.length);
        byte[] ct1 = EncryptedStreams.encryptChunk(dek, nonce, 8, chunk1, 0, chunk1.length);
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        all.write(header);
        all.write(ct0);
        all.write(ct1);

        Blob blob = new Blob(nonce, dek, all.toByteArray());
        byte[] plain = new byte[chunk0.length + chunk1.length];
        System.arraycopy(chunk0, 0, plain, 0, chunk0.length);
        System.arraycopy(chunk1, 0, plain, chunk0.length, chunk1.length);
        assertArrayEquals(plain, decryptAll(blob, plain.length));
    }

    @Test
    void tamperedCiphertextDetected() throws IOException {
        byte[] plain = randomBytes(300_000);
        Blob blob = encryptBlob(plain);
        byte[] corrupted = blob.data().clone();
        corrupted[ChunkCrypto.HEADER_LENGTH + 100] ^= 0x01; // 篡改密文一个比特
        InputStream in = new ByteArrayInputStream(corrupted);
        assertThrows(RuntimeException.class,
                () -> EncryptedStreams.decryptingStream(blob.dek(), in, plain.length).readAllBytes());
    }

    @Test
    void sha256HexHelper() {
        assertEquals(64, KeyHierarchyService.toHex(new byte[32]).length());
        assertEquals("00ff", KeyHierarchyService.toHex(new byte[]{0x00, (byte) 0xff}));
    }

    // ---------- 工具 ----------

    private record Blob(byte[] nonce, SecretKey dek, byte[] data) {
    }

    private KeyHierarchyService newKeyService(SecretKey kek) {
        try {
            KeyHierarchyService ks = new KeyHierarchyService(null, null);
            var field = KeyHierarchyService.class.getDeclaredField("rootKey");
            field.setAccessible(true);
            field.set(ks, kek);
            return ks;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private Blob encryptBlob(byte[] plain) {
        SecretKey dek = GcmCipher.newDek();
        byte[] nonce = GcmCipher.randomBytes(ChunkCrypto.NONCE_LENGTH);
        byte[] header = EncryptedStreams.buildHeader(nonce);
        byte[] body = plain.length == 0 ? new byte[0]
                : EncryptedStreams.encryptChunk(dek, nonce, 0, plain, 0, plain.length);
        byte[] blob = new byte[header.length + body.length];
        System.arraycopy(header, 0, blob, 0, header.length);
        System.arraycopy(body, 0, blob, header.length, body.length);
        return new Blob(nonce, dek, blob);
    }

    private byte[] decryptAll(Blob blob, long plainSize) throws IOException {
        try (InputStream in = EncryptedStreams.decryptingStream(blob.dek(),
                new ByteArrayInputStream(blob.data()), plainSize)) {
            return in.readAllBytes();
        }
    }

    /** 模拟 MediaService 的 Range 读取:从密文中按块索引切片后解密。 */
    private byte[] readRange(Blob blob, long plainSize, long start, int len) throws IOException {
        long firstBlock = start >>> ChunkCrypto.BLOCK_BITS;
        long lastBlock = (start + len - 1) >>> ChunkCrypto.BLOCK_BITS;
        long ctStart = ChunkCrypto.blockCiphertextOffset(firstBlock);
        long ctEnd = Math.min(ChunkCrypto.blockCiphertextOffset(lastBlock) + ChunkCrypto.CT_BLOCK_SIZE,
                ChunkCrypto.ciphertextSize(plainSize));
        byte[] slice = Arrays.copyOfRange(blob.data(), (int) ctStart, (int) ctEnd);
        try (InputStream in = EncryptedStreams.decryptingStream(blob.dek(),
                new ByteArrayInputStream(slice), plainSize, firstBlock, blob.nonce(),
                start & (ChunkCrypto.BLOCK_SIZE - 1), len)) {
            return in.readAllBytes();
        }
    }

    private byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        new Random(length).nextBytes(bytes);
        return bytes;
    }
}
