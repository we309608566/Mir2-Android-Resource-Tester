package com.example.mir2tester;

import java.io.*;
import java.nio.*;
import java.util.*;

/** Binary MAP reader matching Delphi MapUnit.pas: 52-byte header, x-major 12-byte TMapInfo records. */
public final class Mir2MapReader {
    public static final int HEADER_SIZE = 52;
    public static final class Tile {
        public final int x,y,back,middle,object,doorIndex,doorOffset,doorImageOffset,animation,animationTick,objectFile,light,backFile,middleFile;
        public final boolean canStand, highWall, blend;
        Tile(int x,int y,int back,int middle,int object,int doorIndex,int doorOffset,int animation,int animationTick,int objectFile,int light,int backFile,int middleFile) {
            this.x=x; this.y=y; this.back=decodeImage(back); this.middle=decodeImage(middle); this.object=decodeImage(object);
            this.doorIndex=doorIndex; this.doorOffset=doorOffset;
            // Match PlayScn.pas: a high doorOffset plus nonzero low doorIndex bits advances the object frame.
            this.doorImageOffset=((doorOffset&0x80)!=0 && (doorIndex&0x7f)>0)?(doorOffset&0x7f):0;
            // Delphi TMap.CanMove checks background + foreground flags and then the door-open bit; middle tiles do not block movement.
            this.canStand=(back&0x8000)==0 && (object&0x8000)==0
                    && ((doorIndex&0x80)==0 || (doorOffset&0x80)!=0);
            this.highWall=(object&0x8000)!=0;
            this.animation=animation&0x7f; this.blend=(animation&0x80)!=0; this.animationTick=animationTick;
            this.objectFile=objectFile==0?0:objectFile+1; this.light=light;
            this.backFile=backFile==0?0:backFile+1; this.middleFile=middleFile==0?0:middleFile+1;
        }
        private static int decodeImage(int value) { int n=value&0x7fff; return n>0?n-1:-1; }
    }
    public static final class MapData {
        public final int width,height,bytesPerTile;
        public final Tile[][] tiles;
        MapData(int w,int h,int b,Tile[][] t){width=w;height=h;bytesPerTile=b;tiles=t;}
        public Tile at(int x,int y){return x>=0&&x<width&&y>=0&&y<height?tiles[x][y]:null;}
    }
    private Mir2MapReader(){}
    public static MapData decode(byte[] bytes) throws IOException {
        if(bytes==null||bytes.length<HEADER_SIZE) throw new IOException("MAP header shorter than 52 bytes");
        ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int w=b.getShort(0)&0xffff, h=b.getShort(2)&0xffff;
        if(w<1||h<1||w>2048||h>2048) throw new IOException("Invalid MAP dimensions "+w+"x"+h);
        long cells=(long)w*h, payload=bytes.length-HEADER_SIZE;
        if(payload%cells!=0) throw new IOException("MAP payload is not evenly divisible by tile count");
        int stride=(int)(payload/cells);
        if(stride<12) throw new IOException("Unsupported MAP tile stride "+stride);
        Tile[][] tiles=new Tile[w][h]; int off=HEADER_SIZE;
        for(int x=0;x<w;x++) for(int y=0;y<h;y++) {
            int back=b.getShort(off)&0xffff; off+=2;
            int middle=b.getShort(off)&0xffff; off+=2;
            int object=b.getShort(off)&0xffff; off+=2;
            int door=b.get(off++), doorOffset=b.get(off++);
            int anim=b.get(off++), tick=b.get(off++);
            int objectFile=b.get(off++), light=b.get(off++);
            int backFile=0,middleFile=0;
            if(stride>=14){backFile=b.get(off++);middleFile=b.get(off++);off+=stride-14;}
            else off+=stride-12;
            tiles[x][y]=new Tile(x,y,back,middle,object,door,doorOffset,anim,tick,objectFile,light,backFile,middleFile);
        }
        return new MapData(w,h,stride,tiles);
    }
    public static MapData read(InputStream in,long maxBytes) throws IOException {
        try(InputStream input=in; ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[65536]; int n; while((n=input.read(buf))!=-1){if((long)out.size()+n>maxBytes)throw new IOException("MAP exceeds size limit");out.write(buf,0,n);}
            return decode(out.toByteArray());
        }
    }
}