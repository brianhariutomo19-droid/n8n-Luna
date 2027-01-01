package io.github.n8nluna;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Build;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.UUID;

public class MainActivity extends Activity {
    private static final String URL_N8N = "http://localhost:" + ServerService.PORT;
    private static final int PICK_FILE = 2;
    private static final String[] DISPLAY_NAMES = {"Otomatis (ikut putaran HP)",
            "Lanskap kiri", "Lanskap kanan", "Potrait", "Potrait terbalik"};
    private static final int[] DISPLAY_MODES = {
            ActivityInfo.SCREEN_ORIENTATION_FULL_USER,
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT};

    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Hanya skrip yang disuntikkan aplikasi yang tahu token ini. */
    private final String token = UUID.randomUUID().toString();
    private WebView web;
    private TextView status;
    private boolean loaded;
    private TextView menu;
    private ValueCallback<Uri[]> fileCallback;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (ServerService.ready && !loaded) {
                loaded = true;
                web.loadUrl(URL_N8N);
                web.setVisibility(View.VISIBLE);
                status.setVisibility(View.GONE);
                showMenuButton();
            } else if (!ServerService.ready) {
                loaded = false;
                web.setVisibility(View.INVISIBLE);
                status.setVisibility(View.VISIBLE);
                status.setText(ServerService.status);
                showMenuButton();
            }
            handler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setRequestedOrientation(DISPLAY_MODES[displayMode()]);
        useCutout(getResources().getConfiguration());
        fullScreen();
        FrameLayout root = new FrameLayout(this);

