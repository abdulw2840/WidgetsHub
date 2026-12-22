package com.widgetshub.app.root;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;
import android.provider.Settings;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import com.topjohnwu.superuser.ipc.RootService;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.chickenhook.restrictionbypass.RestrictionBypass;

/**
 * UID-0 RootService providing explicit, strictly scoped privileged actions for WidgetsHub:
 * 1) AudioManager / IAudioService#setRingerModeInternal (Silent without DND)
 * 2) Time-bounded safe junk/cache cleanup + background process trim + VM drop_caches
 * 3) Read-only SoC thermal & CPU clock telemetry from /sys
 * 4) Allowlisted system int settings ("accelerometer_rotation", "screen_off_timeout")
 */
public class RootRingerService extends RootService {

    public static final String KEY_FREED_CACHE_BYTES = "freed_cache_bytes";
    public static final String KEY_FREED_RAM_KB = "freed_ram_kb";
    public static final String KEY_RAM_TOTAL_KB = "ram_total_kb";
    public static final String KEY_RAM_AVAIL_AFTER_KB = "ram_avail_after_kb";
    public static final String KEY_KILLED_PROCESSES = "killed_processes";

    public static final String KEY_CPU_MAX_MHZ = "cpu_max_mhz";
    public static final String KEY_CPU_AVG_MHZ = "cpu_avg_mhz";
    public static final String KEY_CPU_CORES = "cpu_cores";
    public static final String KEY_SOC_TEMP_C = "soc_temp_c";

    private static final int MAX_DIR_DEPTH = 4;
    private static final int MAX_FILES_SCANNED = 5000;

    @Override
    public IBinder onBind(@NonNull Intent intent) {
        return new BinderImpl(this);
    }

    private static final class BinderImpl extends IRootRingerService.Stub {
        private final Context mContext;

        BinderImpl(Context context) {
            mContext = context;
        }

        private static Method findMethod(
                Class<?> targetClass, String name, Class<?>... parameterTypes) {
            try {
                return targetClass.getMethod(name, parameterTypes);
            } catch (Throwable ignored) {
            }
            try {
                Method method =
                        RestrictionBypass.getDeclaredMethod(targetClass, name, parameterTypes);
                method.setAccessible(true);
                return method;
            } catch (Throwable ignored) {
            }
            return null;
        }

