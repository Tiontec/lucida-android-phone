package com.lucida.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 360° 球形全景的数据层（3.5.0）：
 *  - .sphere 文件 = ZIP 容器（和网页版同一格式）：manifest.json、panorama.jpg / png（2:1 等距柱状图）、thumb.jpg，可选 originals/…；
 *    写入用「存储」不压缩（JPEG 本来就压过了），读取兼容「存储」和「deflate」；
 *  - 本地存储：应用私有目录 files/panos/ 里，每份全景一个 <id>.sphere（真实字节）+ <id>.thumb.jpg + 一个 index.json 索引；
 *  - 图片解码：按需缩小（inSampleSize），避免超大全景把内存撑爆。
 * 数据只在本机，不联网。
 */
final class PanoStore {
    static final String FORMAT = "lucida-sphere";
    static final int SPHERE_VER = 1;
    static final String SOURCE_IMAGE = "image", SOURCE_SPHERE = "sphere";

    /** 一份全景的索引信息（列表里显示用） */
    static final class Meta {
        String id, name, source = SOURCE_IMAGE;
        long created, updated, exported, size;
        int w, h;
        boolean hasOrig;
        int nShots;
        double coverage = -1;        // -1 = 未知
    }

    /** 解析好、还没存进本地的一份全景 */
    static final class Parsed {
        String name, source = SOURCE_IMAGE, ext = "jpg";
        int w, h;
        byte[] pano, thumb;
        long created;
        double coverage = -1;
        JSONObject manifest;                                 // 原 manifest（导入 .sphere 时有）
        Map<String, byte[]> extras = new LinkedHashMap<String, byte[]>();   // 其余文件（originals/ 等），原样保留
        List<String> warns = new ArrayList<String>();
    }

    static class PanoException extends Exception {
        PanoException(String m) { super(m); }
    }

    private final File dir;
    private final File indexFile;

    PanoStore(Context c) {
        dir = new File(c.getFilesDir(), "panos");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        indexFile = new File(dir, "index.json");
    }

    // ───────────────────────── 索引 ─────────────────────────

    File sphereFile(String id) { return new File(dir, id + ".sphere"); }
    File thumbFile(String id) { return new File(dir, id + ".thumb.jpg"); }

