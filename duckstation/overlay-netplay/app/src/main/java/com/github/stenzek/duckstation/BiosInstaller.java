package com.github.stenzek.duckstation;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Imports only the first valid 512 KB BIOS image in the shared BIOS pack —
 *  single-BIOS policy so every device runs the exact same BIOS. */
public class BiosInstaller {
    public static class Result {
        public final int imported;
        public final int skipped;

        Result(int imported, int skipped) {
            this.imported = imported;
            this.skipped = skipped;
        }
    }

    public static Result install(File zipFile) throws Exception {
        if (!AndroidHostInterface.hasInstance())
            throw new Exception("DuckStation host interface is not ready");

        ZipFile zip = new ZipFile(zipFile);
        int imported = 0;
        int skipped = 0;
        try {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory())
                    continue;
                byte[] bytes;
                InputStream stream = zip.getInputStream(entry);
                try {
                    ByteArrayOutputStream output = new ByteArrayOutputStream();
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = stream.read(buffer)) > 0)
                        output.write(buffer, 0, read);
                    bytes = output.toByteArray();
                } finally {
                    stream.close();
                }

                // Single-BIOS policy: import only the FIRST valid 512 KB image
                // in the pack — every other image is ignored so all devices
                // always end up with the exact same BIOS.
                if (bytes.length != 512 * 1024 || imported > 0) {
                    skipped++;
                    continue;
                }
                // Returns null for invalid or already-imported images; that is fine.
                if (AndroidHostInterface.getInstance().importBIOSImage(bytes) != null)
                    imported++;
                else
                    skipped++;
            }
        } finally {
            zip.close();
        }
        return new Result(imported, skipped);
    }
}
