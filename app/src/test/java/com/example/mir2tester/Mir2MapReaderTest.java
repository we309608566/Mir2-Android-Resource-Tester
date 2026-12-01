package com.example.mir2tester;

import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class Mir2MapReaderTest {
    private byte[] fixture(int stride) {
        byte[] data=new byte[52+stride];
        ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort(0,(short)1); b.putShort(2,(short)1);
        b.putShort(52,(short)0x0001); b.putShort(54,(short)0x0002); b.putShort(56,(short)0x8003);
        data[58]=1; data[59]=2; data[60]=(byte)0x83; data[61]=4; data[62]=5; data[63]=6;
        if(stride>=14){data[64]=1;data[65]=2;}
        return data;
    }
    @Test public void decodesClassicTwelveByteCell() throws Exception {
        Mir2MapReader.MapData map=Mir2MapReader.decode(fixture(12));
        assertEquals(1,map.width); assertEquals(1,map.height); assertEquals(12,map.bytesPerTile);
        Mir2MapReader.Tile t=map.at(0,0);
        assertEquals(0,t.back); assertEquals(1,t.middle); assertEquals(2,t.object);
        assertEquals(3,t.animation); assertTrue(t.blend); assertFalse(t.canStand); assertTrue(t.highWall);
    }
    @Test public void decodesFourteenByteVariantFileIndices() throws Exception {
        Mir2MapReader.Tile t=Mir2MapReader.decode(fixture(14)).at(0,0);
        assertEquals(2,t.backFile); assertEquals(3,t.middleFile);
    }
    @Test public void middleTileFlagDoesNotBlockMovement() throws Exception {
        byte[] data=fixture(12);
        ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort(52,(short)1); b.putShort(54,(short)0x8002); b.putShort(56,(short)3);
        data[58]=0; data[59]=0;
        assertTrue(Mir2MapReader.decode(data).at(0,0).canStand);
    }
    @Test public void closedDoorBlocksAndOpenDoorAddsDoorFrameOffset() throws Exception {
        byte[] data=fixture(12);
        ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort(52,(short)1); b.putShort(54,(short)2); b.putShort(56,(short)3);
        data[58]=(byte)0x81; data[59]=2;
        Mir2MapReader.Tile closed=Mir2MapReader.decode(data).at(0,0);
        assertFalse(closed.canStand);
        data[59]=(byte)0x82;
        Mir2MapReader.Tile open=Mir2MapReader.decode(data).at(0,0);
        assertTrue(open.canStand);
        assertEquals(2,open.doorImageOffset);
    }

    @Test public void rejectsTruncatedMap() {
        try { Mir2MapReader.decode(new byte[51]); fail("expected IOException"); }
        catch(java.io.IOException expected) { assertTrue(expected.getMessage().contains("52")); }
    }
}