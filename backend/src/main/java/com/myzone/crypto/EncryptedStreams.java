package com.myzone.crypto;

import com.myzone.common.ApiException;

import javax.crypto.SecretKey;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * 加密对象流式编解码:
 * <ul>
 *   <li>encryptChunk:把一个分片(块对齐)加密为若干个连续 GCM 块密文;</li>
 *   <li>buildHeader/readHeader:构造与校验文件头;</li>
 *   <li>decryptingStream:将密文 InputStream 包装为明文 InputStream,
 *       支持从头整读与 Range 随机读(跳过指定明文字节、限长)。</li>
 * </ul>
 */
public final class EncryptedStreams {

    private EncryptedStreams() {
    }

    /** 生成文件头 [magic][version][fileNonce]。 */
    public static byte[] buildHeader(byte[] fileNonce) {
        byte[] header = new byte[ChunkCrypto.HEADER_LENGTH];
        System.arraycopy(ChunkCrypto.MAGIC, 0, header, 0, ChunkCrypto.MAGIC.length);
        header[ChunkCrypto.MAGIC.length] = (byte) ChunkCrypto.VERSION;
        System.arraycopy(fileNonce, 0, header, ChunkCrypto.MAGIC.length + 1, ChunkCrypto.NONCE_LENGTH);
        return header;
    }

    /** 从流中读取并校验文件头,返回 fileNonce。 */
    public static byte[] readHeader(InputStream in) throws IOException {
        byte[] header = readFully(in, ChunkCrypto.HEADER_LENGTH);
        for (int i = 0; i < ChunkCrypto.MAGIC.length; i++) {
            if (header[i] != ChunkCrypto.MAGIC[i]) {
                throw new ApiException(422, "文件格式不正确(缺少 MyZone 加密头)");
            }
        }
        if ((header[ChunkCrypto.MAGIC.length] & 0xff) != ChunkCrypto.VERSION) {
            throw new ApiException(422, "不支持的加密格式版本");
        }
        byte[] nonce = new byte[ChunkCrypto.NONCE_LENGTH];
        System.arraycopy(header, ChunkCrypto.MAGIC.length + 1, nonce, 0, ChunkCrypto.NONCE_LENGTH);
        return nonce;
    }

    /**
     * 加密一个分片。分片必须块对齐:startBlockIndex 对应的偏移是 1MiB 的整数倍。
     *
     * @return 连续的块密文(不含文件头)
     */
    public static byte[] encryptChunk(SecretKey dek, byte[] fileNonce, long startBlockIndex,
                                      byte[] plaintext, int off, int len) {
        int blocks = (len + ChunkCrypto.BLOCK_SIZE - 1) / ChunkCrypto.BLOCK_SIZE;
        byte[] out = new byte[len + blocks * ChunkCrypto.TAG_LENGTH];
        int pos = 0;
        int remaining = len;
        long index = startBlockIndex;
        while (remaining > 0) {
            int n = Math.min(remaining, ChunkCrypto.BLOCK_SIZE);
            byte[] ct = GcmCipher.encrypt(dek, GcmCipher.blockNonce(fileNonce, index),
                    GcmCipher.blockAad(fileNonce, index), plaintext, off, n);
            System.arraycopy(ct, 0, out, pos, ct.length);
            pos += ct.length;
            off += n;
            remaining -= n;
            index++;
        }
        return out;
    }

    /**
     * 整文件解密流:从文件头开始。
     */
    public static InputStream decryptingStream(SecretKey dek, InputStream ciphertext,
                                               long plaintextSize) throws IOException {
        return new ChunkedDecryptStream(dek, ciphertext, plaintextSize, 0, true, null, 0, -1);
    }

