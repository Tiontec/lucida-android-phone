package com.lucida.camera;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ActivityManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/**
 * 360° 球形全景（3.5.0，第一小版）：从多功能面板的「360° 全景」进来。
 * 这一版能做：导入 .sphere 文件和普通 2:1 全景图、列表管理、拖动环视查看（双指缩放）、导出 .sphere / JPG、重命名、删除。
 * 这一版还没有：拍摄 / 拼接（下一版）。数据只在本机（应用私有目录），不联网。
 */
public class PanoActivity extends Activity {
    private static final int REQ_IMPORT = 701, REQ_EXPORT = 702, REQ_SHOOT = 703;
    private static final long MAX_IMPORT_BYTES = 200L * 1024 * 1024;

    private PanoStore store;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private FrameLayout root;
    private LinearLayout listPage;
    private FrameLayout viewerPage;
    private LinearLayout listHeader, gridBox;
    private ScrollView scroll;
    private TextView emptyView;
    private PanoGlView gl;
    private LinearLayout topBar;
    private TextView vName, vSub, vHint, vLoading;
    private int insetTop, insetBottom;

    private PanoStore.Meta cur;                 // 正在看的那份
    private int loadSeq;                        // 载入序号：用户中途退出 / 换一份时，旧的结果直接丢掉
    private boolean immersive, busy, loading;
    private String pendingExportId, pendingExportKind;

