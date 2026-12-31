package org.openpod.remote;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal zero-dependency Protobuf wire-format encoder/decoder with varint
 * length-delimited stream framing for Android TV Remote Protocol v2.
 */
final class ProtoWire {
    static final int WIRE_VARINT = 0;
    static final int WIRE_FIXED64 = 1;
    static final int WIRE_LEN = 2;
    static final int WIRE_FIXED32 = 5;
    static final int MAX_FRAME_SIZE = 65536;

    private ProtoWire() {}

    static byte[] readDelimited(InputStream in) throws IOException {
        int length = 0;
        int shift = 0;
        while (true) {
            int b = in.read();
            if (b < 0) {
                if (shift == 0) {
                    return null; // clean EOF
                }
                throw new EOFException("Truncated length varint");
            }
            length |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                break;
            }
            shift += 7;
            if (shift > 28) {
                throw new IOException("Varint length too large");
            }
        }
        if (length < 0 || length > MAX_FRAME_SIZE) {
            throw new IOException("Invalid frame length: " + length);
        }
        byte[] buf = new byte[length];
        int off = 0;
        while (off < length) {
            int n = in.read(buf, off, length - off);
            if (n < 0) {
                throw new EOFException("Truncated protobuf frame (" + off + "/" + length + ")");
            }
            off += n;
        }
        return buf;
    }

    static void writeDelimited(OutputStream out, byte[] msg) throws IOException {
        synchronized (out) {
            writeRawVarint(out, msg.length);
            if (msg.length > 0) {
                out.write(msg);
            }
            out.flush();
        }
    }

    private static void writeRawVarint(OutputStream out, int value) throws IOException {
        long v = value & 0xFFFFFFFFL;
        while ((v & ~0x7FL) != 0) {
            out.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
        out.write((int) v);
    }

    static final class Writer {
        private final ByteArrayOutputStream baos = new ByteArrayOutputStream();

        Writer writeVarint(int field, long value) {
            writeTag(field, WIRE_VARINT);
            writeRawVarint64(value);
            return this;
        }

        Writer writeBool(int field, boolean value) {
            return writeVarint(field, value ? 1L : 0L);
        }

        Writer writeBoolAlways(int field, boolean value) {
            return writeVarint(field, value ? 1L : 0L);
        }

        Writer writeBytes(int field, byte[] value) {
            if (value == null) return this;
            writeTag(field, WIRE_LEN);
            writeRawVarint64(value.length);
            baos.write(value, 0, value.length);
            return this;
        }

        Writer writeString(int field, String value) {
            if (value == null) return this;
            return writeBytes(field, value.getBytes(StandardCharsets.UTF_8));
        }

        Writer writeMessage(int field, byte[] submsg) {
            return writeBytes(field, submsg);
        }

        Writer writeMessage(int field, Writer sub) {
            return writeBytes(field, sub.toByteArray());
        }

        byte[] toByteArray() {
            return baos.toByteArray();
        }

        private void writeTag(int field, int wireType) {
            writeRawVarint64(((long) field << 3) | (wireType & 0x7));
        }

        private void writeRawVarint64(long v) {
            while ((v & ~0x7FL) != 0) {
                baos.write((int) ((v & 0x7FL) | 0x80L));
                v >>>= 7;
            }
            baos.write((int) v);
        }
    }

    static final class Field {
        final int number;
        final int wireType;
        final long varint;
        final byte[] bytes;

        Field(int number, int wireType, long varint, byte[] bytes) {
            this.number = number;
            this.wireType = wireType;
            this.varint = varint;
            this.bytes = bytes;
        }

        String asString() {
            return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
        }
    }

    static List<Field> parse(byte[] data) throws IOException {
        List<Field> fields = new ArrayList<>();
        int pos = 0;
        int end = data.length;
        while (pos < end) {
            long[] tagRes = readVarint(data, pos, end);
            long tag = tagRes[0];
            pos = (int) tagRes[1];
            int fieldNum = (int) (tag >>> 3);
            int wireType = (int) (tag & 0x7);
            if (fieldNum <= 0) {
                throw new IOException("Invalid field number: " + fieldNum);
            }
            switch (wireType) {
                case WIRE_VARINT: {
                    long[] valRes = readVarint(data, pos, end);
                    pos = (int) valRes[1];
                    fields.add(new Field(fieldNum, wireType, valRes[0], null));
                    break;
                }
                case WIRE_FIXED64: {
                    if (pos + 8 > end) throw new IOException("Truncated fixed64");
                    byte[] b = slice(data, pos, 8);
                    pos += 8;
                    fields.add(new Field(fieldNum, wireType, 0, b));
                    break;
                }
                case WIRE_LEN: {
                    long[] lenRes = readVarint(data, pos, end);
                    int len = (int) lenRes[0];
                    pos = (int) lenRes[1];
                    if (len < 0 || pos + len > end) {
                        throw new IOException("Truncated length-delimited field " + fieldNum);
                    }
                    byte[] b = slice(data, pos, len);
                    pos += len;
                    fields.add(new Field(fieldNum, wireType, 0, b));
                    break;
                }
                case WIRE_FIXED32: {
                    if (pos + 4 > end) throw new IOException("Truncated fixed32");
                    byte[] b = slice(data, pos, 4);
                    pos += 4;
                    fields.add(new Field(fieldNum, wireType, 0, b));
                    break;
                }
                default:
                    throw new IOException("Unsupported wire type: " + wireType);
            }
        }
        return fields;
    }

    static Field findFirst(List<Field> fields, int number) {
        for (Field f : fields) {
            if (f.number == number) return f;
        }
        return null;
    }

    static List<Field> findAll(List<Field> fields, int number) {
        List<Field> out = new ArrayList<>();
        for (Field f : fields) {
            if (f.number == number) out.add(f);
        }
        return out;
    }

    private static long[] readVarint(byte[] data, int pos, int end) throws IOException {
        long result = 0;
        int shift = 0;
        while (pos < end) {
            int b = data[pos++] & 0xFF;
            result |= ((long) (b & 0x7F)) << shift;
            if ((b & 0x80) == 0) {
                return new long[]{result, pos};
            }
            shift += 7;
            if (shift >= 64) {
                throw new IOException("Malformed varint");
            }
        }
        throw new IOException("Truncated varint");
    }

    private static byte[] slice(byte[] data, int off, int len) {
        byte[] out = new byte[len];
        System.arraycopy(data, off, out, 0, len);
        return out;
    }
}
