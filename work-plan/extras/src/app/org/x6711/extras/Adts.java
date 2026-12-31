package org.x6711.extras;
import java.io.*;
/** AAC sound as a plain row of frames. A file cut off by a crash or an empty battery stays readable up to its last whole frame. AAC-LC, 16 kHz, one channel. */
final class Adts {
    static final int HEAD = 7, SAMPLES = 1024, RATE_INDEX = 8;
    /** What an .m4a file needs to know about the frames (AudioSpecificConfig: AAC-LC, 16 kHz, mono). */
    static byte[] config() { int v = 2 << 11 | RATE_INDEX << 7 | 1 << 3; return new byte[]{(byte) (v >> 8), (byte) v}; }
    static void head(byte[] b, int size) {
        int n = size + HEAD; if (n > 0x1FFF) throw new IllegalArgumentException("frame of " + size);
        b[0] = (byte) 0xFF; b[1] = (byte) 0xF1; b[2] = (byte) (1 << 6 | RATE_INDEX << 2); b[3] = (byte) (1 << 6 | n >> 11); b[4] = (byte) (n >> 3); b[5] = (byte) ((n & 7) << 5 | 0x1F); b[6] = (byte) 0xFC;
    }
    /** Reads the next frame, without its header, into b. Returns its size, or -1 at the end or at the first damaged frame. */
    static int read(InputStream in, byte[] b) throws IOException {
        byte[] h = new byte[HEAD]; if (!full(in, h, HEAD) || (h[0] & 0xFF) != 0xFF || (h[1] & 0xF6) != 0xF0) return -1;
        if ((h[1] & 1) == 0) { if (!full(in, new byte[2], 2)) return -1; }   // with check sum
        int n = ((h[3] & 3) << 11 | (h[4] & 0xFF) << 3 | (h[5] & 0xFF) >> 5) - ((h[1] & 1) == 0 ? HEAD + 2 : HEAD);
        return n > 0 && n <= b.length && full(in, b, n) ? n : -1;
    }
    private static boolean full(InputStream in, byte[] b, int n) throws IOException { int k = 0; while (k < n) { int r = in.read(b, k, n - k); if (r < 0) return false; k += r; } return true; }
}