    /**
     * Range 解密流:ciphertext 定位在第 startBlockIndex 块的密文起始处。
     *
     * @param fileNonce 文件随机数(此模式不读文件头,由调用方提供)
     * @param skip      从该块内跳过的明文字节数
     * @param limit     需要产出的明文字节数(-1 表示直到文件结尾)
     */
    public static InputStream decryptingStream(SecretKey dek, InputStream ciphertext, long plaintextSize,
                                               long startBlockIndex, byte[] fileNonce, long skip, long limit) {
        return new ChunkedDecryptStream(dek, ciphertext, plaintextSize, startBlockIndex, false,
                fileNonce, skip, limit);
    }

    /** 读取指定长度,不足则认为密文被截断。 */
    public static byte[] readFully(InputStream in, int length) throws IOException {
        byte[] buf = new byte[length];
        int read = 0;
        while (read < length) {
            int n = in.read(buf, read, length - read);
            if (n < 0) {
                throw new ApiException(422, "密文不完整,文件可能已损坏");
            }
            read += n;
        }
        return buf;
    }

    /** 静默关闭。 */
    public static void closeQuietly(InputStream in) {
        if (in == null) {
            return;
        }
        try {
            in.close();
        } catch (IOException ignored) {
        }
    }

    /** 静默关闭。 */
    public static void closeQuietly(OutputStream out) {
        if (out == null) {
            return;
        }
        try {
            out.close();
        } catch (IOException ignored) {
        }
    }

    /**
     * 顺序分块解密输入流。
     */
    private static final class ChunkedDecryptStream extends InputStream {

        private final SecretKey dek;
        private final long plaintextSize;
        private final long limit; // -1 = 到文件尾
        private final InputStream in;
        private final boolean readHeaderFirst;

        private byte[] fileNonce;
        private long nextBlockIndex;
        private long remainingSkip;
        private long produced;
        private byte[] cur = new byte[0];
        private int curPos;
        private boolean eof;

        private ChunkedDecryptStream(SecretKey dek, InputStream in, long plaintextSize, long startBlockIndex,
                                     boolean readHeaderFirst, byte[] fileNonce, long skip, long limit) {
            this.dek = dek;
            this.in = in;
            this.plaintextSize = plaintextSize;
            this.nextBlockIndex = startBlockIndex;
            this.readHeaderFirst = readHeaderFirst;
            this.fileNonce = fileNonce;
            this.remainingSkip = skip;
            this.limit = limit;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n < 0 ? -1 : (one[0] & 0xff);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            ensureHeader();
            if (eof || (limit >= 0 && produced >= limit)) {
                eof = true;
                return -1;
            }
            if (curPos >= cur.length && !refill()) {
                eof = true;
                return -1;
            }
            int n = Math.min(len, cur.length - curPos);
            // limit 检查
            if (limit >= 0 && produced + n > limit) {
                n = (int) (limit - produced);
            }
            System.arraycopy(cur, curPos, b, off, n);
            curPos += n;
            produced += n;
            return n;
        }

        private void ensureHeader() throws IOException {
            if (readHeaderFirst && fileNonce == null) {
                fileNonce = readHeader(in);
            }
        }

        /** 解密下一块;返回 false 表示逻辑文件已读完。 */
        private boolean refill() throws IOException {
            long totalBlocks = ChunkCrypto.blockCount(plaintextSize);
            while (nextBlockIndex < totalBlocks) {
                long index = nextBlockIndex++;
                int plainLen = ChunkCrypto.blockPlaintextLength(plaintextSize, index);
                byte[] ct = readFully(in, plainLen + ChunkCrypto.TAG_LENGTH);
                byte[] plain = GcmCipher.decrypt(dek, GcmCipher.blockNonce(fileNonce, index),
                        GcmCipher.blockAad(fileNonce, index), ct, 0, ct.length);
                curPos = 0;
                cur = plain;
                if (remainingSkip > 0) {
                    int cut = (int) Math.min(remainingSkip, plain.length);
                    curPos += cut;
                    remainingSkip -= cut;
                    if (curPos >= cur.length) {
                        continue;
                    }
                }
                return true;
            }
            return false;
        }

        @Override
        public void close() throws IOException {
            Arrays.fill(cur, (byte) 0);
            super.close();
        }
    }
}
