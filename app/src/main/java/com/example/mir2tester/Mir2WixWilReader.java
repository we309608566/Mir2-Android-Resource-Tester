package com.example.mir2tester;

import android.graphics.Bitmap;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;

/**
 * Android port of the original Delphi TWMImages loader (WIL.pas + wmUtil.pas).
 * WIL carries its own palette; WIX carries the image offsets.
 */
public final class Mir2WixWilReader {
    public static final class Image {
        public final int index, offset, width, height, px, py, bits;
        Image(int i, int o, int w, int h, int x, int y) {
            index=i; offset=o; width=w; height=h; px=x; py=y; bits=8;
        }
    }

    private final ByteBuffer wil;
    private final int wilLength;
    private final int[] offsets;
    private final int imageHeaderBytes;
    private final int dataStart;
    private final byte[] paletteArgb;

    private Mir2WixWilReader(ByteBuffer data, int[] imageOffsets, int headerBytes,
                             int firstImageOffset, byte[] palette) {
        wil=data.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
        wilLength=wil.limit();
        offsets=imageOffsets;
        imageHeaderBytes=headerBytes;
        dataStart=firstImageOffset;
        paletteArgb=palette;
    }

    public static Mir2WixWilReader open(byte[] wix, byte[] wilBytes) throws IOException {
        if (wilBytes==null) throw new IOException("WIL data is null");
        return openBuffer(wix,ByteBuffer.wrap(wilBytes));
    }

    public static Mir2WixWilReader open(byte[] wix, File wilFile) throws IOException {
        if (wilFile==null || !wilFile.isFile()) throw new IOException("WIL file does not exist");
        long size=wilFile.length();
        if(size<1080L) throw new IOException("WIL file shorter than legacy 1080-byte header");
        if(size>Integer.MAX_VALUE) throw new IOException("WIL file exceeds ByteBuffer's 2GB address limit");
        try(FileInputStream in=new FileInputStream(wilFile); FileChannel channel=in.getChannel()) {
            return openBuffer(wix,channel.map(FileChannel.MapMode.READ_ONLY,0,size));
        }
    }

    private static Mir2WixWilReader openBuffer(byte[] wix, ByteBuffer source) throws IOException {
        if(wix==null || wix.length<48) throw new IOException("WIX header shorter than 48 bytes");
        if(source==null || source.limit()<1080) throw new IOException("WIL file shorter than 1080 bytes");
        ByteBuffer data=source.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer idx=ByteBuffer.wrap(wix).order(ByteOrder.LITTLE_ENDIAN);

        // wmUtil.TWMImageHeader: Title[40], ImageCount, ColorCount, PaletteSize, VerFlag.
        // WIL.pas sets btVersion=1 when VerFlag=0 and rewinds the final DWORD:
        // legacy palette starts at byte 56 and each TWMImageInfo header is 8 bytes.
        // Newer records keep VerFlag: palette starts at 60 and image headers are 12 bytes.
        int versionFlag=data.limit()>=60 ? data.getInt(56) : 0;
        boolean legacy=(versionFlag==0);
        int paletteOffset=legacy?56:60;
        int imageHeaderBytes=legacy?8:12;
        int firstImageOffset=paletteOffset+1024;
        if(data.limit()<firstImageOffset) throw new IOException("WIL palette/header is truncated");

        long count=idx.getInt(44)&0xffffffffL;
        int wixIndexStart=legacy?48:52;
        if(count>1_000_000L || wixIndexStart+count*4L>wix.length)
            throw new IOException("Invalid WIX image count/index table: "+count);

        // WIL.pas reads MainPalette from this WIL file, not from a global shared palette.
        // TRgbQuad on disk is B,G,R,reserved. Delphi surfaces use palette index 0 as transparent.
        byte[] palette=new byte[256*4];
        for(int i=0;i<256;i++) {
            int p=paletteOffset+i*4;
            int b=data.get(p)&255, g=data.get(p+1)&255, r=data.get(p+2)&255;
            int a=(i==0)?0:255;
            int q=i*4;
            palette[q]=(byte)r; palette[q+1]=(byte)g; palette[q+2]=(byte)b; palette[q+3]=(byte)a;
        }

        int[] offsets=new int[(int)count];
        for(int i=0;i<offsets.length;i++) {
            long off=idx.getInt(wixIndexStart+i*4)&0xffffffffL;
            if(off==0) offsets[i]=0;
            else if(off<firstImageOffset) throw new IOException("WIX offset precedes WIL image data at index "+i+": "+off);
            else if(off>data.limit()-imageHeaderBytes) throw new IOException("WIX offset outside WIL at index "+i+": "+off);
            else offsets[i]=(int)off;
        }
        return new Mir2WixWilReader(data,offsets,imageHeaderBytes,firstImageOffset,palette);
    }

    public int imageCount(){return offsets.length;}

    private int nextOffset(int index,int current) {
        int next=wilLength;
        for(int i=index+1;i<offsets.length;i++) {
            int candidate=offsets[i];
            if(candidate>current && candidate<next) next=candidate;
        }
        return next;
    }

    private int rowStride(int width,int height,int pixelBytes) {
        int tight=width*height;
        int alignedRow=(width+3)&~3;
        int aligned=alignedRow*height;
        // Delphi WidthBytes() is DWORD aligned in LoadDxImage. Some client WILs
        // were written tightly packed; choose only when the indexed record proves it.
        return pixelBytes==aligned ? alignedRow : width;
    }

    public Image imageInfo(int index) throws IOException {
        if(index<0 || index>=offsets.length) throw new IndexOutOfBoundsException("image "+index);
        int off=offsets[index];
        if(off==0) return null;
        if(off<dataStart || off>wilLength-imageHeaderBytes)
            throw new IOException("WIL image header outside file at index "+index);
        int w=wil.getShort(off)&0xffff, h=wil.getShort(off+2)&0xffff;
        int px=wil.getShort(off+4), py=wil.getShort(off+6);
        if(w<=0 || h<=1) return null;
        if(w>4096 || h>4096) throw new IOException("Unreasonable WIL image dimensions "+w+"x"+h);
        int next=nextOffset(index,off);
        long pixelBytes=(long)next-off-imageHeaderBytes;
        long tight=(long)w*h;
        long aligned=(long)((w+3)&~3)*h;
        if(pixelBytes<tight) throw new IOException("Image record truncated at index "+index
                +" ("+pixelBytes+" bytes for "+w+"x"+h+")");
        if(pixelBytes!=tight && pixelBytes!=aligned && pixelBytes<aligned)
            throw new IOException("Unsupported WIL row layout at index "+index);
        return new Image(index,off,w,h,px,py);
    }

    /** Decode bottom-up indexed 8-bit pixels, preserving WIL palette-index transparency. */
    public int[] decodePixels(int index) throws IOException {
        Image im=imageInfo(index);
        if(im==null) return null;
        int next=nextOffset(index,im.offset);
        int pixelBytes=next-im.offset-imageHeaderBytes;
        int stride=rowStride(im.width,im.height,pixelBytes);
        int p=im.offset+imageHeaderBytes;
        int[] pixels=new int[im.width*im.height];
        for(int y=im.height-1;y>=0;y--) {
            for(int x=0;x<im.width;x++) {
                int ci=wil.get(p++)&255, q=ci*4;
                int r=paletteArgb[q]&255, g=paletteArgb[q+1]&255;
                int b=paletteArgb[q+2]&255, a=paletteArgb[q+3]&255;
                pixels[y*im.width+x]=(a<<24)|(r<<16)|(g<<8)|b;
            }
            p+=stride-im.width; // DWORD row padding is at the end of each bottom-up row.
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
