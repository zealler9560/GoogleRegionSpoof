package io.github.zealler9560.googleregion;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 模块应用内更新检查与下载安装器（纯 Java + 原生 Android API，零第三方库）：
 * - 查询 GitHub Releases latest 接口，语义化比对版本号；
 * - 支持启动自动静默检查（12 小时节流、可开关、可忽略指定版本）与手动即时检查；
 * - 优先应用内直接下载 APK 并通过 UpdateApkProvider 调起系统安装器；
 * - 若应用内下载或调起安装失败，自动降级跳转浏览器下载/打开 Release 页。
 */
public final class UpdateChecker {

    public static final String REPO_API_LATEST =
            "https://api.github.com/repos/zealler9560/GoogleRegionSpoof/releases/latest";
    public static final String RELEASES_PAGE =
            "https://github.com/zealler9560/GoogleRegionSpoof/releases";

    public static final long AUTO_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L;

    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final int MAX_REDIRECTS = 5;

    // 申请“安装未知应用”权限后返回时，自动衔接安装已下载好的 APK
    private static volatile File pendingInstallApk;
    private static volatile ReleaseInfo pendingInstallInfo;

    private UpdateChecker() {
    }

    public static final class ReleaseInfo {
        public final String tagName;
        public final String version;
        public final String title;
        public final String body;
        public final String htmlUrl;
        public final String apkUrl;
        public final String apkName;
        public final long apkSize;

        public ReleaseInfo(String tagName, String version, String title, String body,
                           String htmlUrl, String apkUrl, String apkName, long apkSize) {
            this.tagName = tagName;
            this.version = version;
            this.title = title;
            this.body = body;
            this.htmlUrl = htmlUrl;
            this.apkUrl = apkUrl;
            this.apkName = apkName;
            this.apkSize = apkSize;
        }
    }

    public interface CheckCallback {
        void onUpdateAvailable(ReleaseInfo info);
        void onUpToDate(String latestTag);
        void onError(String message);
    }

    /** 当前已安装的模块版本名（如 "2.6"）。 */
    public static String currentVersionName(Context ctx) {
        try {
            String v = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName;
            return v == null ? "" : v.trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** 规范化版本号：去掉前导 v/V 和空白。 */
    public static String normalizeVersion(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1).trim();
        }
        return s;
    }

    /**
     * 语义化版本比对：判断 remote 是否严格高于 current。
     * 支持 "v2.6"、"2.10"、"2.6.1"、"2.7-beta1" 等格式。
     */
    public static boolean isNewerVersion(String remote, String current) {
        String r = normalizeVersion(remote);
        String c = normalizeVersion(current);
        if (r.isEmpty()) {
            return false;
        }
        if (c.isEmpty()) {
            return true;
        }
        String rCore = stripPreRelease(r);
        String cCore = stripPreRelease(c);
        String[] rParts = rCore.split("\\.");
        String[] cParts = cCore.split("\\.");
        int len = Math.max(rParts.length, cParts.length);
        for (int i = 0; i < len; i++) {
            int rv = i < rParts.length ? parseLeadingInt(rParts[i]) : 0;
            int cv = i < cParts.length ? parseLeadingInt(cParts[i]) : 0;
            if (rv != cv) {
                return rv > cv;
            }
        }
        boolean rPre = hasPreRelease(r);
        boolean cPre = hasPreRelease(c);
        if (rPre != cPre) {
            // 正式版高于同数字版本号的预发布版
            return !rPre;
        }
        return false;
    }

    private static String stripPreRelease(String v) {
        int dash = v.indexOf('-');
        return dash >= 0 ? v.substring(0, dash) : v;
    }

    private static boolean hasPreRelease(String v) {
        return v.indexOf('-') >= 0;
    }

