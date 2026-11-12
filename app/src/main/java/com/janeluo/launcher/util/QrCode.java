package com.janeluo.launcher.util;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 零依赖二维码编码器（QR Code Model 2，字节模式，纠错等级 M，版本 1–10）。
 *
 * 工程约束是「仅 android.* 框架 API」，不能用 zxing，因此按 ISO/IEC 18004
 * 自行实现：模式/长度/填充 → Reed-Solomon 纠错 → 交织 → 功能图形 → 数据布线
 * → 8 种掩码惩罚择优 → 格式/版本信息。
 *
 * 场景只需要编码局域网地址（长度 &lt; 100 字节），版本上限 10（213 字节）足够；
 * 超长文本直接抛出 IllegalArgumentException，避免静默截断。
 */
public final class QrCode {
    /** 纠错等级 M 的每块纠错码字（索引=版本号，0 位占位） */
    private static final int[] ECC_PER_BLOCK_M = {
            0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26};
    /** 纠错等级 M 的 RS 分块数（索引=版本号） */
    private static final int[] BLOCKS_M = {
            0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5};
    /** 校正图形中心坐标（版本 2–10） */
    private static final int[][] ALIGN = {
            {}, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34},
            {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50}};

    private static final int MAX_VERSION = 10;
    private static final int ECC_M_FORMAT_BITS = 0; // M = 00

    /** 编码结果：modules[y][x] = true 表示黑块（不含静区）。 */
    public static boolean[][] encode(String text) {
        if (text == null) throw new IllegalArgumentException("text == null");
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        int version = chooseVersion(bytes.length);
        if (version < 0) {
            throw new IllegalArgumentException("QR payload too long: " + bytes.length
                    + " bytes (max " + byteCapacity(MAX_VERSION) + " for version " + MAX_VERSION + " M)");
        }
        byte[] data = buildDataCodewords(bytes, version);
        byte[] codewords = interleaveWithEcc(data, version);

        Matrix m = new Matrix(version);
        m.drawFunctionPatterns();
        m.drawCodewords(codewords);

        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            m.applyMask(mask);
            m.drawFormatBits(mask);
            int p = m.penaltyScore();
            if (p < bestPenalty) {
                bestPenalty = p;
                bestMask = mask;
            }
            m.applyMask(mask); // 还原数据区；格式信息下一轮会覆盖
        }
        m.applyMask(bestMask);
        m.drawFormatBits(bestMask);
        return m.modules;
    }

    /** 估算版本；超出上限返回 -1。 */
    private static int chooseVersion(int byteLen) {
        for (int v = 1; v <= MAX_VERSION; v++) {
            int countBits = v <= 9 ? 8 : 16;
            int capacityBits = dataCodewords(v) * 8;
            if (4 + countBits + byteLen * 8 <= capacityBits) return v;
        }
        return -1;
    }

    private static int byteCapacity(int version) {
        int countBits = version <= 9 ? 8 : 16;
        return (dataCodewords(version) * 8 - 4 - countBits) / 8;
    }

    private static int rawCodewords(int version) {
        int result = (16 * version + 128) * version + 64;
        if (version >= 2) {
            int numAlign = version / 7 + 2;
            result -= (25 * numAlign - 10) * numAlign - 55;
            if (version >= 7) result -= 36;
        }
        return result / 8;
    }

    private static int dataCodewords(int version) {
        return rawCodewords(version) - ECC_PER_BLOCK_M[version] * BLOCKS_M[version];
    }

    private static byte[] buildDataCodewords(byte[] bytes, int version) {
        int capacityBits = dataCodewords(version) * 8;
        int countBits = version <= 9 ? 8 : 16;
        BitBuffer bb = new BitBuffer(capacityBits / 8);
        bb.append(0b0100, 4);              // 字节模式
        bb.append(bytes.length, countBits);
        for (byte b : bytes) bb.append(b & 0xFF, 8);

        bb.append(0, Math.min(4, capacityBits - bb.size)); // 终止符
        while (bb.size % 8 != 0) bb.append(0, 1);
        int pad = 0;
        while (bb.size < capacityBits) {
            bb.append(pad == 0 ? 0xEC : 0x11, 8);
            pad ^= 1;
        }
        return bb.bytes;
    }

    private static byte[] interleaveWithEcc(byte[] data, int version) {
        int numBlocks = BLOCKS_M[version];
        int eccLen = ECC_PER_BLOCK_M[version];
        int raw = rawCodewords(version);
        int numShortBlocks = numBlocks - raw % numBlocks;
        int shortBlockLen = raw / numBlocks;          // 含 ECC 的短块长度
        int shortDataLen = shortBlockLen - eccLen;
        int maxDataLen = shortDataLen + (raw % numBlocks == 0 ? 0 : 1);

        byte[] divisor = rsDivisor(eccLen);
        List<byte[]> blocks = new ArrayList<>();
        int offset = 0;
        for (int i = 0; i < numBlocks; i++) {
            int dataLen = shortDataLen + (i < numShortBlocks ? 0 : 1);
            byte[] dat = new byte[dataLen];
            System.arraycopy(data, offset, dat, 0, dataLen);
            offset += dataLen;
            byte[] ecc = rsRemainder(dat, divisor);
            byte[] block = new byte[dataLen + eccLen];
            System.arraycopy(dat, 0, block, 0, dataLen);
            System.arraycopy(ecc, 0, block, dataLen, eccLen);
            blocks.add(block);
        }

        byte[] result = new byte[raw];
        int k = 0;
        for (int i = 0; i < maxDataLen; i++) {
            for (byte[] block : blocks) {
                int dataLen = block.length - eccLen;
                if (i < dataLen) result[k++] = block[i];
            }
        }
        for (int i = 0; i < eccLen; i++) {
            for (byte[] block : blocks) {
                result[k++] = block[block.length - eccLen + i];
            }
        }
        return result;
    }

    // ---------------- Reed-Solomon（GF(256)，本原多项式 0x11D） ----------------

    private static byte[] rsDivisor(int degree) {
        byte[] result = new byte[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < result.length; j++) {
                result[j] = (byte) gfMul(result[j] & 0xFF, root);
                if (j + 1 < result.length) result[j] ^= result[j + 1];
            }
            root = gfMul(root, 0x02);
        }
        return result;
    }

    private static byte[] rsRemainder(byte[] data, byte[] divisor) {
        byte[] result = new byte[divisor.length];
        for (byte b : data) {
            int factor = (b ^ result[0]) & 0xFF;
            System.arraycopy(result, 1, result, 0, result.length - 1);
            result[result.length - 1] = 0;
            for (int i = 0; i < result.length; i++) {
                result[i] ^= (byte) gfMul(divisor[i] & 0xFF, factor);
            }
        }
        return result;
    }

    private static int gfMul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z & 0xFF;
    }

    // ---------------- 位缓冲 ----------------

    private static final class BitBuffer {
        final byte[] bytes;
        int size;

        BitBuffer(int byteLen) { bytes = new byte[byteLen]; }

        void append(int val, int len) {
            for (int i = len - 1; i >= 0; i--) {
                if (((val >>> i) & 1) != 0) {
                    bytes[size >>> 3] |= (byte) (1 << (7 - (size & 7)));
                }
                size++;
            }
        }
    }

    // ---------------- 矩阵 ----------------

    private static final class Matrix {
        final int version;
        final int size;
        final boolean[][] modules;
        final boolean[][] function;

        Matrix(int version) {
            this.version = version;
            this.size = version * 4 + 17;
            this.modules = new boolean[size][size];
            this.function = new boolean[size][size];
        }

        void setFunction(int x, int y, boolean dark) {
            if (x < 0 || x >= size || y < 0 || y >= size) return;
            modules[y][x] = dark;
            function[y][x] = true;
        }

        void drawFunctionPatterns() {
            // 定时图形（第 6 行/列）
            for (int i = 0; i < size; i++) {
                setFunction(6, i, i % 2 == 0);
                setFunction(i, 6, i % 2 == 0);
            }
            // 三个定位图形（中心 3,3 / size-4,3 / 3,size-4）
            drawFinder(3, 3);
            drawFinder(size - 4, 3);
            drawFinder(3, size - 4);

            // 校正图形
            int[] pos = ALIGN[version];
            for (int y : pos) {
                for (int x : pos) {
                    if ((x == 6 && y == 6) || (x == 6 && y == size - 7)
                            || (x == size - 7 && y == 6)) continue;
                    drawAlignment(x, y);
                }
            }

            // 先占位格式信息（同时写入暗模块），最终会按掩码重画
            drawFormatBits(0);
            if (version >= 7) drawVersionInfo();
        }

        private void drawFinder(int cx, int cy) {
            for (int dy = -4; dy <= 4; dy++) {
                for (int dx = -4; dx <= 4; dx++) {
                    int dist = Math.max(Math.abs(dx), Math.abs(dy));
                    setFunction(cx + dx, cy + dy, dist != 2 && dist != 4);
                }
            }
        }

        private void drawAlignment(int cx, int cy) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dx = -2; dx <= 2; dx++) {
                    int dist = Math.max(Math.abs(dx), Math.abs(dy));
                    setFunction(cx + dx, cy + dy, dist != 1);
                }
            }
        }

        void drawFormatBits(int mask) {
            int data = (ECC_M_FORMAT_BITS << 3) | mask;
            int rem = data;
            for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
            int bits = ((data << 10) | rem) ^ 0x5412;

            for (int i = 0; i <= 5; i++) setFunction(8, i, bit(bits, i));
            setFunction(8, 7, bit(bits, 6));
            setFunction(8, 8, bit(bits, 7));
            setFunction(7, 8, bit(bits, 8));
            for (int i = 9; i < 15; i++) setFunction(14 - i, 8, bit(bits, i));

            for (int i = 0; i < 8; i++) setFunction(size - 1 - i, 8, bit(bits, i));
            for (int i = 8; i < 15; i++) setFunction(8, size - 15 + i, bit(bits, i));

            setFunction(8, size - 8, true); // 固定暗模块
        }

        private void drawVersionInfo() {
            int rem = version;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            int bits = (version << 12) | rem;
            for (int i = 0; i < 18; i++) {
                boolean dark = bit(bits, i);
                int a = size - 11 + i % 3;
                int b = i / 3;
                setFunction(a, b, dark);
                setFunction(b, a, dark);
            }
        }

        void drawCodewords(byte[] data) {
            int i = 0;
            for (int right = size - 1; right >= 1; right -= 2) {
                if (right == 6) right = 5; // 跳过竖向定时列
                for (int vert = 0; vert < size; vert++) {
                    for (int j = 0; j < 2; j++) {
                        int x = right - j;
                        boolean upward = ((right + 1) & 2) == 0;
                        int y = upward ? size - 1 - vert : vert;
                        if (!function[y][x] && i < data.length * 8) {
                            modules[y][x] = bit(data[i >>> 3], 7 - (i & 7));
                            i++;
                        }
                    }
                }
            }
        }

        void applyMask(int mask) {
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    if (!function[y][x] && maskBit(mask, x, y)) {
                        modules[y][x] = !modules[y][x];
                    }
                }
            }
        }

        int penaltyScore() {
            int result = 0;
            // 规则 1：行/列同色连续 ≥5
            for (int y = 0; y < size; y++) {
                int run = 1;
                boolean color = modules[y][0];
                for (int x = 1; x < size; x++) {
                    if (modules[y][x] == color) run++;
                    else {
                        if (run >= 5) result += 3 + (run - 5);
                        run = 1;
                        color = modules[y][x];
                    }
                }
                if (run >= 5) result += 3 + (run - 5);
            }
            for (int x = 0; x < size; x++) {
                int run = 1;
                boolean color = modules[0][x];
                for (int y = 1; y < size; y++) {
                    if (modules[y][x] == color) run++;
                    else {
                        if (run >= 5) result += 3 + (run - 5);
                        run = 1;
                        color = modules[y][x];
                    }
                }
                if (run >= 5) result += 3 + (run - 5);
            }
            // 规则 2：2×2 同色
            for (int y = 0; y < size - 1; y++) {
                for (int x = 0; x < size - 1; x++) {
                    boolean c = modules[y][x];
                    if (c == modules[y][x + 1] && c == modules[y + 1][x]
                            && c == modules[y + 1][x + 1]) result += 3;
                }
            }
            // 规则 3：类定位图形 1:1:3:1:1（两侧留白各 4）
            result += countFinderLike() * 40;
            // 规则 4：黑白比例
            int dark = 0;
            for (boolean[] row : modules) {
                for (boolean c : row) if (c) dark++;
            }
            int total = size * size;
            int k = Math.abs(dark * 100 / total - 50) / 5;
            result += k * 10;
            return result;
        }

        /** 在行/列中查找 00001011101 / 10111010000（11 位窗口）。 */
        private int countFinderLike() {
            int count = 0;
            for (int y = 0; y < size; y++) {
                for (int x = 0; x <= size - 11; x++) {
                    if (matchesFinder(x, y, true)) count++;
                }
            }
            for (int x = 0; x < size; x++) {
                for (int y = 0; y <= size - 11; y++) {
                    if (matchesFinder(y, x, false)) count++;
                }
            }
            return count;
        }

        private boolean matchesFinder(int a, int b, boolean row) {
            // 0000 1011101 或 1011101 0000
            final boolean[] p1 = {false, false, false, false, true, false, true, true, true, false, true};
            final boolean[] p2 = {true, false, true, true, true, false, true, false, false, false, false};
            boolean m1 = true, m2 = true;
            for (int i = 0; i < 11; i++) {
                boolean v = row ? modules[b][a + i] : modules[a + i][b];
                if (v != p1[i]) m1 = false;
                if (v != p2[i]) m2 = false;
                if (!m1 && !m2) return false;
            }
            return m1 || m2;
        }
    }

    private static boolean maskBit(int mask, int x, int y) {
        switch (mask) {
            case 0: return (x + y) % 2 == 0;
            case 1: return y % 2 == 0;
            case 2: return x % 3 == 0;
            case 3: return (x + y) % 3 == 0;
            case 4: return (x / 3 + y / 2) % 2 == 0;
            case 5: return x * y % 2 + x * y % 3 == 0;
            case 6: return (x * y % 2 + x * y % 3) % 2 == 0;
            case 7: return ((x + y) % 2 + x * y % 3) % 2 == 0;
            default: return false;
        }
    }

    private static boolean bit(int value, int index) {
        return ((value >>> index) & 1) != 0;
    }

    private QrCode() {}
}
