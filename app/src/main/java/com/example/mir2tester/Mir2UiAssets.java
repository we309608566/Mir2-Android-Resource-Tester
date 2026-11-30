package com.example.mir2tester;

import android.graphics.Bitmap;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads the two original character-selection UI libraries by their real legacy
 * library names. The WIX/WIL decoder and palette are shared with the game view.
 */
public final class Mir2UiAssets {
    private final Mir2WixWilReader chrSel;
    private final Mir2WixWilReader prgUse;

    private Mir2UiAssets(Mir2WixWilReader chrSel, Mir2WixWilReader prgUse) {
        this.chrSel = chrSel;
        this.prgUse = prgUse;
    }

    public static Mir2UiAssets load() throws IOException {
        File root = new File("/storage/emulated/0/mir2");
        if (!root.isDirectory()) throw new IOException("素材目录不存在：/storage/emulated/0/mir2");
        File[] chr = findPair(root, "chrsel");
        File[] prg = findPair(root, "prguse");
        if (chr == null) throw new IOException("缺少原版 ChrSel.wil / ChrSel.wix");
        if (prg == null) throw new IOException("缺少原版 Prguse.wil / Prguse.wix");
        return new Mir2UiAssets(open(chr), open(prg));
    }

    private static Mir2WixWilReader open(File[] pair) throws IOException {
        byte[] wix = readAll(pair[0]);
        return Mir2WixWilReader.open(wix, pair[1], Mir2Palette.rgba());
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

    private static File[] findPair(File root, String base) throws IOException {
        File wix = null, wil = null;
        List<File> pending = new ArrayList<>();
        pending.add(root);
        for (int i = 0; i < pending.size(); i++) {
            File dir = pending.get(i);
            File[] children = dir.listFiles();
            if (children == null) continue;
            for (File child : children) {
                if (child.isDirectory()) {
                    if (pending.size() < 20000) pending.add(child);
                    continue;
                }
                String name = child.getName().toLowerCase(java.util.Locale.ROOT);
                if (name.equals(base + ".wix")) wix = child;
                else if (name.equals(base + ".wil")) wil = child;
            }
            if (wix != null && wil != null) return new File[]{wix, wil};
        }
        return wix != null && wil != null ? new File[]{wix, wil} : null;
    }

    public Bitmap chrSel(int index) throws IOException { return chrSel.decode(index); }
    public Bitmap prgUse(int index) throws IOException { return prgUse.decode(index); }
    public int chrSelCount() { return chrSel.imageCount(); }
    public int prgUseCount() { return prgUse.imageCount(); }
}
