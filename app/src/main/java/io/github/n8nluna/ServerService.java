package io.github.n8nluna;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TimeZone;

/** Memasang Ubuntu, Node.js, dan n8n, lalu menjalankannya di 127.0.0.1. */
public class ServerService extends Service {
    static final int PORT = 5678;
    static volatile String status = "Menyiapkan...";
    static volatile boolean ready;

    private static final ArrayDeque<String> LOG = new ArrayDeque<>();

    private Thread worker;
    private volatile Process process;
    private volatile boolean stopped;
    private PowerManager.WakeLock wakeLock;
    private File rootfs;

    static String log() {
        synchronized (LOG) {
            return String.join("\n", LOG);
        }
    }

    private static void addLog(String line) {
        synchronized (LOG) {
            LOG.add(line);
            while (LOG.size() > 3000) LOG.remove();
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(1, notification());
        if (intent != null && "restart".equals(intent.getAction())
                && worker != null && worker.isAlive()) {
            Thread old = worker;
            stopped = true;
            ready = false;
            status = "Menyalakan ulang n8n...";
            old.interrupt();
            if (process != null) process.destroy();
            worker = new Thread(() -> {
                try {
                    old.join();
                } catch (InterruptedException e) {
                    return;
                }
                stopped = false;
                runAll();
            });
            worker.start();
        } else if (worker == null || !worker.isAlive()) {
            stopped = false;
            worker = new Thread(this::runAll);
            worker.start();
        }
        // Kalau Android mematikan layanan, nyalakan lagi agar jadwal workflow tetap jalan.
        return START_STICKY;
    }

    private Notification notification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                "server", "Server Luna Agents", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, ServerService.class).setAction("stop"),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent settings = PendingIntent.getActivity(this, 2,
                new Intent(this, MainActivity.class).setAction("settings"),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "server")
                .setSmallIcon(R.drawable.icon)
                .setContentTitle("Luna Agents berjalan")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Matikan", stop).build())
                .addAction(new Notification.Action.Builder(null, "Pengaturan", settings).build())
                .build();
    }

    private void runAll() {
        try {
            // Tanpa batas waktu: workflow terjadwal harus jalan saat layar mati.
            wakeLock = getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "n8nluna:server");
            wakeLock.acquire();
            rootfs = new File(getFilesDir(), "rootfs");
            killLeftovers();
            prepareLibs();
            install();
            installFfmpeg();
            serve();
        } catch (Exception e) {
            if (!stopped) {
                status = "Gagal: " + e.getMessage() + "\n\n" + errors(10)
                        + "\n\nKetuk untuk mencoba lagi.";
            }
        } finally {
            ready = false;
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        }
    }

    private static String lastLines(int count) {
        String[] lines = log().split("\n");
        int from = Math.max(0, lines.length - count);
        return String.join("\n", Arrays.copyOfRange(lines, from, lines.length));
    }

    /** n8n lama bisa tetap hidup setelah aplikasi di-update dan masih memegang port. */
    private static void killLeftovers() {
        File[] entries = new File("/proc").listFiles();
        if (entries == null) return;
        for (File entry : entries) {
            try {
                int pid = Integer.parseInt(entry.getName());
                // Hanya proses milik aplikasi ini sendiri.
                if (pid == android.os.Process.myPid()
                        || android.system.Os.stat(entry.getPath()).st_uid
                                != android.os.Process.myUid()) {
                    continue;
                }
                android.os.Process.killProcess(pid);
            } catch (NumberFormatException | android.system.ErrnoException ignored) {
                // Bukan folder proses, atau prosesnya sudah selesai.
            }
        }
    }

    private void prepareLibs() throws IOException {
        File lib = new File(getFilesDir(), "lib");
        lib.mkdirs();
        new File(getCacheDir(), "proot").mkdirs();
        Files.copy(new File(nativeDir(), "libtalloc.so").toPath(),
                new File(lib, "libtalloc.so.2").toPath(),
                StandardCopyOption.REPLACE_EXISTING);
    }

    private String nativeDir() {
        return getApplicationInfo().nativeLibraryDir;
    }

    private ProcessBuilder proot(List<String> args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(nativeDir() + "/libproot.so");
        cmd.addAll(args);
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        env.put("LD_LIBRARY_PATH", new File(getFilesDir(), "lib") + ":" + nativeDir());
        env.put("PROOT_LOADER", nativeDir() + "/libproot_loader.so");
        env.put("PROOT_TMP_DIR", new File(getCacheDir(), "proot").getPath());
        return pb;
    }

    private ProcessBuilder guest(String script) {
        // Data n8n disimpan di luar rootfs, jadi aman kalau pemasangan diulang.
        File data = new File(getFilesDir(), "n8n-data");
        data.mkdirs();
        new File(rootfs, "root/.n8n").mkdirs();
        return proot(Arrays.asList(
                "--kill-on-exit", "--link2symlink", "-0", "-r", rootfs.getPath(),
                "-b", "/dev", "-b", "/proc", "-b", "/sys",
                "-b", data.getPath() + ":/root/.n8n",
                "-w", "/root",
                "/usr/bin/env", "-u", "LD_LIBRARY_PATH",
                "HOME=/root", "TMPDIR=/tmp", "LANG=C.UTF-8",
                "PATH=/opt/node/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                "/bin/sh", "-c", script));
    }

    /** Jalankan sampai selesai, simpan keluarannya, kembalikan kode keluar. */
    private int run(ProcessBuilder pb, String label) throws Exception {
        if (stopped) throw new InterruptedException();
        long start = System.currentTimeMillis();
        Process p = pb.start();
        process = p;
        // Hitung waktu tetap jalan walau tidak ada keluaran baru.
        String[] last = {""};
        if (label != null) {
            new Thread(() -> {
                while (p.isAlive() && !stopped) {
                    long sec = (System.currentTimeMillis() - start) / 1000;
                    status = label + "\nSudah " + sec / 60 + " menit " + sec % 60
                            + " detik\n\n" + last[0];
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }).start();
        }
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                addLog(line);
                last[0] = line;
            }
        }
        return p.waitFor();
    }

    /** Baris error pertama lebih berguna daripada baris terakhir. */
    private static String errors(int count) {
        StringBuilder out = new StringBuilder();
        for (String line : log().split("\n")) {
            if (count > 0 && (line.contains("gyp ERR") || line.startsWith("npm error")
                    || line.startsWith("E: ") || line.contains("Error:"))) {
                out.append(line).append('\n');
                count--;
            }
        }
        return out.length() > 0 ? out.toString() : lastLines(8);
    }

    private void install() throws Exception {
        File installed = new File(getFilesDir(), "installed");
        if (installed.exists()) return;

        Properties src = new Properties();
        try (InputStream in = getAssets().open("sources.properties")) {
            src.load(in);
        }

        File base = new File(getFilesDir(), "base");
        if (!base.exists()) {
            // Buang sisa pemasangan yang gagal. rm tidak mengikuti symlink.
            run(new ProcessBuilder("/system/bin/rm", "-rf", rootfs.getPath())
                    .redirectErrorStream(true), null);
            rootfs.mkdirs();
            extract("Ubuntu", src.getProperty("ubuntu.url"),
                    src.getProperty("ubuntu.sha256"), rootfs);
            File opt = new File(rootfs, "opt");
            opt.mkdirs();
            extract("Node.js", src.getProperty("node.url"),
                    src.getProperty("node.sha256"), opt);
            File[] found = opt.listFiles((dir, name) -> name.startsWith("node-v"));
            if (found == null || found.length != 1
                    || !found[0].renameTo(new File(opt, "node"))) {
                throw new IOException("Folder Node.js tidak ditemukan");
            }
            write(new File(rootfs, "etc/resolv.conf"),
                    "nameserver 1.1.1.1\nnameserver 8.8.8.8\n");
            write(new File(rootfs, "etc/hosts"), "127.0.0.1 localhost\n");
            write(new File(rootfs, "etc/apt/apt.conf.d/99n8n"),
                    "APT::Sandbox::User \"root\";\n");
            base.createNewFile();
        }

        if (run(guest("apt-get update && DEBIAN_FRONTEND=noninteractive "
                + "apt-get install -y ca-certificates python3 python3-setuptools make g++ git"),
                "Memasang paket pendukung...") != 0) {
            throw new IOException("Paket pendukung gagal dipasang");
        }
        // Unduhan yang sudah selesai tersimpan di cache npm, jadi percobaan ulang melanjutkannya.
        String npm = "npm install -g n8n@2 --no-audit --no-fund --loglevel http "
                + "--prefer-offline --maxsockets 4 --fetch-retries 6 "
                + "--fetch-retry-mintimeout 20000 --fetch-timeout 600000 "
                + "&& test -e /opt/node/bin/n8n";
        int tries = 5;
        for (int i = 1; run(guest(npm), "Memasang n8n (percobaan " + i + " dari " + tries
                + ", jangan tutup aplikasi)...") != 0; i++) {
            if (i == tries) throw new IOException("n8n gagal dipasang");
            status = "Pemasangan terputus, mencoba lagi sebentar lagi...";
            Thread.sleep(30000);
        }
        installed.createNewFile();
    }

    /** Dipisah dari install() supaya pemasangan lama juga mendapat FFmpeg. */
    private void installFfmpeg() throws Exception {
        if (new File(rootfs, "usr/bin/ffmpeg").exists()) return;
        // Kalau gagal, n8n tetap dinyalakan dan dicoba lagi lain kali.
        run(guest("apt-get update && DEBIAN_FRONTEND=noninteractive "
                + "apt-get install -y ffmpeg"), "Memasang FFmpeg...");
    }

    private void extract(String name, String url, String sha256, File dest)
            throws Exception {
        File file = new File(getCacheDir(), name + ".tar.gz");
        download(name, url, sha256, file);
        status = "Mengekstrak " + name + "...";
        // Hasil diperiksa lewat langkah berikutnya, karena tar bisa mengeluh soal hal kecil.
        run(proot(Arrays.asList("--link2symlink", "-0", "/system/bin/tar",
                "-xzf", file.getPath(), "-C", dest.getPath())), null);
        file.delete();
    }

    private void download(String name, String url, String sha256, File out) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(30000);
        c.setReadTimeout(60000);
        if (c.getResponseCode() != 200) {
            throw new IOException("Unduhan " + name + " gagal: HTTP " + c.getResponseCode());
        }
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        long total = c.getContentLengthLong();
        long got = 0;
        try (InputStream in = c.getInputStream(); OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (stopped) throw new InterruptedException();
                os.write(buf, 0, n);
                md.update(buf, 0, n);
                got += n;
                status = "Mengunduh " + name + ": " + (got >> 20) + " / " + (total >> 20) + " MB";
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format("%02x", b & 0xff));
        if (!hex.toString().equalsIgnoreCase(sha256)) {
            out.delete();
            throw new IOException("Checksum " + name + " tidak cocok");
        }
    }

    private void serve() throws Exception {
        // Port tetap, supaya alamat OAuth dan webhook tidak berubah.
        // n8n lama butuh waktu untuk mati saat dinyalakan ulang, jadi tunggu sampai 60 detik.
        for (int i = 0; ; i++) {
            try (ServerSocket s = new ServerSocket(PORT, 1,
                    InetAddress.getByName("127.0.0.1"))) {
                break;
            } catch (IOException e) {
                if (i == 60) {
                    throw new IOException("Port " + PORT + " sedang dipakai. "
                            + "Paksa berhenti aplikasi ini, atau matikan n8n di Termux.");
                }
                status = "Menunggu n8n yang lama berhenti...";
                Thread.sleep(1000);
            }
        }
        try (InputStream in = getAssets().open("netfix.js")) {
            Files.copy(in, new File(rootfs, "opt/netfix.js").toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        status = "Menyalakan n8n...";
        String zone = TimeZone.getDefault().getID();
        ProcessBuilder pb = guest("exec n8n start");
        Map<String, String> env = pb.environment();
        env.put("N8N_PORT", String.valueOf(PORT));
        env.put("N8N_LISTEN_ADDRESS", "127.0.0.1");
        env.put("N8N_SECURE_COOKIE", "false");
        env.put("N8N_ENFORCE_SETTINGS_FILE_PERMISSIONS", "false");
        env.put("GENERIC_TIMEZONE", zone);
        env.put("TZ", zone);
        env.put("NODE_OPTIONS", "--require /opt/netfix.js");
        // Aktifkan node Execute Command (dipakai untuk menjalankan FFmpeg).
        env.put("NODES_EXCLUDE", "[]");

        // Alamat tunnel, supaya OAuth dan webhook tidak menunjuk ke localhost.
        String url = getSharedPreferences("server", MODE_PRIVATE).getString("url", "");
        if (!url.isEmpty()) {
            env.put("N8N_EDITOR_BASE_URL", url);
            env.put("WEBHOOK_URL", url);
            env.put("N8N_PROXY_HOPS", "1");
        }

        Process p = pb.start();
        process = p;
        new Thread(() -> waitReady(p)).start();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                addLog(line);
                if (!ready) status = "Menyalakan n8n...\n\n" + line;
            }
        }
        throw new IOException("Server berhenti (kode " + p.waitFor() + ")");
    }

    private void waitReady(Process p) {
        while (p.isAlive() && !ready) {
            try {
                Thread.sleep(1000);
                HttpURLConnection c = (HttpURLConnection) new URL(
                        "http://127.0.0.1:" + PORT + "/healthz/readiness").openConnection();
                c.setConnectTimeout(1000);
                c.setReadTimeout(2000);
                if (c.getResponseCode() == 200) ready = true;
                c.disconnect();
            } catch (Exception ignored) {
                // Server belum siap.
            }
        }
    }

    private static void write(File file, String text) throws IOException {
        file.getParentFile().mkdirs();
        Files.deleteIfExists(file.toPath());
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public void onDestroy() {
        stopped = true;
        ready = false;
        status = "Server dimatikan. Ketuk untuk menyalakan.";
        if (worker != null) worker.interrupt();
        if (process != null) process.destroy();
        super.onDestroy();
    }
}
