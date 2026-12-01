package com.example.mir2tester;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Assert;
import org.junit.Test;

public class Mir2WixWilReaderTest {
    private static final class Fixture {
        final byte[] wix, wil;
        Fixture(byte[] x, byte[] l) { wix=x; wil=l; }
    }

    private static Fixture fixture(boolean legacy,int width,int height,byte[] rows) {
        int paletteOffset=legacy?56:60;
        int imageHeader=legacy?8:12;
        int imageOffset=paletteOffset+1024;
        byte[] wil=new byte[imageOffset+imageHeader+rows.length];
        ByteBuffer w=ByteBuffer.wrap(wil).order(ByteOrder.LITTLE_ENDIAN);
        w.putInt(44,1); // TWMImageHeader.ImageCount
        w.putInt(48,256); // TWMImageHeader.ColorCount
        w.putInt(52,1024); // TWMImageHeader.PaletteSize
        w.putInt(56,legacy?0:1); // TWMImageHeader.VerFlag; old format palette begins at 56
        for(int i=0;i<256;i++) {
            int p=paletteOffset+i*4;
            wil[p]=(byte)0;       // B
            wil[p+1]=(byte)0;     // G
            wil[p+2]=(byte)i;     // R
            wil[p+3]=(byte)0;     // reserved; Delphi uses palette index 0 as transparent
        }
        w.putShort(imageOffset,(short)width);
        w.putShort(imageOffset+2,(short)height);
        w.putShort(imageOffset+4,(short)-2);
        w.putShort(imageOffset+6,(short)7);
        if(!legacy) w.putInt(imageOffset+8,0); // 12-byte TWMImageInfo record includes the pointer field
        System.arraycopy(rows,0,wil,imageOffset+imageHeader,rows.length);

        int wixHeader=legacy?48:52;
        byte[] wix=new byte[wixHeader+4];
        ByteBuffer x=ByteBuffer.wrap(wix).order(ByteOrder.LITTLE_ENDIAN);
        x.putInt(44,1);
        if(!legacy) x.putInt(48,1); // TWMIndexHeader.VerFlag
        x.putInt(wixHeader,imageOffset);
        return new Fixture(wix,wil);
    }

    @Test public void readsLegacyEightByteImageHeaderAndWixOffsetsAt48() throws Exception {
        Fixture f=fixture(true,2,2,new byte[]{1,2,3,4});
        Mir2WixWilReader r=Mir2WixWilReader.open(f.wix,f.wil);
        Mir2WixWilReader.Image im=r.imageInfo(0);
        Assert.assertEquals(1,r.imageCount());
        Assert.assertEquals(2,im.width);
        Assert.assertEquals(2,im.height);
        Assert.assertEquals(-2,im.px);
        Assert.assertEquals(7,im.py);
        Assert.assertEquals(8,im.bits);
    }

    @Test public void readsNewTwelveByteImageHeaderAndWixOffsetsAt52() throws Exception {
        Fixture f=fixture(false,2,2,new byte[]{1,2,3,4});
        Mir2WixWilReader r=Mir2WixWilReader.open(f.wix,f.wil);
        Assert.assertEquals(2,r.imageInfo(0).width);
        Assert.assertEquals(4,r.decodePixels(0).length);
    }

    @Test public void decodesDwordPaddedBottomUpRowsAndPerWilPalette() throws Exception {
        // Width 3 has a 4-byte row stride. File stores bottom row first, padding after each row.
        byte[] rows={4,5,6,99,1,2,3,99};
        Fixture f=fixture(true,3,2,rows);
        Mir2WixWilReader r=Mir2WixWilReader.open(f.wix,f.wil);
        int[] pixels=r.decodePixels(0);
        Assert.assertEquals(6,pixels.length);
        Assert.assertEquals(1,(pixels[0]>>>16)&255);
        Assert.assertEquals(2,(pixels[1]>>>16)&255);
        Assert.assertEquals(3,(pixels[2]>>>16)&255);
        Assert.assertEquals(4,(pixels[3]>>>16)&255);
        Assert.assertEquals(5,(pixels[4]>>>16)&255);
        Assert.assertEquals(6,(pixels[5]>>>16)&255);
        Assert.assertEquals(255,pixels[0]>>>24); // index 1 is opaque
    }

    @Test public void paletteIndexZeroIsTransparentButBlackRgbIsNotGloballyDiscarded() throws Exception {
        Fixture f=fixture(true,2,2,new byte[]{0,1,2,3});
        Mir2WixWilReader r=Mir2WixWilReader.open(f.wix,f.wil);
        int[] pixels=r.decodePixels(0);
        Assert.assertEquals(0,pixels[2]>>>24); // palette index zero
        Assert.assertEquals(255,pixels[3]>>>24);
    }

    @Test public void decodesFromMemoryMappedWILFile() throws Exception {
        Fixture f=fixture(true,2,2,new byte[]{1,2,3,4});
        File temp=File.createTempFile("mir2-wil-",".wil");
        temp.deleteOnExit();
        try(FileOutputStream out=new FileOutputStream(temp)){out.write(f.wil);}
        Mir2WixWilReader r=Mir2WixWilReader.open(f.wix,temp);
        Assert.assertEquals(4,r.decodePixels(0).length);
    }

    @Test(expected=java.io.IOException.class)
    public void rejectsWixOffsetOutsideWil() throws Exception {
        Fixture f=fixture(true,2,2,new byte[]{1,2,3,4});
        ByteBuffer.wrap(f.wix).order(ByteOrder.LITTLE_ENDIAN).putInt(48,f.wil.length+100);
        Mir2WixWilReader.open(f.wix,f.wil);
    }

    @Test(expected=java.io.IOException.class)
    public void rejectsTruncatedWixIndexArray() throws Exception {
        Fixture f=fixture(true,2,2,new byte[]{1,2,3,4});
        byte[] broken=new byte[48];
        ByteBuffer.wrap(broken).order(ByteOrder.LITTLE_ENDIAN).putInt(44,1);
        Mir2WixWilReader.open(broken,f.wil);
    }
}