    /** 读索引：缺文件 / 损坏都当空列表；对应的 .sphere 不在了的条目会被丢掉。按「最近修改」倒序 */
    synchronized List<Meta> list() {
        List<Meta> out = new ArrayList<Meta>();
        try {
            if (indexFile.exists()) {
                JSONArray a = new JSONArray(new String(readAll(new FileInputStream(indexFile)), "UTF-8"));
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null) continue;
                    Meta m = new Meta();
                    m.id = o.optString("id", ""); m.name = o.optString("name", "全景"); m.source = o.optString("source", SOURCE_IMAGE);
                    m.created = o.optLong("created"); m.updated = o.optLong("updated"); m.exported = o.optLong("exported"); m.size = o.optLong("size");
                    m.w = o.optInt("w"); m.h = o.optInt("h"); m.hasOrig = o.optBoolean("hasOrig"); m.nShots = o.optInt("nShots");
                    m.coverage = o.has("coverage") ? o.optDouble("coverage", -1) : -1;
                    if (m.id.length() > 0 && sphereFile(m.id).exists()) out.add(m);
                }
            }
        } catch (Exception ignore) { /* 索引损坏：当空列表 */ }
        Collections.sort(out, new Comparator<Meta>() {
            @Override public int compare(Meta a, Meta b) { return a.updated == b.updated ? 0 : (a.updated < b.updated ? 1 : -1); }
        });
        return out;
    }

    private synchronized void saveIndex(List<Meta> ms) throws IOException {
        JSONArray a = new JSONArray();
        try {
            for (Meta m : ms) {
                JSONObject o = new JSONObject();
                o.put("id", m.id); o.put("name", m.name); o.put("source", m.source);
                o.put("created", m.created); o.put("updated", m.updated); o.put("exported", m.exported); o.put("size", m.size);
                o.put("w", m.w); o.put("h", m.h); o.put("hasOrig", m.hasOrig); o.put("nShots", m.nShots);
                if (m.coverage >= 0) o.put("coverage", m.coverage);
                a.put(o);
            }
        } catch (JSONException e) { throw new IOException(e.getMessage()); }
        File tmp = new File(dir, "index.json.tmp");
        FileOutputStream fo = new FileOutputStream(tmp);
        try { fo.write(a.toString().getBytes("UTF-8")); } finally { fo.close(); }
        if (!tmp.renameTo(indexFile)) {                       // 个别系统不能覆盖式重命名：先删再改
            //noinspection ResultOfMethodCallIgnored
            indexFile.delete();
            if (!tmp.renameTo(indexFile)) throw new IOException("无法写入索引");
        }
    }

    synchronized Meta get(String id) {
        for (Meta m : list()) if (m.id.equals(id)) return m;
        return null;
    }

    /** 把解析好的全景存进本地，返回索引信息 */
    synchronized Meta add(Parsed p) throws IOException, PanoException {
        long now = System.currentTimeMillis();
        long created = p.created > 0 ? p.created : now;
        String id = "p" + Long.toString(now, 36) + Integer.toString((int) (Math.random() * 46656), 36);
        byte[] zip = pack(p.name, p.pano, p.ext, p.w, p.h, p.thumb, p.source, p.coverage, created, now, p.manifest, p.extras);
        FileOutputStream fo = new FileOutputStream(sphereFile(id));
        try { fo.write(zip); } finally { fo.close(); }
        FileOutputStream ft = new FileOutputStream(thumbFile(id));
        try { ft.write(p.thumb); } finally { ft.close(); }
        Meta m = new Meta();
        m.id = id; m.name = p.name; m.source = p.source; m.created = created; m.updated = now; m.size = zip.length;
        m.w = p.w; m.h = p.h; m.coverage = p.coverage; m.nShots = countOriginals(p.manifest); m.hasOrig = m.nShots > 0;
        List<Meta> all = list(); all.add(m);
        saveIndex(all);
        return m;
    }

    synchronized void rename(String id, String name) throws IOException {
        List<Meta> all = list();
        for (Meta m : all) if (m.id.equals(id)) { m.name = name; m.updated = System.currentTimeMillis(); }
        saveIndex(all);
    }

    synchronized void markExported(String id) throws IOException {
        List<Meta> all = list();
        for (Meta m : all) if (m.id.equals(id)) m.exported = System.currentTimeMillis();
        saveIndex(all);
    }

    synchronized void delete(String id) throws IOException {
        List<Meta> all = list();
        List<Meta> keep = new ArrayList<Meta>();
        for (Meta m : all) if (!m.id.equals(id)) keep.add(m);
        //noinspection ResultOfMethodCallIgnored
        sphereFile(id).delete();
        //noinspection ResultOfMethodCallIgnored
        thumbFile(id).delete();
        saveIndex(keep);
    }

    byte[] readThumb(String id) {
        try { return readAll(new FileInputStream(thumbFile(id))); } catch (Exception e) { return null; }
    }

    /** 导出用：重新生成 manifest（名称可能改过），其余文件原样 */
    byte[] buildExport(String id) throws IOException, PanoException {
        Meta m = get(id);
        if (m == null) throw new PanoException("没有找到这份全景的数据");
        Map<String, byte[]> map = readZip(readAll(new FileInputStream(sphereFile(id))));
        JSONObject mf = parseManifest(map);
        if (mf == null) mf = new JSONObject();
        try {
            mf.put("format", FORMAT); mf.put("name", m.name);
            mf.put("modified", iso(System.currentTimeMillis())); mf.put("app", "澄影 Lucida " + BuildConfig.VERSION_NAME);
            if (!mf.has("version")) mf.put("version", SPHERE_VER);
            if (!mf.has("projection")) mf.put("projection", "equirectangular");
        } catch (JSONException ignore) { }
        List<String> names = new ArrayList<String>();
        List<byte[]> datas = new ArrayList<byte[]>();
        names.add("manifest.json");
        try { datas.add(mf.toString(1).getBytes("UTF-8")); } catch (Exception e) { datas.add(mf.toString().getBytes()); }
        for (Map.Entry<String, byte[]> e : map.entrySet()) if (!e.getKey().equals("manifest.json")) { names.add(e.getKey()); datas.add(e.getValue()); }
        return writeZip(names, datas);
    }

    /** 只取全景图本体（导出 JPG 用）。ext[0] 返回 "jpg" 或 "png" */
    byte[] readPanorama(String id, String[] ext) throws IOException, PanoException {
        Map<String, byte[]> map = readZip(readAll(new FileInputStream(sphereFile(id))));
        String pk = findPano(map, parseManifest(map));
        if (pk == null) throw new PanoException("文件里没有找到全景图");
        ext[0] = pk.toLowerCase().endsWith("png") ? "png" : "jpg";
        return map.get(pk);
    }

    // ───────────────────────── 解析导入 ─────────────────────────

    /** 识别文件类型：jpg / png / webp / heic / zip / "" */
    static String sniff(byte[] u) {
        if (u == null || u.length < 4) return "";
        if ((u[0] & 255) == 0xFF && (u[1] & 255) == 0xD8) return "jpg";
        if ((u[0] & 255) == 0x89 && u[1] == 'P' && u[2] == 'N' && u[3] == 'G') return "png";
        if (u[0] == 'P' && u[1] == 'K') return "zip";
        if (u[0] == 'R' && u[1] == 'I' && u[2] == 'F' && u[3] == 'F') return "webp";
        if (u.length > 12 && u[4] == 'f' && u[5] == 't' && u[6] == 'y' && u[7] == 'p') return "heic";
        return "";
    }

    /** 解析导入的文件：.sphere（ZIP）或普通图片。普通图片不是 2:1 时 stretch 为 true 才会拉伸，否则抛出 NotTwoToOne */
    Parsed parse(String fileName, byte[] data, boolean stretch) throws PanoException {
        String kind = sniff(data);
        if (kind.equals("zip")) return parseSphere(fileName, data);
        if (kind.equals("jpg") || kind.equals("png") || kind.equals("webp") || kind.equals("heic")) return parseImage(fileName, data, kind, stretch);
        throw new PanoException("「" + fileName + "」不是 .sphere、JPG 或 PNG 文件");
    }

    /** 宽高比不是 2:1：让界面去问用户要不要拉伸 */
    static final class NotTwoToOne extends PanoException {
        final int w, h;
        NotTwoToOne(String fileName, int w, int h) {
            super("「" + fileName + "」尺寸 " + w + "×" + h + "（宽高比 " + String.format(java.util.Locale.US, "%.2f", w / (double) h) + ":1）。球形全景（等距柱状投影）的宽高比必须是 2:1。");
            this.w = w; this.h = h;
        }
    }

    private Parsed parseSphere(String fileName, byte[] data) throws PanoException {
        Map<String, byte[]> map;
        try { map = readZip(data); } catch (IOException e) { throw new PanoException("无法读取 .sphere：" + (e.getMessage() == null ? "文件损坏" : e.getMessage())); }
        JSONObject mf = parseManifest(map);
        Parsed p = new Parsed();
        if (mf != null) {
            String f = mf.optString("format", FORMAT);
            if (!f.equals(FORMAT)) throw new PanoException("这不是澄影的 .sphere 文件（format=\"" + f + "\"）");
            if (mf.optInt("version", 1) > SPHERE_VER) p.warns.add("这个文件来自更新版本（v" + mf.optInt("version") + "），将尽力读取，部分信息可能无法识别。");
        } else {
            p.warns.add("文件里没有 manifest.json，按压缩包里的全景图读取。");
        }
        String pk = findPano(map, mf);
        if (pk == null) throw new PanoException("文件里没有找到全景图（panorama.jpg）");
        byte[] pano = map.get(pk);
        int[] wh = bounds(pano);
        if (wh == null) throw new PanoException("全景图损坏：图片无法解码（文件损坏或格式不支持）");
        p.pano = pano; p.ext = pk.toLowerCase().endsWith("png") ? "png" : "jpg"; p.w = wh[0]; p.h = wh[1];
        byte[] th = map.get("thumb.jpg");
        if (th == null || !sniff(th).equals("jpg")) th = makeThumb(pano);
        p.thumb = th;
        p.source = SOURCE_SPHERE;
        p.name = mf != null && mf.optString("name", "").trim().length() > 0 ? mf.optString("name").trim() : stripExt(fileName);
        if (p.name.length() == 0) p.name = defName();
        if (mf != null) {
            p.manifest = mf;
            if (mf.has("coverage")) p.coverage = mf.optDouble("coverage", -1);
            String cr = mf.optString("created", "");
            long t = parseIso(cr);
            p.created = t > 0 ? t : System.currentTimeMillis();
        } else p.created = System.currentTimeMillis();
        for (Map.Entry<String, byte[]> e : map.entrySet()) {
            String k = e.getKey();
            if (k.equals("manifest.json") || k.equals(pk) || k.equals("thumb.jpg")) continue;
            p.extras.put(k, e.getValue());
        }
        return p;
    }

    private Parsed parseImage(String fileName, byte[] data, String kind, boolean stretch) throws PanoException {
        int[] wh = bounds(data);
        if (wh == null) throw new PanoException("「" + fileName + "」图片无法解码（文件损坏或格式不支持）");
        Parsed p = new Parsed();
        int w = wh[0], h = wh[1];
        byte[] pano = data; String ext = kind.equals("png") ? "png" : "jpg";
        double ratio = w / (double) h;
        if (Math.abs(ratio - 2.0) > 0.04 || !(kind.equals("jpg") || kind.equals("png"))) {
            if (Math.abs(ratio - 2.0) > 0.04 && !stretch) throw new NotTwoToOne(fileName, w, h);
            // 拉伸成 2:1，或把 WebP / HEIC 转成 JPG（统一存成 JPG / PNG，保证网页版也能打开）
            Bitmap src = decode(data, 8192);
            if (src == null) throw new PanoException("「" + fileName + "」图片无法解码（文件损坏或格式不支持）");
            int ow = Math.min(src.getWidth(), 8192), oh = Math.max(1, ow / 2);
            if (Math.abs(ratio - 2.0) <= 0.04) oh = Math.max(1, (int) Math.round(ow / ratio));
            Bitmap out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
            new Canvas(out).drawBitmap(src, new Rect(0, 0, src.getWidth(), src.getHeight()), new Rect(0, 0, ow, oh), new Paint(Paint.FILTER_BITMAP_FLAG));
            if (src != out) src.recycle();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            out.compress(Bitmap.CompressFormat.JPEG, 92, bo);
            out.recycle();
            pano = bo.toByteArray(); ext = "jpg"; w = ow; h = oh;
            if (Math.abs(ratio - 2.0) > 0.04) p.warns.add("已把原图拉伸成 2:1。");
            else p.warns.add("已转成 JPG 保存。");
        }
        p.pano = pano; p.ext = ext; p.w = w; p.h = h;
        p.thumb = makeThumb(pano);
        p.name = stripExt(fileName);
        if (p.name.length() == 0) p.name = defName();
        p.created = System.currentTimeMillis();
        return p;
    }

    // ───────────────────────── 图片工具 ─────────────────────────

    /** 只读尺寸，不解码像素；失败返回 null */
    static int[] bounds(byte[] d) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(d, 0, d.length, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        return new int[]{o.outWidth, o.outHeight};
    }

    /** 解码并缩小到宽度不超过 maxW（用 inSampleSize 先粗缩，再精确缩）；失败返回 null */
    static Bitmap decode(byte[] d, int maxW) {
        int[] wh = bounds(d);
        if (wh == null) return null;
        int sample = 1;
        while (wh[0] / (sample * 2) >= maxW) sample *= 2;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap b;
        try { b = BitmapFactory.decodeByteArray(d, 0, d.length, o); } catch (OutOfMemoryError e) { return null; }
        if (b == null) return null;
        if (b.getWidth() > maxW) {
            int nh = Math.max(1, Math.round(b.getHeight() * (maxW / (float) b.getWidth())));
            try {
                Bitmap s = Bitmap.createScaledBitmap(b, maxW, nh, true);
                if (s != b) b.recycle();
                b = s;
            } catch (OutOfMemoryError e) { return b; }
        }
        return b;
    }

    /** 320×160 的 JPEG 缩略图 */
    static byte[] makeThumb(byte[] pano) throws PanoException {
        Bitmap src = decode(pano, 640);
        if (src == null) throw new PanoException("生成缩略图失败（图片无法解码）");
        Bitmap t = Bitmap.createBitmap(320, 160, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(t);
        c.drawColor(0xFF111111);
        c.drawBitmap(src, new Rect(0, 0, src.getWidth(), src.getHeight()), new Rect(0, 0, 320, 160), new Paint(Paint.FILTER_BITMAP_FLAG));
        src.recycle();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        t.compress(Bitmap.CompressFormat.JPEG, 80, bo);
        t.recycle();
        return bo.toByteArray();
    }

    // ───────────────────────── ZIP / manifest ─────────────────────────

    /** 读 ZIP → 文件名到字节（兼容「存储」和「deflate」；忽略目录条目） */
    static Map<String, byte[]> readZip(byte[] zip) throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        ZipInputStream zi = new ZipInputStream(new ByteArrayInputStream(zip));
        try {
            ZipEntry e;
            while ((e = zi.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                out.put(e.getName(), readAll(zi, false));
            }
        } finally { zi.close(); }
        if (out.isEmpty()) throw new IOException("不是有效的 ZIP / .sphere 文件");
        return out;
    }

    /** 写 ZIP：全部用「存储」不压缩 */
    static byte[] writeZip(List<String> names, List<byte[]> datas) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream zo = new ZipOutputStream(bo);
        zo.setMethod(ZipOutputStream.STORED);
        for (int i = 0; i < names.size(); i++) {
            byte[] d = datas.get(i);
            ZipEntry e = new ZipEntry(names.get(i));
            e.setMethod(ZipEntry.STORED);
            e.setSize(d.length); e.setCompressedSize(d.length);
            CRC32 crc = new CRC32(); crc.update(d, 0, d.length);
            e.setCrc(crc.getValue());
            zo.putNextEntry(e);
            zo.write(d, 0, d.length);
            zo.closeEntry();
        }
        zo.close();
        return bo.toByteArray();
    }

    static JSONObject parseManifest(Map<String, byte[]> map) throws IllegalStateException {
        byte[] raw = map.get("manifest.json");
        if (raw == null) return null;
        try { return new JSONObject(new String(raw, "UTF-8")); } catch (Exception e) { return null; }
    }

    static String findPano(Map<String, byte[]> map, JSONObject mf) {
        if (mf != null) {
            JSONObject f = mf.optJSONObject("files");
            String nm = f == null ? null : f.optString("panorama", null);
            if (nm != null && map.containsKey(nm)) return nm;
        }
        String[] pref = {"panorama.jpg", "panorama.jpeg", "panorama.png"};
        for (String k : pref) if (map.containsKey(k)) return k;
        for (String k : map.keySet()) {
            String l = k.toLowerCase();
            if ((l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png")) && !l.startsWith("thumb.") && !l.startsWith("originals/")) return k;
        }
        return null;
    }

    private static int countOriginals(JSONObject mf) {
        if (mf == null) return 0;
        JSONArray a = mf.optJSONArray("originals");
        return a == null ? 0 : a.length();
    }

    private static byte[] pack(String name, byte[] pano, String ext, int w, int h, byte[] thumb, String source, double coverage,
                               long created, long now, JSONObject old, Map<String, byte[]> extras) throws PanoException {
        try {
            JSONObject mf = new JSONObject();
            mf.put("format", FORMAT); mf.put("version", SPHERE_VER); mf.put("app", "澄影 Lucida " + BuildConfig.VERSION_NAME);
            mf.put("name", name); mf.put("created", iso(created)); mf.put("modified", iso(now));
            mf.put("projection", "equirectangular"); mf.put("width", w); mf.put("height", h); mf.put("hfov", 360); mf.put("vfov", 180);
            JSONObject files = new JSONObject();
            files.put("panorama", "panorama." + ext); files.put("thumb", "thumb.jpg");
            mf.put("files", files);
            mf.put("panoramaBytes", pano.length); mf.put("source", source);
            if (coverage >= 0) mf.put("coverage", Math.round(coverage * 10000) / 10000.0);
            if (old != null) {                                  // 导入的 .sphere：保留拼接信息和原始照片清单
                if (old.has("stitch")) mf.put("stitch", old.get("stitch"));
                if (old.has("originals")) mf.put("originals", old.get("originals"));
            }
            List<String> names = new ArrayList<String>();
            List<byte[]> datas = new ArrayList<byte[]>();
            names.add("manifest.json"); datas.add(mf.toString(1).getBytes("UTF-8"));
            names.add("panorama." + ext); datas.add(pano);
            names.add("thumb.jpg"); datas.add(thumb);
            for (Map.Entry<String, byte[]> e : extras.entrySet()) { names.add(e.getKey()); datas.add(e.getValue()); }
            return writeZip(names, datas);
        } catch (Exception e) {
            throw new PanoException("打包失败：" + e.getMessage());
        }
    }

    // ───────────────────────── 小工具 ─────────────────────────

    static byte[] readAll(InputStream in) throws IOException { return readAll(in, true); }

    static byte[] readAll(InputStream in, boolean close) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(Math.max(32, in.available()));
        byte[] buf = new byte[64 * 1024];
        int n;
        try { while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); } finally { if (close) in.close(); }
        return bo.toByteArray();
    }

    static String stripExt(String name) {
        if (name == null) return "";
        int s = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        String b = s >= 0 ? name.substring(s + 1) : name;
        int d = b.lastIndexOf('.');
        return (d > 0 ? b.substring(0, d) : b).trim();
    }

    static String defName() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        return String.format(java.util.Locale.US, "全景 %04d-%02d-%02d %02d:%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1,
                c.get(java.util.Calendar.DAY_OF_MONTH), c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE));
    }

    static String safeFile(String n) {
        String s = (n == null ? "" : n).replaceAll("[\\\\/:*?\"<>|\\u0000-\\u001f]", "_").trim();
        if (s.length() > 60) s = s.substring(0, 60);
        return s.length() == 0 ? "panorama" : s;
    }

    static String iso(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(ms));
    }

    static long parseIso(String s) {
        if (s == null || s.length() < 10) return 0;
        String[] fmts = {"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'"};
        for (String p : fmts) {
            try {
                java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(p, java.util.Locale.US);
                f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                return f.parse(s).getTime();
            } catch (Exception ignore) { }
        }
        return 0;
    }

    static String fmtSize(long n) {
        if (n >= 1048576) return String.format(java.util.Locale.US, n >= 10485760 ? "%.0f MB" : "%.1f MB", n / 1048576.0);
        return Math.max(1, Math.round(n / 1024.0)) + " KB";
    }

    static String fmtDate(long ms) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(ms);
        return String.format(java.util.Locale.US, "%d年%d月%d日 %02d:%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1,
                c.get(java.util.Calendar.DAY_OF_MONTH), c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE));
    }
}
