package com.example.mir2tester;

import android.graphics.Bitmap;
import android.graphics.Color;
import java.io.*;
import java.nio.*;
import java.util.*;

/** WIX index and WIL image decoder. Palette is the 256*4 RGBA table from jootm2 palette.mjs. */
public final class Mir2WixWilReader {
    public static final class Image { public final int index,offset,width,height,px,py,bits; Image(int i,int o,int w,int h,int x,int y,int b){index=i;offset=o;width=w;height=h;px=x;py=y;bits=b;} }
    private final byte[] wil; private final int[] offsets; private final byte[] rgbaPalette;
    private Mir2WixWilReader(byte[] wil,int[] offsets,byte[] palette){this.wil=wil;this.offsets=offsets;this.rgbaPalette=palette;}
    public static Mir2WixWilReader open(byte[] wix,byte[] wil,byte[] rgbaPalette) throws IOException {
        if(wix==null||wix.length<48)throw new IOException("WIX header shorter than 48 bytes");
        if(wil==null||wil.length<8)throw new IOException("WIL file is empty or truncated");
        if(rgbaPalette==null||rgbaPalette.length<1024)throw new IOException("Palette must contain 256 RGBA entries");
        ByteBuffer b=ByteBuffer.wrap(wix).order(ByteOrder.LITTLE_ENDIAN);
        long count=b.getInt(44)&0xffffffffL;
        if(count>1_000_000||48L+count*4L>wix.length)throw new IOException("Invalid WIX image count "+count);
        int[] offsets=new int[(int)count];
        for(int i=0;i<offsets.length;i++){long off=b.getInt(48+i*4)&0xffffffffL; offsets[i]=off<1080?0:(off>wil.length-8?-1:(int)off); if(offsets[i]<0)throw new IOException("WIX offset out of range at image "+i);}
        return new Mir2WixWilReader(wil,offsets,rgbaPalette.clone());
    }
    public int imageCount(){return offsets.length;}
    public Image imageInfo(int index) throws IOException {
        if(index<0||index>=offsets.length)throw new IndexOutOfBoundsException("image "+index);
        int off=offsets[index]; if(off==0)return null;
        ByteBuffer b=ByteBuffer.wrap(wil).order(ByteOrder.LITTLE_ENDIAN);
        int w=b.getShort(off)&0xffff,h=b.getShort(off+2)&0xffff,px=b.getShort(off+4),py=b.getShort(off+6);
        if(w==0||h<=1||w>4096||h>4096)return null;
        int next=wil.length;
        for(int i=index+1;i<offsets.length;i++)if(offsets[i]>off){next=offsets[i];break;}
        long span=(long)next-off, eight=8L+(long)w*h, sixteen=8L+2L*w*h;
        int bits=span>=sixteen?16:8;
        if(span<eight)throw new IOException("Image record truncated at index "+index);
        if(bits==16&&span<sixteen)bits=8;
        return new Image(index,off,w,h,px,py,bits);
    }
    public Bitmap decode(int index) throws IOException {
        Image im=imageInfo(index); if(im==null)return null;
        int next=wil.length; for(int i=index+1;i<offsets.length;i++)if(offsets[i]>im.offset){next=offsets[i];break;}
        int span=next-im.offset, p=im.offset+8;
        int[] pixels=new int[im.width*im.height];
        int bytesPerPixel=im.bits==8?1:2;
        int tightRow=im.width*bytesPerPixel;
        int alignedRow=(tightRow+3)&~3;
        int rowStride=(span-8 >= (long)alignedRow*im.height)?alignedRow:tightRow;
        if(span-8 < (long)tightRow*im.height) throw new IOException("Image pixels exceed record at index "+index);
        // WIL rows are stored bottom-up; consume each row's padding AFTER its pixels.
        for(int y=im.height-1;y>=0;y--){
            for(int x=0;x<im.width;x++){
                int argb;
                if(im.bits==8){int ci=wil[p++]&255, q=ci*4;int r=rgbaPalette[q]&255,g=rgbaPalette[q+1]&255,bl=rgbaPalette[q+2]&255,a=rgbaPalette[q+3]&255;argb=Color.argb(a,r,g,bl);}
                else {int v=(wil[p]&255)|((wil[p+1]&255)<<8);p+=2;int r=((v&0xf800)>>8)&255,g=((v&0x07e0)>>3)&255,bl=((v&0x001f)<<3)&255;argb=(r==0&&g==0&&bl==0)?Color.TRANSPARENT:Color.rgb(r,g,bl);}
                pixels[y*im.width+x]=argb;
            }
            p += rowStride-tightRow;
        }
        Bitmap bitmap=Bitmap.createBitmap(im.width,im.height,Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels,0,im.width,0,0,im.width,im.height); return bitmap;
    }
}