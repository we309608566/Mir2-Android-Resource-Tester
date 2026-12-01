package com.example.mir2tester;

import android.graphics.Bitmap;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;

/** WIX index and WIL image decoder, ported against jootm2 frontend/gfx/wil.mjs. */
public final class Mir2WixWilReader {
    public static final class Image {
        public final int index, offset, width, height, px, py, bits;
        Image(int i, int o, int w, int h, int x, int y, int b) {
            index=i; offset=o; width=w; height=h; px=x; py=y; bits=b;
        }
    }

    // WIL is memory-mapped on Android so large client libraries do not occupy Java heap.
    private final ByteBuffer wil;
    private final int wilLength;
    private final int[] offsets;
    private final byte[] palette;

    private Mir2WixWilReader(ByteBuffer wil, int[] offsets, byte[] palette) {
        this.wil=wil.asReadOnlyBuffer();
        this.wilLength=wil.limit();
        this.offsets=offsets;
        this.palette=palette;
    }

    /** In-memory overload used by small fixtures and unit tests. */
    public static Mir2WixWilReader open(byte[] wix, byte[] wil, byte[] rgbaPalette) throws IOException {
        if (wil==null) throw new IOException("WIL data is null");
        return openBuffer(wix, ByteBuffer.wrap(wil), rgbaPalette);
    }

    /** File-backed overload used on device; maps the WIL without copying the whole file into heap. */
    public static Mir2WixWilReader open(byte[] wix, File wilFile, byte[] rgbaPalette) throws IOException {
        if (wilFile==null || !wilFile.isFile()) throw new IOException("WIL file does not exist");
        long size=wilFile.length();
        if (size<1080L) throw new IOException("WIL file shorter than 1080-byte image-data header");
        if (size>Integer.MAX_VALUE) throw new IOException("WIL file exceeds ByteBuffer's 2GB address limit");
        try (FileInputStream in=new FileInputStream(wilFile);
             FileChannel channel=in.getChannel()) {
            ByteBuffer mapped=channel.map(FileChannel.MapMode.READ_ONLY,0,size);
            return openBuffer(wix,mapped,rgbaPalette);
        }
    }

    private static Mir2WixWilReader openBuffer(byte[] wix, ByteBuffer wil, byte[] rgbaPalette) throws IOException {
        if (wix==null || wix.length<48) throw new IOException("WIX header shorter than 48 bytes");
        if (wil==null || wil.limit()<1080) throw new IOException("WIL file shorter than 1080-byte image-data header");
        if (rgbaPalette==null || rgbaPalette.length<1024) throw new IOException("Palette must contain 256 RGBA entries");
        ByteBuffer b=ByteBuffer.wrap(wix).order(ByteOrder.LITTLE_ENDIAN);
        long count=b.getInt(44)&0xffffffffL;
        if (count>1_000_000L || 48L+count*4L>wix.length) throw new IOException("Invalid WIX image count "+count);
        int[] offsets=new int[(int)count];
        int wilLength=wil.limit();
        for(int i=0;i<offsets.length;i++) {
            long off=b.getInt(48+i*4)&0xffffffffL;
            if(off<1080L) offsets[i]=0;
            else if(off>wilLength-8L) throw new IOException("WIX offset outside WIL at image "+i+": "+off);
            else offsets[i]=(int)off;
        }
        return new Mir2WixWilReader(wil,offsets,rgbaPalette.clone());
    }

    public int imageCount(){ return offsets.length; }

    private int nextOffset(int index, int current) {
        for(int i=index+1;i<offsets.length;i++) if(offsets[i]>current) return offsets[i];
        return wilLength;
    }

    public Image imageInfo(int index) throws IOException {
        if(index<0 || index>=offsets.length) throw new IndexOutOfBoundsException("image "+index);
        int off=offsets[index];
        if(off==0) return null;
        if(off<0 || off>wilLength-8) throw new IOException("WIL image header outside file at index "+index);
        ByteBuffer b=wil.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
        int w=b.getShort(off)&0xffff, h=b.getShort(off+2)&0xffff;
        int px=b.getShort(off+4), py=b.getShort(off+6);
        if(w<=0 || h<=1) return null; // Match jootm2: 1-pixel-high placeholder images are skipped.
        if(w>4096 || h>4096) throw new IOException("Unreasonable WIL image dimensions "+w+"x"+h);
        int next=nextOffset(index,off);
        long span=(long)next-off;
        long pixelCount=(long)w*h;
        if(span<8L+pixelCount) throw new IOException("Image record truncated at index "+index);
        // Original Delphi WIL.pas loads indexed 8-bit pixels through MainPalette;
        // row storage may be tightly packed or DWORD-aligned (WidthBytes).
        // Do not infer 16-bit pixels from a large gap to the next WIX offset.
        return new Image(index,off,w,h,px,py,8);
    }

    /** Returns Android ARGB pixels, independently testable without Bitmap runtime. */
    public int[] decodePixels(int index) throws IOException {
        Image im=imageInfo(index);
        if(im==null) return null;
        int next=nextOffset(index,im.offset);
        int span=next-im.offset;
        int p=im.offset+8;
        int[] pixels=new int[im.width*im.height];
        int tightRow=im.width*(im.bits/8);
        int aligned8Row=((8*im.width+31)>>5)<<2;
        boolean padded8=im.bits==8 && (span-8)!=im.width*im.height
                && (span-8)==aligned8Row*im.height;
        int rowPadding=padded8 ? aligned8Row-im.width : 0;
        if(im.bits==16 && span-8 < (long)tightRow*im.height)
            throw new IOException("16-bit pixels exceed WIL record at index "+index);
        if(im.bits==8 && !padded8 && span-8 < (long)im.width*im.height)
            throw new IOException("8-bit pixels exceed WIL record at index "+index);

        // Original JS skips 8-bit row padding at the START of each bottom-up row.
        for(int y=im.height-1;y>=0;y--) {
            if(padded8) p+=rowPadding;
            for(int x=0;x<im.width;x++) {
                int argb;
                if(im.bits==8) {
                    int ci=wil.get(p++)&255, q=ci*4;
                    int r=palette[q]&255, g=palette[q+1]&255, bl=palette[q+2]&255, a=palette[q+3]&255;
                    argb=(a<<24)|(r<<16)|(g<<8)|bl;
                } else {
                    int v=(wil.get(p)&255)|((wil.get(p+1)&255)<<8); p+=2;
                    int r=(v&0xf800)>>8, g=(v&0x07e0)>>3, bl=(v&0x001f)<<3;
                    argb=(r==0 && g==0 && bl==0)?0: (0xff000000)|(r<<16)|(g<<8)|bl;
                }
                pixels[y*im.width+x]=argb;
            }
        }
        return pixels;
    }

    public Bitmap decode(int index) throws IOException {
        Image im=imageInfo(index);
        if(im==null) return null;
        int[] pixels=decodePixels(index);
        Bitmap bitmap=Bitmap.createBitmap(im.width,im.height,Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels,0,im.width,0,0,im.width,im.height);
        return bitmap;
    }
}
