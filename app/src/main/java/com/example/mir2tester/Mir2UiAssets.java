package com.example.mir2tester;

import android.graphics.Bitmap;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Loads real original ChrSel/Prguse libraries from the fixed local client directory. */
public final class Mir2UiAssets {
    private final Mir2WixWilReader chrSel;
    private final Mir2WixWilReader prgUse;
    private final Mir2WixWilReader main;
    private final String sourceSummary;

    private Mir2UiAssets(Mir2WixWilReader chrSel, Mir2WixWilReader prgUse, Mir2WixWilReader main, String summary) {
        this.chrSel = chrSel;
        this.prgUse = prgUse;
        this.main = main;
        this.sourceSummary = summary;
    }

    public static Mir2UiAssets load() throws IOException {
        File root = new File("/storage/emulated/0/mir2");
        if (!root.isDirectory()) throw new IOException("素材根目录不存在：/storage/emulated/0/mir2");
        Loaded chr = loadLibrary(root, "chrsel", 260);
        Loaded prg = loadLibrary(root, "prguse", 65);
        Loaded main = null;
        try { main = loadLibrary(root, "main", 65); } catch (IOException ignored) { }
        String mainSummary = main == null ? "Main 缺失（角色背景不可用）" :
                "Main " + main.reader.imageCount() + " 张；来源 " + main.directory;
        return new Mir2UiAssets(chr.reader, prg.reader, main == null ? null : main.reader,
                "ChrSel " + chr.reader.imageCount() + " 张 / Prguse " + prg.reader.imageCount()
                        + " 张 / " + mainSummary + "；来源 " + chr.directory + "、" + prg.directory);
    }

    private static final class Loaded {
        final Mir2WixWilReader reader;
        final String directory;
        Loaded(Mir2WixWilReader r, String d) { reader = r; directory = d; }
    }

    private static Loaded loadLibrary(File root, String base, int requiredIndex) throws IOException {
        List<File> dirs = new ArrayList<>();
        dirs.add(root);
        StringBuilder rejected = new StringBuilder();
        for (int i = 0; i < dirs.size(); i++) {
            File dir = dirs.get(i);
            File[] children = dir.listFiles();
            if (children == null) continue;
            File wix = null, wil = null;
            for (File child : children) {
                if (child.isDirectory()) {
                    if (dirs.size() < 20000) dirs.add(child);
                    continue;
                }
                String name = child.getName().toLowerCase(Locale.ROOT);
                if (name.equals(base + ".wix")) wix = child;
                else if (name.equals(base + ".wil")) wil = child;
            }
            if (wix == null || wil == null) continue;
            if (wix.length() < 48 || wil.length() < 1080) {
                rejected.append(dir.getAbsolutePath()).append(" [WIX=").append(wix.length())
                        .append(" bytes, WIL=").append(wil.length()).append(" bytes]; ");
                continue;
            }
            if (isGitLfsPointer(wil)) {
                rejected.append(dir.getAbsolutePath()).append(" [WIL 是 Git LFS 指针文件]; ");
                continue;
            }
            try {
                byte[] wixBytes = readAll(wix);
                Mir2WixWilReader reader = Mir2WixWilReader.open(wixBytes, wil, Mir2Palette.rgba());
                if (reader.imageCount() <= requiredIndex) {
                    rejected.append(dir.getAbsolutePath()).append(" [图片索引不足：")
                            .append(reader.imageCount()).append("]; ");
                    continue;
                }
                return new Loaded(reader, dir.getAbsolutePath());
            } catch (Exception e) {
                rejected.append(dir.getAbsolutePath()).append(" [").append(e.getMessage()).append("]; ");
            }
        }
        String label = base.equals("chrsel") ? "ChrSel" : "Prguse";
        throw new IOException("未找到可解码的原版 " + label + ".wil/.wix（需要图片索引 " + requiredIndex
                + "）。检查结果：" + (rejected.length() == 0 ? "目录中没有同目录成对文件" : rejected.toString())
                + "；请确认 /storage/emulated/0/mir2/ 中的 WIL 是完整素材文件，不是 0KB 或 133 字节 LFS 指针。");
    }

    private static boolean isGitLfsPointer(File file) throws IOException {
        byte[] head = new byte[(int)Math.min(64L, file.length())];
        try (FileInputStream in = new FileInputStream(file)) {
            int n = in.read(head);
            if (n <= 0) return false;
            String text = new String(head, 0, n, StandardCharsets.US_ASCII);
            return text.startsWith("version https://git-lfs.github.com/spec/v1");
        }
    }

    private static byte[] readAll(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[32768];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    public Bitmap chrSel(int index) throws IOException { return chrSel.decode(index); }
    public Bitmap prgUse(int index) throws IOException { return prgUse.decode(index); }
    public Bitmap main(int index) throws IOException { return main == null ? null : main.decode(index); }
    public int chrSelCount() { return chrSel.imageCount(); }
    public int prgUseCount() { return prgUse.imageCount(); }
    public String sourceSummary() { return sourceSummary; }
}
