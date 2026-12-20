package com.github.stenzek.duckstation;

import java.math.BigInteger;

/** Numeric releases only. Missing trailing components count as zero. */
final class UpdateVersion {
    private UpdateVersion() {}

    static boolean isNewer(String offered, String installed) {
        String[] next = parts(offered);
        String[] current = parts(installed);
        if (next == null || current == null) return false;
        for (int i = 0; i < Math.max(next.length, current.length); i++) {
            BigInteger a = i < next.length ? new BigInteger(next[i]) : BigInteger.ZERO;
            BigInteger b = i < current.length ? new BigInteger(current[i]) : BigInteger.ZERO;
            int order = a.compareTo(b);
            if (order != 0) return order > 0;
        }
        return false;
    }

    private static String[] parts(String value) {
        if (value == null || value.length() > 128) return null;
        String version = value.trim().replaceFirst("^[vV]", "").replace('٫', '.');
        String[] parts = version.split("\\.", -1);
        for (String part : parts) {
            if (part.isEmpty()) return null;
            for (int i = 0; i < part.length(); i++)
                if (Character.digit(part.charAt(i), 10) < 0) return null;
        }
        return parts;
    }
}
