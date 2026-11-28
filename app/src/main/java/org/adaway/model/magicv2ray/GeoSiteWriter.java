package org.adaway.model.magicv2ray;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collection;

/**
 * Writes a v2fly / Xray {@code geosite.dat} (protobuf {@code GeoSiteList}) with one entry, built on the device.
 * Hand-encoded, no protobuf dependency. Domains are written as {@code Domain{type=Full, value}}.
 */
public final class GeoSiteWriter {
    /** Name of the file sent to Magic V2Ray (its {@code assets} name) and used in {@code ext:<file>:<tag>}. */
    public static final String FILE_NAME = "geoadaway.dat";
    public static final String TAG = "adblock";

    private static final int TYPE_FULL = 3;

    private GeoSiteWriter() {
    }

    /** @return number of domains written */
    public static int write(File out, Collection<String> domains) throws IOException {
        byte[] tag = TAG.toUpperCase().getBytes(StandardCharsets.UTF_8);
        int size = 1 + varintSize(tag.length) + tag.length;
        int count = 0;
        for (String d : domains) {
            size += 1 + varintSize(domainSize(d)) + domainSize(d);
            count++;
        }
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 1 << 16)) {
            // GeoSiteList { entry(1) = GeoSite }
            os.write(0x0A);
            writeVarint(os, size);
            // GeoSite { country_code(1), domain(2)* }
            os.write(0x0A);
            writeVarint(os, tag.length);
            os.write(tag);
            for (String d : domains) {
                byte[] v = d.getBytes(StandardCharsets.UTF_8);
                os.write(0x12);
                writeVarint(os, domainSize(d));
                os.write(0x08);                 // Domain.type
                os.write(TYPE_FULL);
                os.write(0x12);                 // Domain.value
                writeVarint(os, v.length);
                os.write(v);
            }
        }
        return count;
    }

    private static int domainSize(String d) {
        int n = d.getBytes(StandardCharsets.UTF_8).length;
        return 2 + 1 + varintSize(n) + n;
    }

    private static int varintSize(int v) {
        int n = 1;
        while ((v >>>= 7) != 0) n++;
        return n;
    }

    private static void writeVarint(OutputStream os, int v) throws IOException {
        while ((v & ~0x7F) != 0) {
            os.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        os.write(v);
    }
}
