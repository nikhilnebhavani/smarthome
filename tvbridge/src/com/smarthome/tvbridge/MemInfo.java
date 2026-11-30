package com.smarthome.tvbridge;

import java.io.BufferedReader;
import java.io.FileReader;

/** Reads MemAvailable from /proc/meminfo (readable by any app). */
final class MemInfo {
    private MemInfo() { }

    /** @return available memory in kB, or -1 if it can't be read. */
    static long availableKb() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("MemAvailable:")) {
                    return Long.parseLong(line.replaceAll("[^0-9]", ""));
                }
            }
        } catch (Exception ignored) { }
        return -1;
    }
}
