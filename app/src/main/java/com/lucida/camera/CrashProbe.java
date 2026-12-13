package com.lucida.camera;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 抓「Java 崩溃钩子抓不到」的退出（AppLog 的未捕获异常钩子只管 Java 异常）：
 *  · 原生崩溃（绘图线程 / 系统库里的崩溃，进程直接没了，Java 层什么都不知道）；
 *  · 被系统强制杀掉、内存不足、卡死（ANR）。
 * 两种办法：
 *  ① 步骤标记：关键步骤同步写到磁盘（commit），进程再怎么死，下次启动都能看到「最后做到了哪一步」；
 *     前后台状态也记下来：上次是在前台时没的，就一定不是正常退出。
 *  ② Android 11+ 的 ApplicationExitInfo：系统记着上一次进程是怎么退出的（崩溃 / 原生崩溃 / ANR / 被杀 / 内存不足……），
 *     原生崩溃和 ANR 还带一份 trace，这里把里面可读的文字（库名、函数名、线程名）提取出来写进故障日记。
 */
final class CrashProbe {
    private CrashProbe() {}

    private static SharedPreferences sp;

    static void init(Context c) {
        if (sp == null && c != null) sp = c.getApplicationContext().getSharedPreferences("lucida_diag", Context.MODE_PRIVATE);
    }

    /** 记一个步骤（同步写盘，只在关键点调用，不要放在每帧里）。 */
    static void mark(String step) {
        if (sp == null) return;
        try { sp.edit().putString("mark", step).putLong("markT", System.currentTimeMillis()).commit(); } catch (Throwable ignore) { }
    }

    /** 前后台状态：onStart → true，onStop → false。启动时发现上次停在 true，说明上次是在前台时没的。 */
    static void foreground(boolean fg) {
        if (sp == null) return;
        try { sp.edit().putBoolean("fg", fg).commit(); } catch (Throwable ignore) { }
    }

    /** 启动时调用一次：分析上一次运行是怎么结束的，写进故障日记。 */
    static void analyzePrevious(Context c) {
        if (sp == null) init(c);
        if (sp == null) return;
        try {
            boolean wasFg = sp.getBoolean("fg", false);
            String mk = sp.getString("mark", "");
            long mt = sp.getLong("markT", 0);
            String tail = mk.length() == 0 ? "（没有记录）" : mk + "（" + ago(mt) + "）";
            if (wasFg) {
                AppLog.error("上次运行", "上次运行是在前台使用时结束的，而且没有留下 Java 崩溃堆栈——可能是原生崩溃（绘图 / 相机 / 系统库）、被系统强制杀掉或卡死。"
                        + "最后记录的步骤：" + tail);
            } else if (mk.length() > 0) {
                AppLog.info("上次运行", "上次退到后台前最后记录的步骤：" + tail);
            }
        } catch (Throwable t) { AppLog.warn("上次运行", "分析上次运行状态失败：" + t); }
        if (Build.VERSION.SDK_INT >= 30) {
            try { exitInfo(c); } catch (Throwable t) { AppLog.warn("上次运行", "读取系统的进程退出记录失败：" + t); }
        }
    }