    // ───────────────────────── 生命周期 ─────────────────────────

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new PanoStore(this);
        buildUi();
        refreshList();
    }

    @Override protected void onResume() { super.onResume(); if (gl != null) gl.onResume(); }
    @Override protected void onPause() { if (gl != null) gl.onPause(); super.onPause(); }

    @Override public void onBackPressed() {
        if (viewerPage.getVisibility() == View.VISIBLE) { showList(); return; }
        super.onBackPressed();
    }

    // ───────────────────────── 界面 ─────────────────────────

    private int dp(float v) { return DualUi.dp(this, v); }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0B0B0D);
        setContentView(root);

        // 列表页
        listPage = new LinearLayout(this);
        listPage.setOrientation(LinearLayout.VERTICAL);
        listHeader = new LinearLayout(this);
        listHeader.setOrientation(LinearLayout.HORIZONTAL);
        listHeader.setGravity(Gravity.CENTER_VERTICAL);
        listHeader.setPadding(dp(12), dp(10), dp(12), dp(8));
        DualIcon back = new DualIcon(this, DualIcon.BACK);
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        listHeader.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView title = DualUi.label(this, "360° 全景", 17, Color.WHITE);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        listHeader.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView imp = pill("导入", false);
        imp.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { pickImport(); } });
        listHeader.addView(imp, new LinearLayout.LayoutParams(-2, dp(38)));
        listPage.addView(listHeader, new LinearLayout.LayoutParams(-1, -2));

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(6), dp(16), dp(24));
        // 两个大按钮
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        TextView shoot = bigButton("拍摄全景", true);
        shoot.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { startShoot(); } });
        TextView imp2 = bigButton("导入球形全景", false);
        imp2.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { pickImport(); } });
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(0, dp(92), 1f);
        hl.rightMargin = dp(5); hero.addView(shoot, hl);
        LinearLayout.LayoutParams hr = new LinearLayout.LayoutParams(0, dp(92), 1f);
        hr.leftMargin = dp(5); hero.addView(imp2, hr);
        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(-1, -2);
        heroLp.topMargin = dp(6); heroLp.bottomMargin = dp(12);
        body.addView(hero, heroLp);
        // 说明
        TextView note = DualUi.label(this, "数据只在本机：拍摄、拼接、导入、查看都在你的手机里完成，不会上传到任何服务器。这个列表保存在应用自己的目录里，卸载应用或清除应用数据会让它消失；想长期保存请点全景右上角「···」或查看页的菜单里的「导出」，得到 .sphere 文件，存到「文件」里，随时可以重新导入（网页版澄影的 .sphere 也能导入）。", 12.5f, 0x8CFFFFFF);
        note.setLineSpacing(0f, 1.25f);
        note.setPadding(dp(14), dp(11), dp(14), dp(11));
        note.setBackground(DualUi.round(0x0DFFFFFF, 16, this));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.bottomMargin = dp(14);
        body.addView(note, nlp);
        gridBox = new LinearLayout(this);
        gridBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(gridBox, new LinearLayout.LayoutParams(-1, -2));
        emptyView = DualUi.label(this, "还没有全景\n点「导入球形全景」打开 .sphere 文件或 2:1 全景图", 13.5f, 0x73FFFFFF);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setLineSpacing(0f, 1.3f);
        emptyView.setPadding(dp(20), dp(42), dp(20), dp(42));
        body.addView(emptyView, new LinearLayout.LayoutParams(-1, -2));
        scroll.addView(body, new FrameLayout.LayoutParams(-1, -2));
        listPage.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(listPage, new FrameLayout.LayoutParams(-1, -1));

        // 查看页
        viewerPage = new FrameLayout(this);
        viewerPage.setVisibility(View.GONE);
        viewerPage.setBackgroundColor(Color.BLACK);
        gl = new PanoGlView(this);
        gl.setListener(new PanoGlView.Listener() {
            @Override public void onTap() { setBarsHidden(!immersive); }
            @Override public void onError(String msg) { vLoading.setVisibility(View.GONE); alert("无法显示", msg); }
            @Override public void onNeedTexture() { if (cur != null && viewerPage.getVisibility() == View.VISIBLE && !loading && !gl.hasTexture()) loadCurrent(); }
        });
        viewerPage.addView(gl, new FrameLayout.LayoutParams(-1, -1));

        vLoading = DualUi.label(this, "正在载入全景…", 14, 0xCCFFFFFF);
        vLoading.setGravity(Gravity.CENTER);
        viewerPage.addView(vLoading, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        vHint = DualUi.label(this, "拖动画面环视 · 双指缩放 · 轻点隐藏按钮", 13, 0xCCFFFFFF);
        vHint.setGravity(Gravity.CENTER);
        vHint.setAlpha(0f);
        FrameLayout.LayoutParams hint = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        hint.topMargin = dp(120);
        viewerPage.addView(vHint, hint);

        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(12), dp(10), dp(12), dp(22));
        GradientDrawable grad = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x8C000000, 0x00000000});
        topBar.setBackground(grad);
        DualIcon vBack = new DualIcon(this, DualIcon.BACK);
        vBack.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showList(); } });
        topBar.addView(vBack, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        tt.setGravity(Gravity.CENTER);
        vName = DualUi.label(this, "", 15, Color.WHITE);
        vName.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        vName.setSingleLine(true); vName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        vSub = DualUi.label(this, "", 11, 0x99FFFFFF);
        vSub.setSingleLine(true);
        tt.addView(vName, new LinearLayout.LayoutParams(-2, -2));
        tt.addView(vSub, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = dp(8); tlp.rightMargin = dp(8);
        topBar.addView(tt, tlp);
        DualIcon more = new DualIcon(this, DualIcon.MORE);
        more.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { viewerMenu(); } });
        topBar.addView(more, new LinearLayout.LayoutParams(dp(44), dp(44)));
        viewerPage.addView(topBar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        root.addView(viewerPage, new FrameLayout.LayoutParams(-1, -1));

        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                insetTop = in.getSystemWindowInsetTop(); insetBottom = in.getSystemWindowInsetBottom();
                listHeader.setPadding(dp(12), dp(10) + insetTop, dp(12), dp(8));
                scroll.setPadding(0, 0, 0, insetBottom);
                topBar.setPadding(dp(12), dp(10) + insetTop, dp(12), dp(22));
                return in;
            }
        });
        root.requestApplyInsets();
    }

    private TextView pill(String t, boolean primary) {
        TextView v = DualUi.label(this, t, 14, primary ? 0xFF1B1500 : Color.WHITE);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(16), 0, dp(16), 0);
        v.setBackground(DualUi.round(primary ? DualUi.YELLOW : 0x1AFFFFFF, 19, this));
        return v;
    }

    private TextView bigButton(String t, boolean main) {
        TextView v = DualUi.label(this, t, 14, main ? 0xFF1B1500 : Color.WHITE);
        v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER);
        v.setBackground(DualUi.round(main ? DualUi.YELLOW : 0x14FFFFFF, 24, this));
        return v;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private AlertDialog.Builder dialog() { return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert); }

    private void alert(String title, String msg) {
        if (isFinishing()) return;
        dialog().setTitle(title).setMessage(msg).setPositiveButton("好", null).show();
    }

    // ───────────────────────── 列表 ─────────────────────────

    private void showList() {
        loadSeq++; loading = false;                             // 作废还没载入完的
        viewerPage.setVisibility(View.GONE);
        listPage.setVisibility(View.VISIBLE);
        cur = null;
        refreshList();
    }

    private void refreshList() {
        gridBox.removeAllViews();
        List<PanoStore.Meta> items = store.list();
        emptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        for (int i = 0; i < items.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int k = 0; k < 2; k++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (k == 0) lp.rightMargin = dp(6); else lp.leftMargin = dp(6);
                if (i + k < items.size()) row.addView(card(items.get(i + k)), lp);
                else row.addView(new View(this), lp);
            }
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            rl.bottomMargin = dp(12);
            gridBox.addView(row, rl);
        }
    }

    private View card(final PanoStore.Meta m) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(DualUi.round(0x12FFFFFF, 20, this));
        f.setClipToOutline(true);
        f.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 20f * getResources().getDisplayMetrics().density); }
        });
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        ImageView th = new ImageView(this);
        th.setScaleType(ImageView.ScaleType.CENTER_CROP);
        th.setBackgroundColor(0xFF1A1A1E);
        byte[] tb = store.readThumb(m.id);
        if (tb != null) {
            Bitmap bm = BitmapFactory.decodeByteArray(tb, 0, tb.length);
            if (bm != null) th.setImageBitmap(bm);
        }
        // 缩略图固定 2:1：用一个按宽度定高度的容器
        FrameLayout box = new FrameLayout(this) {
            @Override protected void onMeasure(int w, int h) {
                int ww = MeasureSpec.getSize(w);
                super.onMeasure(MeasureSpec.makeMeasureSpec(ww, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ww / 2, MeasureSpec.EXACTLY));
            }
        };
        box.addView(th, new FrameLayout.LayoutParams(-1, -1));
        col.addView(box, new LinearLayout.LayoutParams(-1, -2));
        TextView nm = DualUi.label(this, m.name, 14, Color.WHITE);
        nm.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        nm.setSingleLine(true); nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nm.setPadding(dp(12), dp(9), dp(38), 0);
        col.addView(nm, new LinearLayout.LayoutParams(-1, -2));
        TextView mt = DualUi.label(this, PanoStore.fmtDate(m.created) + "\n" + PanoStore.fmtSize(m.size) + " · " + m.w + "×" + m.h, 11.5f, 0x80FFFFFF);
        mt.setPadding(dp(12), dp(2), dp(12), dp(11));
        col.addView(mt, new LinearLayout.LayoutParams(-1, -2));
        f.addView(col, new FrameLayout.LayoutParams(-1, -2));
        TextView tag = DualUi.label(this, m.exported > 0 ? "已导出" : "仅本机", 10.5f, m.exported > 0 ? 0xFF30D158 : 0xFFFF9F0A);
        tag.setPadding(dp(8), dp(2), dp(8), dp(2));
        tag.setBackground(DualUi.round(0x8C000000, 9, this));
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        tlp.leftMargin = dp(8); tlp.topMargin = dp(8);
        f.addView(tag, tlp);
        TextView mo = DualUi.label(this, "···", 18, 0xB3FFFFFF);
        mo.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.BOTTOM | Gravity.END);
        f.addView(mo, mlp);
        mo.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { itemMenu(m); } });
        f.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openViewer(m); } });
        return f;
    }

    private void itemMenu(final PanoStore.Meta m) {
        final String[] items = {"打开", "重命名", "导出 / 分享", "删除"};
        dialog().setTitle(m.name).setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                if (which == 0) openViewer(m);
                else if (which == 1) rename(m);
                else if (which == 2) exportMenu(m);
                else confirmDelete(m);
            }
        }).setNegativeButton("取消", null).show();
    }

    // ───────────────────────── 导入 ─────────────────────────

    private void pickImport() {
        if (busy) return;
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT);
        } catch (Exception e) {
            alert("无法打开文件选择器", e.getMessage() == null ? "系统没有提供文件选择器" : e.getMessage());
        }
    }

    /** 进入拍摄页（水平一圈，陀螺仪引导）；需要陀螺仪 */
    private void startShoot() {
        if (busy) return;
        startActivityForResult(new Intent(this, PanoCaptureActivity.class), REQ_SHOOT);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_SHOOT) {
            if (res != RESULT_OK || data == null) return;
            PanoStore.Meta m = store.get(data.getStringExtra(PanoCaptureActivity.EXTRA_ID));
            refreshList();
            if (m != null) openViewer(m);
            String warn = data.getStringExtra("warn");
            if (warn != null && warn.length() > 0) toast(warn);
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) { pendingExportId = null; return; }
        final Uri uri = data.getData();
        if (req == REQ_IMPORT) importUri(uri);
        else if (req == REQ_EXPORT) doExportWrite(uri);
    }

    private String displayName(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) { String n = c.getString(0); if (n != null) return n; }
        } catch (Exception ignore) { } finally { if (c != null) c.close(); }
        String p = uri.getLastPathSegment();
        return p == null ? "全景" : p;
    }

    private void importUri(final Uri uri) {
        busy = true;
        final String name = displayName(uri);
        new Thread(new Runnable() { @Override public void run() {
            byte[] data;
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                if (in == null) throw new java.io.IOException("无法打开文件");
                data = readLimited(in);
            } catch (final Exception e) {
                ui.post(new Runnable() { @Override public void run() { busy = false; alert("导入失败：" + name, e.getMessage() == null ? "读取文件失败" : e.getMessage()); } });
                return;
            } catch (OutOfMemoryError e) {
                ui.post(new Runnable() { @Override public void run() { busy = false; alert("导入失败：" + name, "内存不足，无法读取这个文件"); } });
                return;
            }
            parseThen(name, data, false);
        } }, "pano-import").start();
    }

    private static byte[] readLimited(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[64 * 1024];
        long total = 0; int n;
        try {
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_IMPORT_BYTES) throw new java.io.IOException("文件太大（超过 200 MB）");
                bo.write(buf, 0, n);
            }
        } finally { in.close(); }
        return bo.toByteArray();
    }

    /** 后台解析；不是 2:1 时回到界面问用户 */
    private void parseThen(final String name, final byte[] data, final boolean stretch) {
        PanoStore.Parsed p = null; PanoStore.PanoException err = null;
        try { p = store.parse(name, data, stretch); }
        catch (PanoStore.PanoException e) { err = e; }
        catch (OutOfMemoryError e) { err = new PanoStore.PanoException("内存不足，无法处理这个文件"); }
        final PanoStore.Parsed pp = p; final PanoStore.PanoException ee = err;
        ui.post(new Runnable() { @Override public void run() {
            if (ee instanceof PanoStore.NotTwoToOne) {
                busy = false;
                dialog().setTitle("这张图不是 2:1").setMessage(ee.getMessage() + "\n\n如果这是一张普通照片，强行拉伸成 2:1 会变形；仅当它确实是被压成别的比例的 360° 全景时才建议继续。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("拉伸成 2:1 导入", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                busy = true;
                                new Thread(new Runnable() { @Override public void run() { parseThen(name, data, true); } }, "pano-import").start();
                            }
                        }).show();
            } else if (ee != null) {
                busy = false;
                alert("导入失败：" + name, ee.getMessage());
            } else {
                busy = false;
                previewAndSave(pp);
            }
        } });
    }

    private void previewAndSave(final PanoStore.Parsed p) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        ImageView pv = new ImageView(this);
        pv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap bm = BitmapFactory.decodeByteArray(p.thumb, 0, p.thumb.length);
        if (bm != null) pv.setImageBitmap(bm);
        box.addView(pv, new LinearLayout.LayoutParams(-1, dp(120)));
        final EditText et = new EditText(this);
        et.setText(p.name); et.setSingleLine(true); et.setSelectAllOnFocus(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2);
        elp.topMargin = dp(10);
        box.addView(et, elp);
        StringBuilder info = new StringBuilder(p.w + "×" + p.h + " · " + PanoStore.fmtSize(p.pano.length));
        for (String w : p.warns) info.append("\n").append(w);
        TextView it = DualUi.label(this, info.toString(), 12, 0x99FFFFFF);
        box.addView(it, new LinearLayout.LayoutParams(-2, -2));
        dialog().setTitle("预览").setView(box).setNegativeButton("取消", null)
                .setPositiveButton("保存并查看", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String nm = et.getText().toString().trim();
                        p.name = nm.length() == 0 ? PanoStore.defName() : (nm.length() > 60 ? nm.substring(0, 60) : nm);
                        busy = true;
                        new Thread(new Runnable() { @Override public void run() {
                            PanoStore.Meta m = null; String err = null;
                            try { m = store.add(p); } catch (Exception e) { err = e.getMessage() == null ? "写入失败（存储空间不足？）" : e.getMessage(); }
                            catch (OutOfMemoryError e) { err = "内存不足，无法保存这份全景"; }
                            final PanoStore.Meta mm = m; final String ee = err;
                            ui.post(new Runnable() { @Override public void run() {
                                busy = false;
                                if (mm != null) { refreshList(); openViewer(mm); } else alert("保存失败", ee);
                            } });
                        } }, "pano-save").start();
                    }
                }).show();
    }

    // ───────────────────────── 查看器 ─────────────────────────

    private int maxTexWidth() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            int mc = am == null ? 192 : am.getLargeMemoryClass();
            return mc >= 384 ? 8192 : (mc >= 256 ? 6144 : 4096);
        } catch (Throwable t) { return 4096; }
    }

    private void openViewer(PanoStore.Meta m) {
        if (!PanoGlView.supported(this)) { alert("无法 3D 查看", "这台手机不支持 OpenGL ES 3.0，无法 3D 查看全景；仍可导出文件。"); return; }
        cur = m;
        listPage.setVisibility(View.GONE);
        viewerPage.setVisibility(View.VISIBLE);
        vName.setText(m.name);
        vSub.setText(PanoStore.fmtDate(m.created) + " · " + PanoStore.fmtSize(m.size));
        setBarsHidden(false);
        gl.animate().cancel();
        gl.setAlpha(0f);                                        // 新的全景载入好之前先隐藏，避免闪出上一张的残影
        gl.resetView();
        loadCurrent();
    }

    private void loadCurrent() {
        final PanoStore.Meta m = cur;
        if (m == null) return;
        final int seq = ++loadSeq;
        loading = true;
        vLoading.setVisibility(View.VISIBLE);
        final int maxW = maxTexWidth();
        new Thread(new Runnable() { @Override public void run() {
            Bitmap bm = null; String err = null;
            try {
                String[] ext = new String[1];
                byte[] pano = store.readPanorama(m.id, ext);
                bm = PanoStore.decode(pano, maxW);
                if (bm == null) err = "全景图损坏或内存不足，无法解码";
            } catch (Exception e) { err = e.getMessage() == null ? "读取失败" : e.getMessage(); }
            catch (OutOfMemoryError e) { err = "内存不足，无法显示这张全景"; }
            final Bitmap b = bm; final String ee = err;
            ui.post(new Runnable() { @Override public void run() {
                if (seq != loadSeq) { if (b != null) b.recycle(); return; }      // 用户已经退出 / 换了一份
                loading = false;
                vLoading.setVisibility(View.GONE);
                if (b == null) { alert("打开失败", ee); return; }
                gl.setPanorama(b);
                gl.animate().alpha(1f).setStartDelay(150).setDuration(220).start();
                vHint.animate().cancel();
                vHint.setAlpha(1f);
                vHint.animate().alpha(0f).setStartDelay(3200).setDuration(500).start();
            } });
        } }, "pano-load").start();
    }

    /** 隐藏 / 显示顶栏。注意不能叫 setImmersive：Activity 自己有一个同名的 public 方法，子类写 private 会编译失败 */
    private void setBarsHidden(boolean on) {
        immersive = on;
        topBar.animate().alpha(on ? 0f : 1f).translationY(on ? -dp(20) : 0f).setDuration(260).start();
        topBar.setClickable(!on);
        for (int i = 0; i < topBar.getChildCount(); i++) topBar.getChildAt(i).setEnabled(!on);
    }

    private void viewerMenu() {
        final PanoStore.Meta m = cur;
        if (m == null) return;
        final String[] items = {"全景信息", "重置视角", "重命名", "导出 / 分享", "删除"};
        dialog().setTitle(m.name).setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                if (which == 0) showInfo(m);
                else if (which == 1) gl.resetView();
                else if (which == 2) rename(m);
                else if (which == 3) exportMenu(m);
                else confirmDelete(m);
            }
        }).setNegativeButton("取消", null).show();
    }

    private void showInfo(PanoStore.Meta m) {
        String src = PanoStore.SOURCE_SPHERE.equals(m.source) ? "导入 .sphere" : ("camera".equals(m.source) ? "相机拍摄" : "导入 2:1 全景图");
        StringBuilder sb = new StringBuilder();
        sb.append("名称：").append(m.name).append("\n创建时间：").append(PanoStore.fmtDate(m.created))
                .append("\n文件大小：").append(PanoStore.fmtSize(m.size)).append("（.sphere）\n分辨率：").append(m.w).append(" × ").append(m.h)
                .append("\n来源：").append(src);
        if (m.hasOrig) sb.append("\n原始照片：").append(m.nShots).append(" 张");
        if (m.coverage >= 0) sb.append("\n拍到的范围：").append(Math.round(m.coverage * 100)).append("%");
        sb.append("\n保存状态：").append(m.exported > 0 ? "已导出（" + PanoStore.fmtDate(m.exported) + "）" : "仅在本机，请导出备份");
        alert("全景信息", sb.toString());
    }

    // ───────────────────────── 重命名 / 删除 / 导出 ─────────────────────────

    private void rename(final PanoStore.Meta m) {
        final EditText et = new EditText(this);
        et.setText(m.name); et.setSingleLine(true); et.setSelectAllOnFocus(true); et.setTextColor(Color.WHITE);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(et, new FrameLayout.LayoutParams(-1, -2));
        dialog().setTitle("重命名").setView(f).setNegativeButton("取消", null)
                .setPositiveButton("好", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String nm = et.getText().toString().trim();
                        if (nm.length() == 0) return;
                        if (nm.length() > 60) nm = nm.substring(0, 60);
                        try { store.rename(m.id, nm); m.name = nm; } catch (Exception e) { alert("重命名失败", e.getMessage() == null ? "写入失败" : e.getMessage()); return; }
                        if (cur != null && cur.id.equals(m.id)) { cur.name = nm; vName.setText(nm); }
                        refreshList();
                        toast("已重命名");
                    }
                }).show();
    }

    private void confirmDelete(final PanoStore.Meta m) {
        dialog().setTitle("删除「" + m.name + "」？")
                .setMessage("会从本机删除这份全景。" + (m.exported > 0 ? "你之前导出过 .sphere 文件，那份不受影响。" : "它还没有导出过，删除后无法找回。"))
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try { store.delete(m.id); } catch (Exception e) { alert("删除失败", e.getMessage() == null ? "写入失败" : e.getMessage()); return; }
                        if (cur != null && cur.id.equals(m.id)) showList(); else refreshList();
                        toast("已删除");
                    }
                }).show();
    }

    private void exportMenu(final PanoStore.Meta m) {
        final String[] items = {"导出 .sphere 文件（推荐）", "只导出全景图 JPG（2:1）"};
        dialog().setTitle("导出「" + m.name + "」")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { startExport(m, which == 0 ? "sphere" : "jpg"); }
                }).setNegativeButton("取消", null).show();
    }

    private void startExport(PanoStore.Meta m, String kind) {
        pendingExportId = m.id; pendingExportKind = kind;
        try {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            if (kind.equals("sphere")) { i.setType("application/octet-stream"); i.putExtra(Intent.EXTRA_TITLE, PanoStore.safeFile(m.name) + ".sphere"); }
            else { i.setType("image/jpeg"); i.putExtra(Intent.EXTRA_TITLE, PanoStore.safeFile(m.name) + ".jpg"); }
            startActivityForResult(i, REQ_EXPORT);
        } catch (Exception e) {
            alert("无法导出", e.getMessage() == null ? "系统没有提供保存文件的界面" : e.getMessage());
        }
    }

    private void doExportWrite(final Uri uri) {
        final String id = pendingExportId, kind = pendingExportKind;
        pendingExportId = null;
        if (id == null) return;
        busy = true;
        new Thread(new Runnable() { @Override public void run() {
            String err = null; long size = 0;
            try {
                byte[] bytes;
                if ("sphere".equals(kind)) bytes = store.buildExport(id);
                else {
                    String[] ext = new String[1];
                    bytes = store.readPanorama(id, ext);
                }
                OutputStream os = getContentResolver().openOutputStream(uri, "wt");
                if (os == null) throw new java.io.IOException("无法写入所选位置");
                try { os.write(bytes); os.flush(); } finally { os.close(); }
                size = bytes.length;
                if ("sphere".equals(kind)) store.markExported(id);
            } catch (Exception e) { err = e.getMessage() == null ? "写入失败" : e.getMessage(); }
            catch (OutOfMemoryError e) { err = "内存不足"; }
            final String ee = err; final long sz = size;
            ui.post(new Runnable() { @Override public void run() {
                busy = false;
                if (ee != null) alert("导出失败", ee);
                else { toast("已导出（" + PanoStore.fmtSize(sz) + "）"); if (viewerPage.getVisibility() != View.VISIBLE) refreshList(); }
            } });
        } }, "pano-export").start();
    }
}
