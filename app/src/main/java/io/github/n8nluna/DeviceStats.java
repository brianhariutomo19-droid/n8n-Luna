package io.github.n8nluna;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.StatFs;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.Locale;

/** Data HP untuk panel Pantau HP, hanya yang boleh dibaca aplikasi tanpa root. */
final class DeviceStats {
    private DeviceStats() {
    }

    static String read(Context context) {
        JSONArray cards = new JSONArray();
        try {
            battery(context, cards);
            memory(context, cards);
            cpu(cards);
            gpu(cards);
            StatFs disk = new StatFs(context.getFilesDir().getPath());
            long total = disk.getTotalBytes();
            long used = total - disk.getAvailableBytes();
            card(cards, "Penyimpanan", percent(used, total),
                    "Terpakai", gb(used), "Kosong", gb(total - used), "Total", gb(total));
            long up = SystemClock.elapsedRealtime() / 60000;
            card(cards, "Perangkat", -1,
                    "Model", Build.MANUFACTURER + " " + Build.MODEL,
                    "Android", Build.VERSION.RELEASE,
                    "Menyala", up / 60 + " jam " + up % 60 + " menit");
        } catch (JSONException e) {
            return "[]";
        }
        return cards.toString();
    }

    private static void battery(Context context, JSONArray cards) throws JSONException {
        Intent b = context.registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b == null) return;
        int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100
                / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
        int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
        card(cards, "Baterai", level,
                "Isi", level + "%",
                "Status", status == BatteryManager.BATTERY_STATUS_CHARGING ? "Mengisi"
                        : status == BatteryManager.BATTERY_STATUS_FULL ? "Penuh" : "Dipakai",
                "Suhu", b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0 + " \u00b0C",
                "Tegangan", b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) + " mV");
    }

    private static void memory(Context context, JSONArray cards) throws JSONException {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        context.getSystemService(ActivityManager.class).getMemoryInfo(m);
        long used = m.totalMem - m.availMem;
        card(cards, "RAM", percent(used, m.totalMem),
                "Terpakai", gb(used), "Tersedia", gb(m.availMem), "Total", gb(m.totalMem),
                "Dipakai aplikasi ini + n8n", gb(ownMemory()));
    }

    /** Jumlah RSS semua proses milik aplikasi; memori bersama ikut terhitung. */
    private static long ownMemory() {
        long pages = 0;
        File[] entries = new File("/proc").listFiles();
        if (entries == null) return 0;
        for (File entry : entries) {
            if (!entry.getName().matches("\\d+")) continue;
            try {
                if (Os.stat(entry.getPath()).st_uid != android.os.Process.myUid()) continue;
            } catch (android.system.ErrnoException e) {
                continue;
            }
            String statm = line(entry.getPath() + "/statm");
            if (statm != null) pages += Long.parseLong(statm.split(" ")[1]);
        }
        return pages * Os.sysconf(OsConstants._SC_PAGESIZE);
    }

    private static void cpu(JSONArray cards) throws JSONException {
        int cores = Runtime.getRuntime().availableProcessors();
        JSONArray rows = new JSONArray().put(row("Jumlah inti", String.valueOf(cores)));
        long now = 0;
        long max = 0;
        for (int i = 0; i < 16; i++) {
            String dir = "/sys/devices/system/cpu/cpu" + i + "/cpufreq/";
            String cur = line(dir + "scaling_cur_freq");
            String top = line(dir + "cpuinfo_max_freq");
            if (cur == null || top == null) continue;
            long c = Long.parseLong(cur.trim());
            long t = Long.parseLong(top.trim());
            now += c;
            max += t;
            rows.put(row("Inti " + i, c / 1000 + " / " + t / 1000 + " MHz"));
        }
        // Android tidak mengizinkan aplikasi membaca persentase pemakaian CPU.
        cards.put(new JSONObject().put("judul", "CPU (kecepatan saat ini)")
                .put("persen", max == 0 ? -1 : percent(now, max)).put("baris", rows));
    }

    private static void gpu(JSONArray cards) throws JSONException {
        String load = line("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage");
        if (load == null) load = line("/sys/kernel/ged/hal/gpu_utilization");
        card(cards, "GPU", -1, "Pemakaian",
                load == null ? "tidak bisa dibaca tanpa root" : load.trim());
    }

    private static String line(String path) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            return r.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    private static int percent(long part, long total) {
        return total <= 0 ? -1 : (int) (part * 100 / total);
    }

    private static String gb(long bytes) {
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }

    private static JSONArray row(String name, String value) {
        return new JSONArray().put(name).put(value);
    }

    private static void card(JSONArray cards, String title, int percent, String... pairs)
            throws JSONException {
        JSONArray rows = new JSONArray();
        for (int i = 0; i < pairs.length; i += 2) rows.put(row(pairs[i], pairs[i + 1]));
        cards.put(new JSONObject().put("judul", title).put("persen", percent).put("baris", rows));
    }
}