    private static void exitInfo(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;
        List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 6);
        if (list == null) return;
        long seen = sp.getLong("exitSeen", 0), newest = seen;
        for (int k = list.size() - 1; k >= 0; k--) {                       // 旧的在前，新的在后
            ApplicationExitInfo i = list.get(k);
            long ts = i.getTimestamp();
            if (ts <= seen) continue;
            newest = Math.max(newest, ts);
            int r = i.getReason();
            boolean bad = r == ApplicationExitInfo.REASON_CRASH || r == ApplicationExitInfo.REASON_CRASH_NATIVE
                    || r == ApplicationExitInfo.REASON_ANR || r == ApplicationExitInfo.REASON_SIGNALED
                    || r == ApplicationExitInfo.REASON_LOW_MEMORY || r == ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
                    || r == ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE || r == ApplicationExitInfo.REASON_DEPENDENCY_DIED;
            StringBuilder sb = new StringBuilder("系统记录的上一个进程退出原因：").append(reasonName(r))
                    .append("；状态 / 信号=").append(i.getStatus())
                    .append("；时间=").append(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(ts)))
                    .append("；退出时状态=").append(i.getImportance() <= 100 ? "前台" : "后台（重要性 " + i.getImportance() + "）")
                    .append("；内存 pss=").append(i.getPss() / 1024).append("MB rss=").append(i.getRss() / 1024).append("MB");
            String d = i.getDescription();
            if (d != null && d.length() > 0) sb.append("；说明=").append(d);
            if (r == ApplicationExitInfo.REASON_CRASH_NATIVE || r == ApplicationExitInfo.REASON_ANR) {
                try {
                    InputStream is = i.getTraceInputStream();
                    if (is != null) {
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        try { byte[] b = new byte[8192]; int n, total = 0; while ((n = is.read(b)) > 0 && total < 65536) { bo.write(b, 0, n); total += n; } } finally { is.close(); }
                        String t = printable(bo.toByteArray());
                        if (t.length() > 0) sb.append("\n堆栈线索（从系统 trace 里提取的可读文字：线程名 / 库名 / 函数名）：\n").append(t);
                    }
                } catch (Throwable ignore) { }
            }
            if (bad) AppLog.error("上次运行", sb.toString()); else AppLog.info("上次运行", sb.toString());
        }
        sp.edit().putLong("exitSeen", newest).commit();
    }

    private static String reasonName(int r) {
        switch (r) {
            case ApplicationExitInfo.REASON_CRASH: return "Java 崩溃（CRASH）";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "原生崩溃（CRASH_NATIVE，绘图 / 相机 / 系统库里的崩溃）";
            case ApplicationExitInfo.REASON_ANR: return "卡死无响应（ANR）";
            case ApplicationExitInfo.REASON_SIGNALED: return "被信号杀掉（SIGNALED）";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "内存不足被系统杀掉（LOW_MEMORY）";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "启动失败（INITIALIZATION_FAILURE）";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "占用资源过多被杀（EXCESSIVE_RESOURCE_USAGE）";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED: return "依赖的进程挂了（DEPENDENCY_DIED）";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE: return "权限变更（PERMISSION_CHANGE）";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "用户要求关闭（USER_REQUESTED）";
            case ApplicationExitInfo.REASON_EXIT_SELF: return "自己退出（EXIT_SELF）";
            case ApplicationExitInfo.REASON_OTHER: return "其他（OTHER）";
            default: return "未知（" + r + "）";
        }
    }

    /** 从二进制 trace 里提取可读的 ASCII 片段（原生崩溃的 trace 是二进制格式，库名、函数名、线程名都是明文），最多约 3000 字。 */
    private static String printable(byte[] b) {
        StringBuilder out = new StringBuilder(), run = new StringBuilder();
        String last = "";
        for (int i = 0; i <= b.length; i++) {
            int ch = i < b.length ? (b[i] & 0xFF) : 0;
            boolean ok = (ch >= 0x2D && ch <= 0x7A && ch != 0x60) || ch == 0x20 || ch == 0x28 || ch == 0x29 || ch == 0x2B;
            if (ok) run.append((char) ch);
            else {
                if (run.length() >= 6) {
                    String s = run.toString();
                    if (!s.equals(last)) { out.append(s).append('\n'); last = s; }
                }
                run.setLength(0);
                if (out.length() > 3000) break;
            }
        }
        return out.toString().trim();
    }

    private static String ago(long t) {
        if (t <= 0) return "时间未知";
        long s = Math.max(0, (System.currentTimeMillis() - t) / 1000);
        if (s < 90) return s + " 秒前";
        if (s < 5400) return (s / 60) + " 分钟前";
        return (s / 3600) + " 小时前";
    }
}
