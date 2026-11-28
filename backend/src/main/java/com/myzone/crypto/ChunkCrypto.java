package com.myzone.crypto;

/**
 * 加密文件格式常量与底层加解密工具。
 *
 * <p>对象密文布局: {@code [magic "MZEB"(4B)][version(1B)][fileNonce(12B)][块0密文][块1密文]...}
 * <ul>
 *   <li>明文按 1 MiB 分块,每块独立 AES-256-GCM 加密,密文尾部附 16 字节认证标签;</li>
 *   <li>块 Nonce = fileNonce 前 4 字节(每文件随机) + 8 字节块序号(大端);</li>
 *   <li>块 AAD = 文件头(17B) + 块序号(8B),绑定内容、位置,防重排/替换/篡改。</li>
 * </ul>
 * 块边界由明文总大小唯一确定,因此无需在密文中记录块长度。
 */
public final class ChunkCrypto {

    public static final byte[] MAGIC = {'M', 'Z', 'E', 'B'};
    public static final int VERSION = 1;
    public static final int NONCE_LENGTH = 12;
    public static final int HEADER_LENGTH = MAGIC.length + 1 + NONCE_LENGTH;
    public static final int BLOCK_BITS = 20;
    public static final int BLOCK_SIZE = 1 << BLOCK_BITS;      // 1 MiB 明文
    public static final int TAG_LENGTH = 16;                    // GCM 认证标签
    public static final int CT_BLOCK_SIZE = BLOCK_SIZE + TAG_LENGTH;

    private ChunkCrypto() {
    }

    public static long blockCount(long plaintextSize) {
        if (plaintextSize <= 0) {
            return 0;
        }
        return ((plaintextSize - 1) >>> BLOCK_BITS) + 1;
    }

    /** 第 index 块的明文长度(最后一块可能不足 1MiB)。 */
    public static int blockPlaintextLength(long plaintextSize, long index) {
        long blocks = blockCount(plaintextSize);
        if (index < 0 || index >= blocks) {
            throw new IllegalArgumentException("块序号越界: " + index);
        }
        if (index < blocks - 1) {
            return BLOCK_SIZE;
        }
        long last = plaintextSize - ((blocks - 1) << BLOCK_BITS);
        return (int) last;
    }

    /** 明文密文总大小 = 头 + 明文 + 块数×标签。 */
    public static long ciphertextSize(long plaintextSize) {
        return HEADER_LENGTH + plaintextSize + blockCount(plaintextSize) * TAG_LENGTH;
    }

    /** 第 index 块密文在对象中的起始偏移。 */
    public static long blockCiphertextOffset(long index) {
        return HEADER_LENGTH + index * CT_BLOCK_SIZE;
    }
}
