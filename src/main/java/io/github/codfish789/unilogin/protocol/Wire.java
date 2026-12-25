package io.github.codfish789.unilogin.protocol;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Big-endian wire reader/writer helpers for Protocol v1. Not thread-safe; one instance per frame.
 */
public final class Wire {
    private Wire() {
    }

    /** Thrown when a frame is truncated, has trailing bytes or violates field limits. */
    public static final class BadData extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public BadData(String message) {
            super(message);
        }
    }

    /** Growable big-endian writer. */
    public static final class Writer {
        private final ByteArrayOutputStream out;

        public Writer() {
            this(64);
        }

        public Writer(int initial) {
            this.out = new ByteArrayOutputStream(initial);
        }

        public Writer u8(int v) {
            if (v < 0 || v > 0xFF) {
                throw new IllegalArgumentException("u8 out of range: " + v);
            }
            out.write(v);
            return this;
        }

        public Writer u16(int v) {
            if (v < 0 || v > 0xFFFF) {
                throw new IllegalArgumentException("u16 out of range: " + v);
            }
            out.write((v >>> 8) & 0xFF);
            out.write(v & 0xFF);
            return this;
        }

        public Writer u32(long v) {
            if (v < 0 || v > 0xFFFFFFFFL) {
                throw new IllegalArgumentException("u32 out of range");
            }
            out.write((int) (v >>> 24) & 0xFF);
            out.write((int) (v >>> 16) & 0xFF);
            out.write((int) (v >>> 8) & 0xFF);
            out.write((int) v & 0xFF);
            return this;
        }

        public Writer u64(long v) {
            for (int i = 7; i >= 0; i--) {
                out.write((int) (v >>> (8 * i)) & 0xFF);
            }
            return this;
        }

        public Writer bytes(byte[] data) {
            out.write(data, 0, data.length);
            return this;
        }

        public Writer bytes(byte[] data, int off, int len) {
            out.write(data, off, len);
            return this;
        }

        /** Writes the 7-byte common header (magic, version, message type). */
        public Writer header(int messageType) {
            out.write(Protocol.MAGIC, 0, 4);
            u16(Protocol.VERSION);
            u8(messageType);
            return this;
        }

        public int size() {
            return out.size();
        }

        public byte[] toByteArray() {
            return out.toByteArray();
        }
    }

    /** Bounds-checked big-endian reader. */
    public static final class Reader {
        private final byte[] data;
        private int pos;

        public Reader(byte[] data) {
            this.data = data;
            this.pos = 0;
        }

        public int remaining() {
            return data.length - pos;
        }

        public int position() {
            return pos;
        }

        private void need(int n) {
            if (n < 0 || n > remaining()) {
                throw new BadData("truncated frame: need " + n + ", have " + remaining());
            }
        }

        public int u8() {
            need(1);
            return data[pos++] & 0xFF;
        }

        public int u16() {
            need(2);
            int v = ((data[pos] & 0xFF) << 8) | (data[pos + 1] & 0xFF);
            pos += 2;
            return v;
        }

        public long u32() {
            need(4);
            long v = ((long) (data[pos] & 0xFF) << 24) | ((data[pos + 1] & 0xFF) << 16)
                    | ((data[pos + 2] & 0xFF) << 8) | (data[pos + 3] & 0xFF);
            pos += 4;
            return v;
        }

        public long u64() {
            need(8);
            long v = 0;
            for (int i = 0; i < 8; i++) {
                v = (v << 8) | (data[pos++] & 0xFF);
            }
            return v;
        }

        public byte[] bytes(int n) {
            need(n);
            byte[] b = new byte[n];
            System.arraycopy(data, pos, b, 0, n);
            pos += n;
            return b;
        }

        public void skip(int n) {
            need(n);
            pos += n;
        }

        /** Strict UTF-8 decode of exactly n bytes; malformed/surrogate/overlong input is rejected. */
        public String utf8Strict(int n) {
            byte[] b = bytes(n);
            try {
                return StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(b)).toString();
            } catch (CharacterCodingException e) {
                throw new BadData("invalid UTF-8");
            }
        }

        /** Strict ASCII decode of exactly n bytes (0x00..0x7F only). */
        public String asciiStrict(int n) {
            byte[] b = bytes(n);
            StringBuilder sb = new StringBuilder(n);
            for (byte x : b) {
                int c = x & 0xFF;
                if (c > 0x7F) {
                    throw new BadData("non-ASCII byte in ASCII field");
                }
                sb.append((char) c);
            }
            return sb.toString();
        }

        /** Requires that no bytes remain (no trailing data). */
        public void end() {
            if (remaining() != 0) {
                throw new BadData("trailing bytes: " + remaining());
            }
        }
    }

    /** Reads a single byte from a raw wire frame (transport discriminator). */
    public static int discriminator(byte[] wire) {
        if (wire == null || wire.length < 1) {
            return -1;
        }
        return wire[0] & 0xFF;
    }

    /** Strips a leading transport discriminator byte from a wire payload. */
    public static byte[] stripDiscriminator(byte[] wire) {
        if (wire == null || wire.length < 1) {
            return new byte[0];
        }
        byte[] out = new byte[wire.length - 1];
        System.arraycopy(wire, 1, out, 0, out.length);
        return out;
    }

    /** Prepends the transport discriminator byte to an appFrame. */
    public static byte[] withDiscriminator(int type, byte[] appFrame) {
        byte[] wire = new byte[appFrame.length + 1];
        wire[0] = (byte) type;
        System.arraycopy(appFrame, 0, wire, 1, appFrame.length);
        return wire;
    }
}
