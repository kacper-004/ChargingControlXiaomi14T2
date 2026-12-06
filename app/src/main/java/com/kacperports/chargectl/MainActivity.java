package com.kacperports.chargectl;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rootless UI. The app never touches the charging nodes itself: it drops small command files into its own
 * external-files dir and reads the status the KernelSU module's daemon publishes there.
 */
public class MainActivity extends Activity {

    private static final Pattern SET = Pattern.compile("\\bset (auto|w18|w33|max)\\s*$");
    private static final Pattern GUARD = Pattern.compile("\\bguard (\\d{1,3})\\s*$");

    private WebView web;
    private File dir;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        int bg = night ? 0xFF141218 : 0xFFFEF7FF;
        Window w = getWindow();
        w.setStatusBarColor(bg);
        w.setNavigationBarColor(bg);
        if (!night) {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }

        web = new WebView(this);
        web.setBackgroundColor(bg);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setLongClickable(false);
        web.setOnLongClickListener(v -> true);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false);
        s.setSupportZoom(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url.startsWith("app://retry")) {
                    recreate();
                    return true;
                }
                return false;
            }
        });
        setContentView(web);

        dir = getExternalFilesDir(null);
        new Thread(this::init).start();
    }

    private void init() {
        if (dir == null) {
            runOnUiThread(() -> showError("Storage not available."));
            return;
        }
        // wait until the daemon (started at boot by the module) answers
        boolean alive = false;
        for (int i = 0; i < 8 && !alive; i++) {
            ping();
            sleep(500);
            File st = new File(dir, "status.txt");
            alive = st.exists() && System.currentTimeMillis() - st.lastModified() < 8000;
        }
        if (!alive) {
            runOnUiThread(() -> showError("The Charging Control KernelSU module is not responding. "
                    + "Install the module (chargectl-v1.1.zip) in KernelSU / Magisk, reboot, then tap Retry. "
                    + "The app itself does not need root."));
            return;
        }
        runOnUiThread(() -> {
            web.addJavascriptInterface(new Bridge(), "ksu");
            web.loadUrl("file:///android_asset/index.html");
        });
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private void ping() {
        try (FileOutputStream o = new FileOutputStream(new File(dir, "ping"))) {
            o.write(String.valueOf(System.nanoTime()).getBytes());
        } catch (Exception ignored) {
        }
    }

    private String read(String name) {
        try (FileInputStream in = new FileInputStream(new File(dir, name))) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            String s = bo.toString("UTF-8");
            return s.endsWith("\n") ? s.substring(0, s.length() - 1) : s;
        } catch (Exception e) {
            return "";
        }
    }

    /** Writes to a dot-file first, then renames, so the daemon never sees a half-written command. */
    private void send(String line) {
        try {
            File tmp = new File(dir, ".t" + System.nanoTime());
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                o.write((line + "\n").getBytes());
            }
            tmp.renameTo(new File(dir, "cmd." + System.nanoTime()));
        } catch (Exception ignored) {
        }
    }

    private String probe() {
        new File(dir, "probe.txt").delete();
        ping();
        send("probe");
        for (int i = 0; i < 40; i++) {
            File f = new File(dir, "probe.txt");
            if (f.exists() && f.length() > 0) break;
            sleep(200);
        }
        return read("probe.txt");
    }

    /** Maps the commands the UI sends (written for a root shell) onto the file protocol. */
    private String handle(String cmd) {
        if (cmd.contains("probe >")) {
            return probe().isEmpty() ? "" : "ok"; // the file stays in the app's folder
        }
        if (cmd.trim().endsWith(" probe")) return probe();
        if (cmd.startsWith("grep ")) return read("nodes.txt");
        Matcher m = GUARD.matcher(cmd);
        if (m.find()) {
            send("guard " + m.group(1));
            return "";
        }
        m = SET.matcher(cmd);
        if (m.find()) {
            send("set " + m.group(1));
            return "";
        }
        if (cmd.trim().endsWith(" status")) {
            ping();
            return read("status.txt");
        }
        return "";
    }

    private void showError(String detail) {
        String html = "<html><body style='font-family:sans-serif;background:#141218;color:#e6e0e9;padding:28px'>"
                + "<h2>Module not found</h2>"
                + "<p style='color:#9a94a3;line-height:1.5'>" + android.text.TextUtils.htmlEncode(detail) + "</p>"
                + "<p><a href='app://retry' style='display:inline-block;margin-top:12px;padding:16px 28px;"
                + "border-radius:30px;background:#d0bcff;color:#381e72;font-weight:700;text-decoration:none'>Retry</a></p>"
                + "</body></html>";
        web.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
    }

    /** Exposed to the page as "ksu" so the same UI keeps working unchanged. */
    public final class Bridge {
        @JavascriptInterface
        public String base() {
            return "/data/adb/modules/chargectl";
        }

        @JavascriptInterface
        public void exec(final String cmd, String opts, final String cb) {
            new Thread(() -> {
                String out = handle(cmd);
                final String js = "window[" + JSONObject.quote(cb) + "](0," + JSONObject.quote(out) + ",'');";
                web.post(() -> web.evaluateJavascript(js, null));
            }).start();
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
