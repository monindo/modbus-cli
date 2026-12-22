package com.monindo.protocol.modbus.cli.tls;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * The few DER encodings (ITU-T X.690) that an X.509 certificate needs. Each method gives the complete encoding of one
 * element: tag, length and contents. Not for reading DER.
 */
final class Der {

    private static final DateTimeFormatter UTC_TIME = DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'");
    private static final DateTimeFormatter GENERALIZED_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss'Z'");

    private Der() {
    }

    /** An element: the tag, the length in its definite form, then the contents. */
    static byte[] tlv(int tag, byte[]... parts) {
        ByteArrayOutputStream contents = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            contents.writeBytes(p);
        }
        byte[] c = contents.toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream(c.length + 6);
        out.write(tag);
        if (c.length < 0x80) {
            out.write(c.length);
        } else {
            int n = 0;
            for (int len = c.length; len > 0; len >>>= 8) {
                n++;
            }
            out.write(0x80 | n);
            for (int i = n - 1; i >= 0; i--) {
                out.write(c.length >>> (8 * i));
            }
        }
        out.writeBytes(c);
        return out.toByteArray();
    }

    /** A SEQUENCE of elements. */
    static byte[] sequence(byte[]... parts) {
        return tlv(0x30, parts);
    }

    /** A SET of one element. */
    static byte[] set(byte[] part) {
        return tlv(0x31, part);
    }

    /** An INTEGER. */
    static byte[] integer(BigInteger value) {
        return tlv(0x02, value.toByteArray());
    }

    /** A BOOLEAN. */
    static byte[] bool(boolean value) {
        return tlv(0x01, new byte[] {(byte) (value ? 0xff : 0)});
    }

    /** An OCTET STRING. */
    static byte[] octets(byte[] value) {
        return tlv(0x04, value);
    }

    /** A BIT STRING of whole octets. */
    static byte[] bits(byte[] value) {
        return bits(value, 0);
    }

    /** A BIT STRING whose last octet has {@code unused} bits that are not part of the value. */
    static byte[] bits(byte[] value, int unused) {
        return tlv(0x03, new byte[] {(byte) unused}, value);
    }

    /** A UTF8String. */
    static byte[] utf8(String value) {
        return tlv(0x0c, value.getBytes(StandardCharsets.UTF_8));
    }

    /** An OBJECT IDENTIFIER, from its dotted form such as {@code 2.5.4.3}. */
    static byte[] oid(String dotted) {
        String[] arcs = dotted.split("\\.");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        base128(out, Long.parseLong(arcs[0]) * 40 + Long.parseLong(arcs[1]));
        for (int i = 2; i < arcs.length; i++) {
            base128(out, Long.parseLong(arcs[i]));
        }
        return tlv(0x06, out.toByteArray());
    }

    private static void base128(ByteArrayOutputStream out, long value) {
        int groups = 1;
        for (long v = value >>> 7; v > 0; v >>>= 7) {
            groups++;
        }
        for (int i = groups - 1; i >= 0; i--) {
            int b = (int) (value >>> (7 * i)) & 0x7f;
            out.write(i == 0 ? b : b | 0x80);
        }
    }

    /** A time of a certificate: UTCTime before 2050, GeneralizedTime from 2050 (RFC 5280, 4.1.2.5). */
    static byte[] time(Instant t) {
        ZonedDateTime z = t.atZone(ZoneOffset.UTC).withNano(0);
        if (z.getYear() < 2050) {
            return tlv(0x17, UTC_TIME.format(z).getBytes(StandardCharsets.US_ASCII));
        }
        return tlv(0x18, GENERALIZED_TIME.format(z).getBytes(StandardCharsets.US_ASCII));
    }

    /** An explicit context tag {@code [n]} around an element. */
    static byte[] explicit(int n, byte[] element) {
        return tlv(0xa0 | n, element);
    }

    /** An implicit context tag {@code [n]} of a primitive value. */
    static byte[] implicit(int n, byte[] contents) {
        return tlv(0x80 | n, contents);
    }
}