        @Override
        public boolean setRingerModeInternal(int mode) {
            try {
                AudioManager audioManager = mContext.getSystemService(AudioManager.class);
                if (audioManager == null) {
                    audioManager = ContextCompat.getSystemService(mContext, AudioManager.class);
                }
                if (audioManager != null) {
                    Method setInternal =
                            findMethod(AudioManager.class, "setRingerModeInternal", int.class);
                    if (setInternal != null) {
                        setInternal.invoke(audioManager, mode);
                        if (audioManager.getRingerMode() == mode) {
                            return true;
                        }
                        SystemClock.sleep(25L);
                        if (audioManager.getRingerMode() == mode) {
                            return true;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            try {
                Class<?> smClass = Class.forName("android.os.ServiceManager");
                Method getService = findMethod(smClass, "getService", String.class);
                IBinder audioBinder = getService != null
                        ? (IBinder) getService.invoke(null, Context.AUDIO_SERVICE)
                        : null;
                if (audioBinder != null) {
                    Class<?> stubClass = Class.forName("android.media.IAudioService$Stub");
                    Method asInterface = findMethod(stubClass, "asInterface", IBinder.class);
                    Object audioService = asInterface != null
                            ? asInterface.invoke(null, audioBinder)
                            : null;
                    Method setInternal = audioService != null
                            ? findMethod(
                                    audioService.getClass(),
                                    "setRingerModeInternal",
                                    int.class,
                                    String.class)
                            : null;
                    if (setInternal != null) {
                        String[] callers = {
                            "android", "com.android.shell", mContext.getPackageName(),
                        };
                        for (String caller : callers) {
                            try {
                                setInternal.invoke(audioService, mode, caller);
                                AudioManager am =
                                        ContextCompat.getSystemService(
                                                mContext, AudioManager.class);
                                if (am == null || am.getRingerMode() == mode) {
                                    return true;
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            return false;
        }

        @Override
        public Bundle cleanJunkAndBoost() {
            long[] memBefore = readMemInfoKb();
            long freedCacheBytes = 0L;

            // 1. Bounded system package cache trim
            runShellCmd("pm trim-caches 999999999999", 1800L);

            // 2. Time-budgeted safe app/cache directory cleanup (never touches DBs/prefs/auth)
            String ownPkg = mContext.getPackageName();
            long deadlineMs = SystemClock.elapsedRealtime() + 1700L;
            int[] scannedCounter = new int[] {0};
            freedCacheBytes += cleanAppCachesInRoot(
                    new File("/data/user/0"), ownPkg, deadlineMs, scannedCounter);
            freedCacheBytes += cleanAppCachesInRoot(
                    new File("/data/user_de/0"), ownPkg, deadlineMs, scannedCounter);
            File extDataDir = new File("/data/media/0/Android/data");
            if (!extDataDir.isDirectory()) {
                extDataDir = new File("/sdcard/Android/data");
            }
            freedCacheBytes += cleanAppCachesInRoot(extDataDir, ownPkg, deadlineMs, scannedCounter);
            if (SystemClock.elapsedRealtime() < deadlineMs) {
                freedCacheBytes += deleteChildrenSafe(
                        new File("/data/tombstones"), deadlineMs, scannedCounter, 0);
                freedCacheBytes += deleteChildrenSafe(
                        new File("/data/anr"), deadlineMs, scannedCounter, 0);
            }

            // 3. Kill cached background processes cleanly & drop kernel page/slab caches
            int cachedBefore = countCachedProcsDirect();
            runShellCmd("am kill-all", 1200L);
            runShellCmd("sync", 800L);
            writeProcDropCaches();
            int cachedAfter = countCachedProcsDirect();
            int killedCount = Math.max(0, cachedBefore - cachedAfter);

            long[] memAfter = readMemInfoKb();
            long freedRamKb = Math.max(0L, memAfter[1] - memBefore[1]);

            Bundle result = new Bundle();
            result.putLong(KEY_FREED_CACHE_BYTES, freedCacheBytes);
            result.putLong(KEY_FREED_RAM_KB, freedRamKb);
            result.putLong(KEY_RAM_TOTAL_KB, memAfter[0]);
            result.putLong(KEY_RAM_AVAIL_AFTER_KB, memAfter[1]);
            result.putInt(KEY_KILLED_PROCESSES, killedCount);
            return result;
        }

        @Override
        public Bundle readHardwareVitals() {
            int maxKhz = 0;
            long sumKhz = 0L;
            int coreCount = 0;
            File cpuDir = new File("/sys/devices/system/cpu");
            File[] children = cpuDir.listFiles();
            if (children != null) {
                for (File f : children) {
                    String name = f.getName();
                    if (!name.startsWith("cpu") || name.length() <= 3) continue;
                    char c3 = name.charAt(3);
                    if (c3 < '0' || c3 > '9') continue;
                    int curKhz = readIntFile(new File(f, "cpufreq/scaling_cur_freq"), -1);
                    if (curKhz > 0) {
                        coreCount++;
                        sumKhz += curKhz;
                        if (curKhz > maxKhz) maxKhz = curKhz;
                    }
                }
            }

            float bestSocTempC = Float.NaN;
            File thermalRoot = new File("/sys/class/thermal");
            File[] zones = thermalRoot.listFiles();
            if (zones != null) {
                for (File z : zones) {
                    if (!z.getName().startsWith("thermal_zone")) continue;
                    String type = readFirstLine(new File(z, "type")).toLowerCase(Locale.US);
                    if (type.isEmpty()) continue;
                    boolean isSoc = type.contains("cpu")
                            || type.contains("soc")
                            || type.contains("tsens")
                            || type.contains("ap")
                            || type.contains("skin");
                    if (!isSoc) continue;
                    int raw = readIntFile(new File(z, "temp"), Integer.MIN_VALUE);
                    if (raw == Integer.MIN_VALUE) continue;
                    float degC;
                    if (raw > 1000) {
                        degC = raw / 1000f;
                    } else if (raw > 150) {
                        degC = raw / 10f;
                    } else {
                        degC = (float) raw;
                    }
                    if (degC > 10f && degC < 120f) {
                        if (Float.isNaN(bestSocTempC) || degC > bestSocTempC) {
                            bestSocTempC = degC;
                        }
                    }
                }
            }

            Bundle b = new Bundle();
            b.putInt(KEY_CPU_MAX_MHZ, maxKhz / 1000);
            b.putInt(KEY_CPU_AVG_MHZ, coreCount > 0 ? (int) (sumKhz / coreCount / 1000L) : 0);
            b.putInt(KEY_CPU_CORES, coreCount);
            if (!Float.isNaN(bestSocTempC)) {
                b.putFloat(KEY_SOC_TEMP_C, bestSocTempC);
            }
            return b;
        }

        @Override
        public boolean setSystemIntSetting(String key, int value) {
            if ("accelerometer_rotation".equals(key)) {
                int clamped = value == 0 ? 0 : 1;
                try {
                    if (Settings.System.putInt(
                            mContext.getContentResolver(), key, clamped)) {
                        return true;
                    }
                } catch (Throwable ignored) {
                }
                return runShellCmd("settings put system accelerometer_rotation " + clamped, 1200L);
            }
            if ("screen_off_timeout".equals(key)) {
                int clamped = Math.max(15_000, Math.min(1_800_000, value));
                try {
                    if (Settings.System.putInt(
                            mContext.getContentResolver(), key, clamped)) {
                        return true;
                    }
                } catch (Throwable ignored) {
                }
                return runShellCmd("settings put system screen_off_timeout " + clamped, 1200L);
            }
            return false;
        }

        private int countCachedProcsDirect() {
            int count = 0;
            File proc = new File("/proc");
            String[] entries = proc.list();
            if (entries == null) return 0;
            for (String entry : entries) {
                if (entry.isEmpty() || entry.charAt(0) < '0' || entry.charAt(0) > '9') continue;
                int score = readIntFile(new File(proc, entry + "/oom_score_adj"), -1);
                if (score >= 500) count++;
            }
            return count;
        }

        private boolean runShellCmd(String cmd, long timeoutMs) {
            Process p = null;
            try {
                ProcessBuilder pb = new ProcessBuilder("sh", "-c", cmd);
                pb.redirectErrorStream(true);
                p = pb.start();
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(p.getInputStream()))) {
                    while (br.readLine() != null) {
                        // Drain combined output so buffer never fills or deadlocks
                    }
                }
                if (p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                    return p.exitValue() == 0;
                }
            } catch (Throwable ignored) {
            } finally {
                if (p != null && p.isAlive()) {
                    p.destroyForcibly();
                }
            }
            return false;
        }

        private void writeProcDropCaches() {
            try (FileOutputStream fos = new FileOutputStream("/proc/sys/vm/drop_caches")) {
                fos.write('3');
                fos.flush();
            } catch (Throwable ignored) {
            }
        }

        private long cleanAppCachesInRoot(
                File baseDir, String ownPkg, long deadlineMs, int[] scannedCounter) {
            if (!baseDir.isDirectory()
                    || SystemClock.elapsedRealtime() >= deadlineMs
                    || scannedCounter[0] >= MAX_FILES_SCANNED) {
                return 0L;
            }
            File[] pkgs = baseDir.listFiles();
            if (pkgs == null) return 0L;
            long freed = 0L;
            for (File pkgDir : pkgs) {
                if (SystemClock.elapsedRealtime() >= deadlineMs
                        || scannedCounter[0] >= MAX_FILES_SCANNED) {
                    break;
                }
                String name = pkgDir.getName();
                if (name.equals(ownPkg)
                        || name.startsWith("me.weishu")
                        || name.startsWith("com.topjohnwu")) {
                    continue;
                }
                freed += deleteChildrenSafe(
                        new File(pkgDir, "cache"), deadlineMs, scannedCounter, 0);
                freed += deleteChildrenSafe(
                        new File(pkgDir, "code_cache"), deadlineMs, scannedCounter, 0);
            }
            return freed;
        }

        private long deleteChildrenSafe(
                File dir, long deadlineMs, int[] scannedCounter, int depth) {
            if (dir == null
                    || !dir.isDirectory()
                    || depth > MAX_DIR_DEPTH
                    || SystemClock.elapsedRealtime() >= deadlineMs
                    || scannedCounter[0] >= MAX_FILES_SCANNED) {
                return 0L;
            }
            File[] children = dir.listFiles();
            if (children == null) return 0L;
            long freed = 0L;
            long cutoff = System.currentTimeMillis() - 15_000L;
            for (File child : children) {
                if (SystemClock.elapsedRealtime() >= deadlineMs
                        || scannedCounter[0] >= MAX_FILES_SCANNED) {
                    break;
                }
                scannedCounter[0]++;
                String n = child.getName();
                if (".nomedia".equals(n)) continue;
                try {
                    if (Files.isSymbolicLink(child.toPath())) continue;
                } catch (Throwable ignored) {
                    continue;
                }
                if (child.isDirectory()) {
                    freed += deleteChildrenSafe(child, deadlineMs, scannedCounter, depth + 1);
                    String[] remaining = child.list();
                    if (remaining != null && remaining.length == 0) {
                        child.delete();
                    }
                } else if (child.lastModified() <= cutoff) {
                    long len = child.length();
                    if (child.delete()) freed += len;
                }
            }
            return freed;
        }

        private int readIntFile(File file, int fallback) {
            String line = readFirstLine(file);
            if (line.isEmpty()) return fallback;
            try {
                return Integer.parseInt(line);
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        private String readFirstLine(File file) {
            if (!file.canRead()) return "";
            try (BufferedReader br = new BufferedReader(new FileReader(file))) {
                String line = br.readLine();
                return line != null ? line.trim() : "";
            } catch (Throwable ignored) {
                return "";
            }
        }

        private long[] readMemInfoKb() {
            long total = 0L;
            long avail = 0L;
            try (BufferedReader br = new BufferedReader(new FileReader("/proc/meminfo"))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("MemTotal:")) {
                        total = parseKb(line);
                    } else if (line.startsWith("MemAvailable:")) {
                        avail = parseKb(line);
                    }
                    if (total > 0 && avail > 0) break;
                }
            } catch (Throwable ignored) {
            }
            return new long[] {total, avail};
        }

        private long parseKb(String line) {
            String digits = line.replaceAll("[^0-9]", "");
            if (digits.isEmpty()) return 0L;
            try {
                return Long.parseLong(digits);
            } catch (NumberFormatException e) {
                return 0L;
            }
        }
    }
}
