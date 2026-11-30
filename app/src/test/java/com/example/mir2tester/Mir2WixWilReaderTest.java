package com.example.mir2tester;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Assert;
import org.junit.Test;

public class Mir2WixWilReaderTest {
    private static final int DATA_OFFSET=1080;

    private static byte[] wix(int offset) {
        byte[] bytes=new byte[52];
        ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(44,1);
        b.putInt(48,offset);
        return bytes;
    }

    private static byte[] palette() {
        byte[] p=new byte[1024];
        for(int i=0;i<256;i++) {
            p[i*4]=(byte)i; p[i*4+1]=0; p[i*4+2]=0; p[i*4+3]=(byte)255;
        }
        return p;
    }

    private static byte[] wil(int width,int height,byte[] data) {
        byte[] bytes=new byte[DATA_OFFSET+8+data.length];
        ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort(DATA_OFFSET,(short)width);
        b.putShort(DATA_OFFSET+2,(short)height);
        b.putShort(DATA_OFFSET+4,(short)-2);
        b.putShort(DATA_OFFSET+6,(short)7);
        System.arraycopy(data,0,bytes,DATA_OFFSET+8,data.length);
        return bytes;
    }

    @Test public void readsWixCountAndImageAnchors() throws Exception {
        byte[] data={1,2,3,4,5,6};
        Mir2WixWilReader r=Mir2WixWilReader.open(wix(DATA_OFFSET),wil(3,2,data),palette());
        Mir2WixWilReader.Image im=r.imageInfo(0);
        Assert.assertEquals(1,r.imageCount());
        Assert.assertEquals(3,im.width);
        Assert.assertEquals(2,im.height);
        Assert.assertEquals(-2,im.px);
        Assert.assertEquals(7,im.py);
        Assert.assertEquals(8,im.bits);
    }

    @Test public void decodesEightBitPaletteAndBottomUpRows() throws Exception {
        // 3 pixels + 1 leading pad byte per row. Source order is bottom row then top row.
        byte[] data={99,1,2,3,99,4,5,6};
        Mir2WixWilReader r=Mir2WixWilReader.open(wix(DATA_OFFSET),wil(3,2,data),palette());
        int[] pixels=r.decodePixels(0);
        Assert.assertEquals(6,pixels.length);
        Assert.assertEquals(4,(pixels[0]>>>16)&255);
        Assert.assertEquals(5,(pixels[1]>>>16)&255);
        Assert.assertEquals(6,(pixels[2]>>>16)&255);
        Assert.assertEquals(1,(pixels[3]>>>16)&255);
        Assert.assertEquals(2,(pixels[4]>>>16)&255);
        Assert.assertEquals(3,(pixels[5]>>>16)&255);
    }

    @Test public void decodesSixteenBitRgb565AndBlackTransparency() throws Exception {
        // 1x2 pixels, stored bottom-up: red then green.
        byte[] data={0x00,(byte)0xf8,(byte)0xe0,0x07};
        Mir2WixWilReader r=Mir2WixWilReader.open(wix(DATA_OFFSET),wil(1,2,data),palette());
        Assert.assertEquals(16,r.imageInfo(0).bits);
        int[] pixels=r.decodePixels(0);
        Assert.assertEquals(0xff00fc00,pixels[0]); // green is placed on the top output row
        Assert.assertEquals(0xfff80000,pixels[1]); // red is placed on the bottom output row
    }

    @Test public void decodesFromMemoryMappedWILFile() throws Exception {
        byte[] data={1,2,3,4};
        byte[] wilBytes=wil(2,2,data);
        File temp=File.createTempFile("mir2-wil-", ".wil");
        temp.deleteOnExit();
        try(FileOutputStream out=new FileOutputStream(temp)){out.write(wilBytes);}
        Mir2WixWilReader r=Mir2WixWilReader.open(wix(DATA_OFFSET),temp,palette());
        int[] pixels=r.decodePixels(0);
        Assert.assertEquals(4,pixels.length);
        Assert.assertEquals(3,(pixels[0]>>>16)&255);
        Assert.assertEquals(4,(pixels[1]>>>16)&255);
        Assert.assertEquals(1,(pixels[2]>>>16)&255);
        Assert.assertEquals(2,(pixels[3]>>>16)&255);
    }

    @Test(expected=java.io.IOException.class)
    public void rejectsWixOffsetOutsideWil() throws Exception {
        Mir2WixWilReader.open(wix(DATA_OFFSET+100),wil(2,2,new byte[]{1,2,3,4}),palette());
    }

    @Test(expected=java.io.IOException.class)
    public void rejectsTruncatedWixIndexArray() throws Exception {
        byte[] broken=new byte[48];
        ByteBuffer.wrap(broken).order(ByteOrder.LITTLE_ENDIAN).putInt(44,1);
        Mir2WixWilReader.open(broken,wil(2,2,new byte[]{1,2,3,4}),palette());
    }
}