    private static int parseLeadingInt(String s) {
        if (s == null) {
            return 0;
        }
        int n = 0;
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') {
                n = n * 10 + (ch - '0');
            } else {
                break;
            }
        }
        return n;
    }

    /** 是否到了自动检查更新的时间（受总开关与 12 小时节流控制）。 */
    public static boolean shouldAutoCheck(Context ctx) {
        if (!Prefs.isAutoUpdateEnabled(ctx)) {
            return false;
        }
        long last = Prefs.getLastUpdateCheck(ctx);
        long now = System.currentTimeMillis();
        return now - last >= AUTO_CHECK_INTERVAL_MS;
    }

    /**
     * 后台线程向 GitHub Releases 检查最新版本，结果切回 UI 线程回调。
     */
    public static void checkLatest(final Activity activity, final boolean manual,
                                   final CheckCallback callback) {
        final String current = currentVersionName(activity);
        final Context appCtx = activity.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String json = fetchString(REPO_API_LATEST,
                            "GoogleRegionSpoof/" + (current.isEmpty() ? "dev" : current));
                    final ReleaseInfo info = parseReleaseJson(json);
                    if (info == null || info.version.isEmpty()) {
                        postError(activity, callback, "未解析到有效版本信息");
                        return;
                    }
                    Prefs.saveLastUpdateCheck(appCtx, System.currentTimeMillis());
                    if (isNewerVersion(info.version, current)) {
                        runOnActiveUi(activity, new Runnable() {
                            @Override
                            public void run() {
                                if (callback != null) {
                                    callback.onUpdateAvailable(info);
                                }
                            }
                        });
                    } else {
                        runOnActiveUi(activity, new Runnable() {
                            @Override
                            public void run() {
                                if (callback != null) {
                                    callback.onUpToDate(info.tagName);
                                }
                            }
                        });
                    }
                } catch (final Throwable e) {
                    String msg = e.getMessage();
                    if (msg == null || msg.trim().isEmpty()) {
                        msg = e.getClass().getSimpleName();
                    }
                    postError(activity, callback, msg);
                }
            }
        }, "grs-update-check");
        t.setDaemon(true);
        t.start();
    }

    private static void postError(Activity activity, final CheckCallback callback, final String msg) {
        runOnActiveUi(activity, new Runnable() {
            @Override
            public void run() {
                if (callback != null) {
                    callback.onError(msg);
                }
            }
        });
    }

    static ReleaseInfo parseReleaseJson(String raw) throws Exception {
        JSONObject obj = new JSONObject(raw);
        String tag = obj.optString("tag_name", "").trim();
        String version = normalizeVersion(tag);
        String title = obj.optString("name", tag).trim();
        String body = obj.optString("body", "").trim();
        String htmlUrl = obj.optString("html_url", RELEASES_PAGE).trim();
        if (htmlUrl.isEmpty()) {
            htmlUrl = RELEASES_PAGE;
        }
        String apkUrl = "";
        String apkName = "";
        long apkSize = -1L;
        JSONArray assets = obj.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.optJSONObject(i);
                if (a == null) {
                    continue;
                }
                String name = a.optString("name", "").trim();
                String dl = a.optString("browser_download_url", "").trim();
                if (!dl.isEmpty() && name.toLowerCase(Locale.US).endsWith(".apk")) {
                    apkUrl = dl;
                    apkName = name;
                    apkSize = a.optLong("size", -1L);
                    break;
                }
            }
        }
        return new ReleaseInfo(tag, version, title, body, htmlUrl, apkUrl, apkName, apkSize);
    }

    /** 弹出新版本详情框：支持应用内直接下载、浏览器打开、忽略此版本。 */
    public static void showUpdateDialog(final Activity activity, final ReleaseInfo info,
                                        final Runnable onIgnored) {
        if (!isActivityAlive(activity) || info == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        String current = currentVersionName(activity);
        sb.append("当前版本：v").append(current.isEmpty() ? "?" : current)
                .append("  →  最新版本：").append(info.tagName);
        if (info.apkSize > 0) {
            sb.append("（").append(formatBytes(info.apkSize)).append("）");
        }
        sb.append("\n\n");
        if (!info.body.isEmpty()) {
            sb.append(info.body);
        } else {
            sb.append("暂无更新说明，可前往 GitHub Releases 查看。");
        }

        ScrollView scroll = new ScrollView(activity);
        TextView tv = new TextView(activity);
        int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad / 2, pad, pad / 2);
        tv.setText(sb.toString());
        tv.setTextSize(14);
        tv.setLineSpacing(Math.round(3 * activity.getResources().getDisplayMetrics().density), 1f);
        scroll.addView(tv, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("发现新版本 " + info.tagName)
                .setView(scroll);

        if (!info.apkUrl.isEmpty()) {
            builder.setPositiveButton("直接下载更新", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    downloadAndInstall(activity, info);
                }
            });
            builder.setNeutralButton("浏览器下载", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    openInBrowser(activity, info.apkUrl, info.htmlUrl);
                }
            });
        } else {
            builder.setPositiveButton("前往下载", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    openInBrowser(activity, info.htmlUrl, RELEASES_PAGE);
                }
            });
        }

        builder.setNegativeButton("忽略此版本", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                Prefs.saveIgnoredUpdateTag(activity, info.version);
                Toast.makeText(activity, "已忽略 " + info.tagName + " 的自动提醒",
                        Toast.LENGTH_SHORT).show();
                if (onIgnored != null) {
                    onIgnored.run();
                }
            }
        });
        builder.show();
    }

    /**
     * 应用内流式下载 APK 并调起系统安装器；任意环节失败均自动降级跳转浏览器下载。
     */
    public static void downloadAndInstall(final Activity activity, final ReleaseInfo info) {
        if (!isActivityAlive(activity) || info == null) {
            return;
        }
        if (info.apkUrl.isEmpty()) {
            openInBrowser(activity, info.htmlUrl, RELEASES_PAGE);
            return;
        }

        final AtomicBoolean cancelled = new AtomicBoolean(false);
        float density = activity.getResources().getDisplayMetrics().density;
        int pad = Math.round(20 * density);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, Math.round(14 * density), pad, Math.round(8 * density));

        final TextView statusTv = new TextView(activity);
        statusTv.setText("正在连接下载服务器...");
        statusTv.setTextSize(14);
        box.addView(statusTv);

        final ProgressBar bar = new ProgressBar(activity, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        bar.setMax(100);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.topMargin = Math.round(12 * density);
        box.addView(bar, barLp);

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("正在下载 " + info.tagName)
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("取消", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        cancelled.set(true);
                    }
                })
                .setNeutralButton("改用浏览器", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        cancelled.set(true);
                        openInBrowser(activity, info.apkUrl, info.htmlUrl);
                    }
                })
                .create();
        dialog.show();

        final Context appCtx = activity.getApplicationContext();
        final String ua = "GoogleRegionSpoof/" + currentVersionName(appCtx);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                File tmpFile = null;
                try {
                    File dir = UpdateApkProvider.updatesDir(appCtx);
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw new IOException("无法创建缓存目录");
                    }
                    cleanOldApks(dir);

                    String safeName = sanitizeApkName(info.apkName, info.version);
                    final File finalFile = new File(dir, safeName);
                    tmpFile = new File(dir, safeName + ".tmp");

                    HttpURLConnection conn = openWithRedirects(info.apkUrl, ua);
                    try {
                        int code = conn.getResponseCode();
                        if (code != HttpURLConnection.HTTP_OK) {
                            throw new IOException("HTTP " + code);
                        }
                        final long total = conn.getContentLengthLong() > 0
                                ? conn.getContentLengthLong() : info.apkSize;
                        InputStream in = new BufferedInputStream(conn.getInputStream());
                        FileOutputStream out = new FileOutputStream(tmpFile);
                        try {
                            byte[] buf = new byte[16384];
                            long downloaded = 0L;
                            long lastUiUpdate = 0L;
                            int read;
                            while ((read = in.read(buf)) != -1) {
                                if (cancelled.get()) {
                                    return;
                                }
                                out.write(buf, 0, read);
                                downloaded += read;
                                long now = System.currentTimeMillis();
                                if (now - lastUiUpdate >= 120L || (total > 0 && downloaded >= total)) {
                                    lastUiUpdate = now;
                                    final long dlNow = downloaded;
                                    runOnActiveUi(activity, new Runnable() {
                                        @Override
                                        public void run() {
                                            if (total > 0) {
                                                int pct = (int) Math.min(100L, (dlNow * 100L) / total);
                                                bar.setIndeterminate(false);
                                                bar.setProgress(pct);
                                                statusTv.setText("已下载 " + formatBytes(dlNow)
                                                        + " / " + formatBytes(total) + "（" + pct + "%）");
                                            } else {
                                                bar.setIndeterminate(true);
                                                statusTv.setText("已下载 " + formatBytes(dlNow));
                                            }
                                        }
                                    });
                                }
                            }
                            out.flush();
                        } finally {
                            closeQuietly(out);
                            closeQuietly(in);
                        }
                    } finally {
                        conn.disconnect();
                    }

                    if (cancelled.get()) {
                        deleteQuietly(tmpFile);
                        return;
                    }
                    if (!isValidApkZip(tmpFile)) {
                        throw new IOException("下载文件校验失败（非有效 APK）");
                    }
                    if (finalFile.exists()) {
                        deleteQuietly(finalFile);
                    }
                    if (!tmpFile.renameTo(finalFile)) {
                        throw new IOException("保存安装包失败");
                    }
                    tmpFile = null;

                    runOnActiveUi(activity, new Runnable() {
                        @Override
                        public void run() {
                            dismissQuietly(dialog);
                            launchInstallOrFallback(activity, finalFile, info);
                        }
                    });
                } catch (final Throwable e) {
                    deleteQuietly(tmpFile);
                    if (cancelled.get()) {
                        return;
                    }
                    final String reason = (e.getMessage() != null && !e.getMessage().isEmpty())
                            ? e.getMessage() : e.getClass().getSimpleName();
                    runOnActiveUi(activity, new Runnable() {
                        @Override
                        public void run() {
                            dismissQuietly(dialog);
                            Toast.makeText(activity,
                                    "应用内下载失败（" + reason + "），已自动跳转浏览器下载",
                                    Toast.LENGTH_LONG).show();
                            openInBrowser(activity, info.apkUrl, info.htmlUrl);
                        }
                    });
                }
            }
        }, "grs-update-download");
        t.setDaemon(true);
        t.start();
    }

    /**
     * 在 Activity.onResume() 中调用：如果用户刚从“安装未知应用”权限页授权返回，
     * 自动继续调起系统安装器。
     */
    public static void resumePendingInstallIfAllowed(Activity activity) {
        File apk = pendingInstallApk;
        ReleaseInfo info = pendingInstallInfo;
        if (apk == null || !isActivityAlive(activity)) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            return;
        }
        pendingInstallApk = null;
        pendingInstallInfo = null;
        if (apk.isFile()) {
            launchInstallOrFallback(activity, apk, info);
        }
    }

    private static void launchInstallOrFallback(final Activity activity, final File apkFile,
                                                final ReleaseInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            pendingInstallApk = apkFile;
            pendingInstallInfo = info;
            new AlertDialog.Builder(activity)
                    .setTitle("需要「安装未知应用」权限")
                    .setMessage("安装包已下载完成。请先允许本应用安装更新，授权后返回即可自动继续安装；也可改用浏览器下载。")
                    .setPositiveButton("去授权", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            try {
                                Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:" + activity.getPackageName()));
                                activity.startActivity(intent);
                            } catch (Throwable t) {
                                pendingInstallApk = null;
                                pendingInstallInfo = null;
                                fallbackInstallInBrowser(activity, info, "无法打开权限页");
                            }
                        }
                    })
                    .setNeutralButton("改用浏览器", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            pendingInstallApk = null;
                            pendingInstallInfo = null;
                            openInBrowser(activity,
                                    info != null ? info.apkUrl : "",
                                    info != null ? info.htmlUrl : RELEASES_PAGE);
                        }
                    })
                    .setNegativeButton("取消", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            pendingInstallApk = null;
                            pendingInstallInfo = null;
                        }
                    })
                    .show();
            return;
        }

        try {
            Uri uri = UpdateApkProvider.uriFor(apkFile);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, UpdateApkProvider.MIME_APK);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Throwable t) {
            fallbackInstallInBrowser(activity, info, "无法调起系统安装器");
        }
    }

    private static void fallbackInstallInBrowser(Activity activity, ReleaseInfo info, String reason) {
        Toast.makeText(activity, reason + "，已自动跳转浏览器下载", Toast.LENGTH_LONG).show();
        String primary = info != null && !info.apkUrl.isEmpty() ? info.apkUrl
                : (info != null ? info.htmlUrl : RELEASES_PAGE);
        String secondary = info != null ? info.htmlUrl : RELEASES_PAGE;
        openInBrowser(activity, primary, secondary);
    }

    public static void openInBrowser(Activity activity, String primaryUrl, String fallbackUrl) {
        String url = (primaryUrl != null && !primaryUrl.isEmpty()) ? primaryUrl : fallbackUrl;
        if (url == null || url.isEmpty()) {
            url = RELEASES_PAGE;
        }
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t1) {
            if (fallbackUrl != null && !fallbackUrl.isEmpty() && !fallbackUrl.equals(url)) {
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)));
                    return;
                } catch (Throwable ignored) {
                }
            }
            Toast.makeText(activity, "无法打开浏览器，请手动访问：" + RELEASES_PAGE,
                    Toast.LENGTH_LONG).show();
        }
    }

    // ---------------- 网络与文件工具 ----------------

    private static String fetchString(String urlStr, String userAgent) throws IOException {
        HttpURLConnection conn = openWithRedirects(urlStr, userAgent);
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            InputStream in = new BufferedInputStream(conn.getInputStream());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                return out.toString("UTF-8");
            } finally {
                closeQuietly(in);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static HttpURLConnection openWithRedirects(String urlStr, String userAgent)
            throws IOException {
        String current = urlStr;
        for (int i = 0; i <= MAX_REDIRECTS; i++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", userAgent);
            conn.setRequestProperty("Accept", "application/vnd.github+json, */*");
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) {
                    throw new IOException("重定向缺少目标地址");
                }
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("重定向次数过多");
    }

    private static boolean isValidApkZip(File file) {
        if (file == null || !file.isFile() || file.length() < 1024) {
            return false;
        }
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(file);
            int b0 = fis.read();
            int b1 = fis.read();
            return b0 == 0x50 && b1 == 0x4B; // ZIP/APK magic "PK"
        } catch (Throwable ignored) {
            return false;
        } finally {
            closeQuietly(fis);
        }
    }

    private static String sanitizeApkName(String rawName, String version) {
        String base = (rawName != null && !rawName.isEmpty())
                ? rawName : ("GoogleRegionSpoof-v" + version + ".apk");
        base = base.replaceAll("[^A-Za-z0-9._-]", "_");
        if (!base.toLowerCase(Locale.US).endsWith(".apk")) {
            base = base + ".apk";
        }
        return base;
    }

    private static void cleanOldApks(File dir) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (f.isFile()) {
                deleteQuietly(f);
            }
        }
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    private static boolean isActivityAlive(Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    private static void runOnActiveUi(final Activity activity, final Runnable r) {
        if (!isActivityAlive(activity)) {
            return;
        }
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (isActivityAlive(activity)) {
                    r.run();
                }
            }
        });
    }

    private static void dismissQuietly(AlertDialog dialog) {
        try {
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void deleteQuietly(File f) {
        if (f != null && f.exists()) {
            try {
                f.delete();
            } catch (Throwable ignored) {
            }
        }
    }
}