        web = new WebView(this);
        web.setVisibility(View.INVISIBLE);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        web.addJavascriptInterface(new Bridge(), "N8nLuna");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                try (java.io.InputStream in = getAssets().open("menu.js")) {
                    view.evaluateJavascript(new java.util.Scanner(in, "UTF-8")
                            .useDelimiter("\\A").next().replace("__TOKEN__", token), null);
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String host = request.getUrl().getHost();
                if ("localhost".equals(host) || "127.0.0.1".equals(host)) return false;
                open(request.getUrl());
                return true;
            }
        });
        // Perlu untuk dialog konfirmasi dan impor file workflow.
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                    FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*");
                try {
                    startActivityForResult(pick, PICK_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });
        // Ekspor workflow berupa blob: baca isinya di halaman, lalu simpan ke folder Download.
        web.setDownloadListener((url, agent, disposition, mime, length) -> {
            if (!url.startsWith("blob:")) {
                open(Uri.parse(url));
                return;
            }
            web.evaluateJavascript("fetch('" + url.replace("'", "%27") + "')"
                    + ".then(r=>r.blob()).then(b=>{const f=new FileReader();"
                    + "f.onload=()=>N8nLuna.save('" + token + "',f.result.split(',')[1],b.type);"
                    + "f.readAsDataURL(b);})", null);
        });

        status = new TextView(this);
        status.setGravity(Gravity.CENTER);
        status.setPadding(48, 48, 48, 48);
        status.setOnClickListener(v -> startServer());

        // Hanya tampil di layar pemasangan; di n8n menunya ada di daftar Settings.
        menu = new TextView(this);
        menu.setText("\u2699 Pengaturan aplikasi");
        menu.setTextColor(0xffffffff);
        menu.setBackgroundColor(0xee171433);
        menu.setOnClickListener(v -> showMenu());
        int space = (int) (12 * getResources().getDisplayMetrics().density);
        menu.setPadding(space, space, space, space);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        corner.setMargins(0, 0, space, space);

        root.addView(web);
        root.addView(status);
        root.addView(menu, corner);
        setContentView(root);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> avoidKeyboard(root));
        useHardwareKeyboard(getResources().getConfiguration());

        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[] {Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }
        startServer();
        handler.post(poll);
        openMenuIfAsked(getIntent());
    }

    private class Bridge {
        @JavascriptInterface
        public void action(String key, int which) {
            if (token.equals(key)) handler.post(() -> runAction(which));
        }

        @JavascriptInterface
        public String stats(String key) {
            return token.equals(key) ? DeviceStats.read(MainActivity.this) : "[]";
        }

        @JavascriptInterface
        public int displayMode(String key) {
            return MainActivity.this.displayMode();
        }

        @JavascriptInterface
        public void setDisplay(String key, int mode) {
            if (token.equals(key)) handler.post(() -> applyDisplay(mode));
        }

        @JavascriptInterface
        public void save(String key, String base64, String mime) {
            if (!token.equals(key)) return;
            String ext = mime.contains("json") ? ".json" : mime.contains("csv") ? ".csv" : ".bin";
            File file = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS),
                    "n8n-" + System.currentTimeMillis() + ext);
            String message;
            try (OutputStream out = new FileOutputStream(file)) {
                out.write(Base64.decode(base64, Base64.DEFAULT));
                message = "Tersimpan di Download: " + file.getName();
            } catch (Exception e) {
                message = "Gagal menyimpan: " + e.getMessage();
            }
            String text = message;
            handler.post(() -> Toast.makeText(MainActivity.this, text,
                    Toast.LENGTH_LONG).show());
        }
    }

    private void open(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception e) {
            Toast.makeText(this, "Tidak bisa membuka tautan", Toast.LENGTH_SHORT).show();
        }
    }

    private void showMenu() {
        String[] items = {"Muat ulang", "Buka di Chrome (untuk login OAuth)",
                "Izinkan jalan di latar belakang", "Lihat log", "Alamat publik (tunnel)", "Mode layar"};
        new AlertDialog.Builder(this)
                .setTitle("Pengaturan aplikasi")
                .setItems(items, (dialog, which) -> runAction(which))
                .show();
    }

    private void runAction(int which) {
        if (which == 0) {
            web.reload();
        } else if (which == 1) {
            open(Uri.parse(URL_N8N));
        } else if (which == 2) {
            try {
                startActivity(new Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException e) {
                startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            }
        } else if (which == 4) {
            askPublicUrl();
        } else if (which == 5) {
            chooseDisplay();
        } else {
            TextView text = new TextView(this);
            text.setText(ServerService.log());
            text.setTextIsSelectable(true);
            text.setPadding(32, 32, 32, 32);
            android.widget.ScrollView scroll = new android.widget.ScrollView(this);
            scroll.addView(text);
            new AlertDialog.Builder(this)
                    .setTitle("Log")
                    .setView(scroll)
                    .setPositiveButton("Tutup", null)
                    .setNeutralButton("Salin log", (d, w) ->
                            getSystemService(android.content.ClipboardManager.class)
                                    .setPrimaryClip(android.content.ClipData
                                            .newPlainText("log", ServerService.log())))
                    .show();
        }
    }

    private void askPublicUrl() {
        android.widget.EditText input = new android.widget.EditText(this);
        input.setSingleLine(true);
        input.setHint("https://....trycloudflare.com");
        input.setText(getSharedPreferences("server", MODE_PRIVATE).getString("url", ""));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Alamat publik (kosongkan untuk lokal)")
                .setView(input)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", (d, w) -> {
                    String url = input.getText().toString().trim();
                    if (!url.isEmpty()) {
                        Uri uri = Uri.parse(url);
                        if (!"https".equals(uri.getScheme()) || uri.getHost() == null) {
                            Toast.makeText(this, "Alamat harus diawali https://",
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        // Buang path, misalnya /mcp-server/http.
                        url = "https://" + uri.getAuthority() + "/";
                    }
                    getSharedPreferences("server", MODE_PRIVATE).edit()
                            .putString("url", url).apply();
                    startForegroundService(
                            new Intent(this, ServerService.class).setAction("restart"));
                })
                .create();
        keyboardFlag(dialog.getWindow(), getResources().getConfiguration());
        dialog.show();
    }

    private int displayMode() {
        int mode = getPreferences(MODE_PRIVATE).getInt("display", 0);
        return mode >= 0 && mode < DISPLAY_MODES.length ? mode : 0;
    }

    private void chooseDisplay() {
        new AlertDialog.Builder(this)
                .setTitle("Mode layar")
                .setSingleChoiceItems(DISPLAY_NAMES, displayMode(), (d, i) -> {
                    d.dismiss();
                    applyDisplay(i);
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void applyDisplay(int mode) {
        if (mode < 0 || mode >= DISPLAY_MODES.length) return;
        getPreferences(MODE_PRIVATE).edit().putInt("display", mode).apply();
        setRequestedOrientation(DISPLAY_MODES[mode]);
    }

    private void showMenuButton() {
        if (menu == null) return;
        menu.setVisibility(loaded ? View.GONE : View.VISIBLE);
    }

    private void fullScreen() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) fullScreen();
    }

    /** Saat mendatar, pakai juga area di samping kamera supaya tidak ada bar hitam. */
    private void useCutout(Configuration config) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return;
        WindowManager.LayoutParams attributes = getWindow().getAttributes();
        attributes.layoutInDisplayCutoutMode =
                config.orientation == Configuration.ORIENTATION_LANDSCAPE
                        ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
        getWindow().setAttributes(attributes);
    }

    /** Pada layar penuh, ruang untuk keyboard layar harus diberikan sendiri. */
    private void avoidKeyboard(View root) {
        Rect visible = new Rect();
        root.getWindowVisibleDisplayFrame(visible);
        int[] position = new int[2];
        root.getLocationOnScreen(position);
        int covered = position[1] + root.getHeight() - visible.bottom;
        int padding = covered > root.getHeight() / 5 ? covered : 0;
        if (root.getPaddingBottom() != padding) root.setPadding(0, 0, 0, padding);
    }

    private static boolean hasHardwareKeyboard(Configuration config) {
        return config.keyboard == Configuration.KEYBOARD_QWERTY
                && config.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES;
    }

    /** Selama keyboard fisik terpasang, jangan panggil keyboard layar beserta barnya. */
    private static void keyboardFlag(Window window, Configuration config) {
        int flag = WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
        if (hasHardwareKeyboard(config)) window.addFlags(flag);
        else window.clearFlags(flag);
    }

    private void useHardwareKeyboard(Configuration config) {
        InputMethodManager input = getSystemService(InputMethodManager.class);
        if (hasHardwareKeyboard(config)) {
            input.hideSoftInputFromWindow(web.getWindowToken(), 0);
        }
        keyboardFlag(getWindow(), config);
        input.restartInput(web);
        web.requestFocus();
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        useCutout(config);
        useHardwareKeyboard(config);
    }

    private void openMenuIfAsked(Intent intent) {
        if (!"settings".equals(intent.getAction())) return;
        intent.setAction(Intent.ACTION_MAIN);
        showMenu();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        openMenuIfAsked(intent);
    }

    /** Ctrl+Alt+S membuka pengaturan saat memakai keyboard fisik. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_S && event.isCtrlPressed()
                && event.isAltPressed()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                showMenu();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK_FILE || fileCallback == null) return;
        fileCallback.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(result, data));
        fileCallback = null;
    }

    private void startServer() {
        startForegroundService(new Intent(this, ServerService.class));
    }

    @Override
    public void onBackPressed() {
        if (loaded && web.canGoBack()) web.goBack();
        else moveTaskToBack(true);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(poll);
        web.destroy();
        super.onDestroy();
    }
}
