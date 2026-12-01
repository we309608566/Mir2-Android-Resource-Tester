package com.example.mir2tester;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.os.SystemClock;
import androidx.documentfile.provider.DocumentFile;
import java.io.*;
import java.util.*;

/** Native Canvas map viewport with local WIL textures, player sprite and continuous touch joystick. */
public final class Mir2GameView extends View {
    private final DocumentFile root;
    private final Runnable onExit;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Mir2Movement movement = new Mir2Movement();
    private Mir2MapReader.MapData map;
    private Mir2WixWilReader tiles, smtiles, objects, hum;
    private final LinkedHashMap<String, Bitmap> cache = new LinkedHashMap<>(128,0.75f,true);
    private long cachedBitmapBytes;
    private static final long MAX_BITMAP_CACHE_BYTES = 64L*1024L*1024L;
    private final Map<String, Mir2WixWilReader> libraries = new HashMap<>();
    private String status = "正在读取本地传奇资源…";
    private float playerX, playerY, joyX, joyY, joyBaseX, joyBaseY;
    private boolean joystickHeld;
    private long lastFrame;
    private int facing = 4;
    private long walkStartedAt;
    private float scale = 1f;

    public Mir2GameView(Context context, DocumentFile root, Runnable onExit) {
        super(context);
        this.root = root;
        this.onExit = onExit;
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
        setFocusable(true);
        loadResources();
    }

    private void loadResources() {
        try {
            List<DocumentFile> files = new ArrayList<>();
            collect(root, files, 0);
            DocumentFile mapFile = find(files, "0.map");
            if (mapFile == null) {
                for (DocumentFile f : files) if (f.getName()!=null && f.getName().toLowerCase(Locale.ROOT).endsWith(".map")) { mapFile=f; break; }
            }
            if (mapFile == null) throw new IOException("没有找到 Map/0.map 或其他 .map 文件");
            try (InputStream in = getContext().getContentResolver().openInputStream(mapFile.getUri())) {
                if (in == null) throw new IOException("无法打开 " + mapFile.getName());
                map = Mir2MapReader.read(in, 64L*1024*1024);
            }
            float[] spawn = findNearestWalkable(map, map.width / 2, map.height / 2);
            playerX = spawn[0];
            playerY = spawn[1];
            tiles = openLibrary(files, "tiles");
            smtiles = openLibrary(files, "smtiles");
            objects = openLibrary(files, "objects");
            hum = openLibrary(files, "hum");
            loadReferencedLibraries(files, map);
            status = "地图 " + map.width + "×" + map.height + " · MAP " + map.bytesPerTile + " bytes/tile"
                    + " · tiles " + (tiles!=null) + " · smtiles " + (smtiles!=null)
                    + " · objects " + (objects!=null) + " · hum " + (hum!=null);
        } catch (Exception e) {
            status = "资源加载失败：" + e.getMessage();
        }
        invalidate();
    }

    /** Pick the closest walkable tile; map center is often occupied by scenery or blocked. */
    private static float[] findNearestWalkable(Mir2MapReader.MapData data, int startX, int startY) {
        int sx=Math.max(0,Math.min(data.width-1,startX));
        int sy=Math.max(0,Math.min(data.height-1,startY));
        boolean[][] seen=new boolean[data.width][data.height];
        ArrayDeque<int[]> queue=new ArrayDeque<>();
        queue.add(new int[]{sx,sy}); seen[sx][sy]=true;
        final int[] dx={0,1,0,-1,1,1,-1,-1};
        final int[] dy={-1,0,1,0,-1,1,1,-1};
        while(!queue.isEmpty()) {
            int[] pos=queue.removeFirst();
            Mir2MapReader.Tile tile=data.at(pos[0],pos[1]);
            if(tile!=null && tile.canStand) return new float[]{pos[0],pos[1]};
            for(int i=0;i<8;i++) {
                int nx=pos[0]+dx[i], ny=pos[1]+dy[i];
                if(nx>=0 && nx<data.width && ny>=0 && ny<data.height && !seen[nx][ny]) {
                    seen[nx][ny]=true; queue.addLast(new int[]{nx,ny});
                }
            }
        }
        return new float[]{sx,sy};
    }

    /** Load only the extra tile libraries actually referenced by this map. */
    private void loadReferencedLibraries(List<DocumentFile> files, Mir2MapReader.MapData data) {
        Set<String> required=new HashSet<>();
        for(int x=0;x<data.width;x++) for(int y=0;y<data.height;y++) {
            Mir2MapReader.Tile t=data.at(x,y);
            if(t.backFile>0) required.add("tiles"+t.backFile);
            if(t.middleFile>0) required.add("smtiles"+t.middleFile);
            if(t.objectFile>0) required.add("objects"+t.objectFile);
        }
        for(String key:required) {
            if(!libraries.containsKey(key)) openLibrary(files,key);
        }
    }

    private static void collect(DocumentFile dir, List<DocumentFile> out, int depth) {
        if (dir==null || depth>6 || !dir.isDirectory()) return;
        for (DocumentFile f : dir.listFiles()) {
            if (f.isDirectory()) collect(f,out,depth+1);
            else out.add(f);
        }
    }
    private static DocumentFile find(List<DocumentFile> files, String name) {
        for (DocumentFile f:files) if (name.equalsIgnoreCase(f.getName())) return f;
        return null;
    }
    private Mir2WixWilReader openLibrary(List<DocumentFile> files, String key) {
        String wixName=key+".wix", wilName=key+".wil";
        DocumentFile wix=find(files,wixName), wil=find(files,wilName);
        if (wix==null || wil==null) return null;
        try {
            byte[] ix=readAll(wix,32*1024*1024);
            File wilPath=new File(wil.getUri().getPath());
            Mir2WixWilReader lib=Mir2WixWilReader.open(ix,wilPath,Mir2Palette.rgba());
            libraries.put(key,lib);
            return lib;
        } catch(Exception e) { status=key+" 素材库读取失败："+e.getMessage(); return null; }
    }
    private byte[] readAll(DocumentFile f,long limit) throws IOException {
        try(InputStream in=getContext().getContentResolver().openInputStream(f.getUri()); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            if(in==null)throw new IOException("无法打开 "+f.getName());
            byte[] buf=new byte[65536]; int n;
            while((n=in.read(buf))!=-1){if((long)out.size()+n>limit)throw new IOException(f.getName()+" 超过读取上限");out.write(buf,0,n);}
            return out.toByteArray();
        }
    }
    private Bitmap texture(Mir2WixWilReader lib,String key,int index) {
        if(lib==null || index<0) return null;
        String cacheKey=key+":"+index;
        if(cache.containsKey(cacheKey)) return cache.get(cacheKey);
        try {
            Bitmap b=lib.decode(index);
            cache.put(cacheKey,b);
            if(b!=null) cachedBitmapBytes+=b.getByteCount();
            trimTextureCache(cacheKey);
            return b;
        } catch(Exception ignored) {
            cache.put(cacheKey,null);
            trimTextureCache(cacheKey);
            return null;
        }
    }

    /** Keep decoded textures bounded; WIL bytes themselves are memory-mapped. */
    private void trimTextureCache(String protectedKey) {
        if(cachedBitmapBytes<=MAX_BITMAP_CACHE_BYTES)return;
        Iterator<Map.Entry<String,Bitmap>> it=cache.entrySet().iterator();
        while(cachedBitmapBytes>MAX_BITMAP_CACHE_BYTES && it.hasNext()) {
            Map.Entry<String,Bitmap> entry=it.next();
            if(entry.getKey().equals(protectedKey))continue;
            Bitmap old=entry.getValue();
            if(old!=null) {
                cachedBitmapBytes-=old.getByteCount();
                if(!old.isRecycled())old.recycle();
            }
            it.remove();
        }
    }
    private Mir2WixWilReader library(Mir2WixWilReader base, String key, int fileIndex) {
        String suffix=fileIndex==0?"":String.valueOf(fileIndex);
        return suffix.isEmpty()?base:libraries.get(key+suffix);
    }

    private void drawLayer(Canvas c, Mir2WixWilReader lib, String key, int gx, int gy, int index, int fileIndex, float left, float top, boolean bottomAlign) {
        if(index<0)return;
        String suffix=fileIndex==0?"":String.valueOf(fileIndex);
        Mir2WixWilReader target=library(lib,key,fileIndex);
        Bitmap b=texture(target,key+suffix,index);
        if(b==null)return;
        float y=bottomAlign?top+32*scale-b.getHeight()*scale:top;
        c.drawBitmap(b,null,new RectF(left,y,left+b.getWidth()*scale,y+b.getHeight()*scale),paint);
    }

    /** Object-layer animation and additive blend placement mirror frontend/map/MapActor.mjs. */
    private void drawObjectLayer(Canvas c, Mir2MapReader.Tile tile, int gx, int gy, float left, float top, long now) {
        if(tile.object<0)return;
        Mir2WixWilReader target=library(objects,"objects",tile.objectFile);
        String suffix=tile.objectFile==0?"":String.valueOf(tile.objectFile);
        int image=tile.object;
        if(tile.animation>0) image+=(int)((now/200L)%tile.animation);
        Bitmap bitmap=texture(target,"objects"+suffix,image);
        if(bitmap==null)return;
        float x=left, y=top+32*scale-bitmap.getHeight()*scale;
        if(tile.animation>0 && tile.blend) {
            try {
                Mir2WixWilReader.Image info=target.imageInfo(image);
                if(info!=null){x=left+(info.px-2)*scale;y=top+(info.py-68)*scale;}
            } catch(Exception ignored) {}
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
            c.drawBitmap(bitmap,null,new RectF(x,y,x+bitmap.getWidth()*scale,y+bitmap.getHeight()*scale),paint);
            paint.setXfermode(null);
        } else {
            c.drawBitmap(bitmap,null,new RectF(x,y,x+bitmap.getWidth()*scale,y+bitmap.getHeight()*scale),paint);
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now=SystemClock.uptimeMillis();
        if(lastFrame==0)lastFrame=now;
        float dt=Math.min(0.05f,(now-lastFrame)/1000f); lastFrame=now;
        if(map!=null && movement.isActive()) {
            float speed=movement.getSpeed(2.8f,4.6f);
            float nx=playerX+movement.getMapVelocityX(speed)*dt;
            float ny=playerY+movement.getMapVelocityY(speed)*dt;
            Mir2MapReader.Tile target=map.at(Math.round(nx),Math.round(ny));
            if(target!=null && target.canStand){playerX=nx;playerY=ny;}
            postInvalidateOnAnimation();
        }
        canvas.drawColor(Color.rgb(19,25,20));
        // Use the full available gameplay viewport. The 48x32 tile geometry is
        // projected as an isometric diamond instead of stretching a static map.
        scale=Math.max(0.55f,Math.min(getWidth()/960f,getHeight()/540f));
        float tw=48*scale, th=32*scale;
        float cx=getWidth()/2f, cy=getHeight()*0.46f;
        if(map!=null) {
            // One screen pixel can be reached by changes in either map axis.
            // Expand both world-axis ranges enough to cover all four viewport corners.
            int worldRadius=(int)Math.ceil((getWidth()/(48f*scale)+getHeight()/(32f*scale))*0.72f)+3;
            float cameraX=clampCamera(playerX,map.width,worldRadius);
            float cameraY=clampCamera(playerY,map.height,worldRadius);
            int left=Math.max(0,(int)Math.floor(cameraX)-worldRadius), right=Math.min(map.width-1,(int)Math.ceil(cameraX)+worldRadius);
            int top=Math.max(0,(int)Math.floor(cameraY)-worldRadius), bottom=Math.min(map.height-1,(int)Math.ceil(cameraY)+worldRadius);
            // Ground and middle layers are complete tile passes.
            for(int y=top;y<=bottom;y++) for(int x=left;x<=right;x++) {
                Mir2MapReader.Tile t=map.at(x,y);
                float sx=cx+((x-cameraX)-(y-cameraY))*24f*scale-24f*scale;
                float sy=cy+((x-cameraX)+(y-cameraY))*16f*scale-16f*scale;
                drawLayer(canvas,tiles,"tiles",x,y,t.back,t.backFile,sx,sy,false);
            }
            for(int y=top;y<=bottom;y++) for(int x=left;x<=right;x++) {
                Mir2MapReader.Tile t=map.at(x,y);
                float sx=cx+((x-cameraX)-(y-cameraY))*24f*scale-24f*scale;
                float sy=cy+((x-cameraX)+(y-cameraY))*16f*scale-16f*scale;
                drawLayer(canvas,smtiles,"smtiles",x,y,t.middle,t.middleFile,sx,sy,false);
            }
            // Isometric foreground ordering follows diagonals of x+y.
            int playerDiagonal=Math.round(playerX+playerY);
            boolean playerDrawn=false;
            for(int diagonal=left+top;diagonal<=right+bottom;diagonal++) {
                for(int x=left;x<=right;x++) {
                    int y=diagonal-x;
                    if(y<top || y>bottom) continue;
                    Mir2MapReader.Tile t=map.at(x,y);
                    float sx=cx+((x-cameraX)-(y-cameraY))*24f*scale-24f*scale;
                    float sy=cy+((x-cameraX)+(y-cameraY))*16f*scale-16f*scale;
                    drawObjectLayer(canvas,t,x,y,sx,sy,now);
                }
                if(!playerDrawn && diagonal>=playerDiagonal) {
                    float playerScreenX=cx+((playerX-cameraX)-(playerY-cameraY))*24f*scale;
                    float playerScreenY=cy+((playerX-cameraX)+(playerY-cameraY))*16f*scale;
                    drawPlayer(canvas,playerScreenX,playerScreenY,tw,th,now);
                    playerDrawn=true;
                }
            }
            if(!playerDrawn) {
                float playerScreenX=cx+((playerX-cameraX)-(playerY-cameraY))*24f*scale;
                float playerScreenY=cy+((playerX-cameraX)+(playerY-cameraY))*16f*scale;
                drawPlayer(canvas,playerScreenX,playerScreenY,tw,th,now);
            }
        }
        drawJoystick(canvas);
        paint.setColor(Color.WHITE);paint.setTextSize(14*getResources().getDisplayMetrics().density);paint.setStyle(Paint.Style.FILL);
        canvas.drawText(status,16,getHeight()-16,paint);
        paint.setColor(0xFFE8D2A0);paint.setTextSize(12*getResources().getDisplayMetrics().density);
        canvas.drawText(movement.isRunning()?"跑步":"行走",joyBaseX>0?joyBaseX-20:92*getResources().getDisplayMetrics().density,
                joyBaseY>0?joyBaseY-72:getHeight()-184*getResources().getDisplayMetrics().density,paint);
        paint.setColor(0xFFE8D2A0);paint.setTextSize(16*getResources().getDisplayMetrics().density);
        canvas.drawText("返回",getWidth()-72,42,paint);
    }

    private static float clampCamera(float value,int mapSize,int radius) {
        if(mapSize<=1)return 0f;
        int safeRadius=Math.min(radius,Math.max(0,(mapSize-1)/2));
        float min=safeRadius, max=mapSize-1-safeRadius;
        if(min>max)return (mapSize-1)/2f;
        return Math.max(min,Math.min(max,value));
    }

    private void drawPlayer(Canvas c,float cx,float cy,float tw,float th,long now) {
        float x=cx-24*scale,y=cy-12*scale;
        if(hum!=null) {
            Mir2ActorAnimation.Action action = !movement.isActive()
                    ? Mir2ActorAnimation.Action.STAND
                    : movement.isRunning() ? Mir2ActorAnimation.Action.RUN : Mir2ActorAnimation.Action.WALK;
            int frame = Mir2ActorAnimation.INSTANCE.frameIndex(now, action, facing,
                    movement.isActive() ? walkStartedAt : 0L, 0L);
            // The HTML5 ActorSprite uses 600 frames per human appearance.
            // Appearance 0 is the default base body until character equipment is supplied.
            int index = 600 * 0 + frame;
            Bitmap b=texture(hum,"hum",index);
            if(b!=null){Mir2WixWilReader.Image info=null;try{info=hum.imageInfo(index);}catch(Exception ignored){}
                float px=info==null?0:info.px*scale, py=info==null?0:info.py*scale;
                c.drawBitmap(b,x+px,y+py,null);return;}
        }
        paint.setColor(Color.rgb(244,205,120));paint.setStyle(Paint.Style.FILL);
        c.drawCircle(cx,cy,9*scale,paint);
        paint.setColor(Color.BLACK);paint.setTextSize(10*scale);c.drawText("人",cx-5*scale,cy+4*scale,paint);
    }
    private void drawJoystick(Canvas c) {
        float bx=joyBaseX>0?joyBaseX:112*getResources().getDisplayMetrics().density;
        float by=joyBaseY>0?joyBaseY:getHeight()-112*getResources().getDisplayMetrics().density;
        float radius=58*getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.FILL);paint.setColor(0x55333333);c.drawCircle(bx,by,radius,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2);paint.setColor(0xAAE8D2A0);c.drawCircle(bx,by,radius,paint);
        float kx=joystickHeld?joyX:bx, ky=joystickHeld?joyY:by;
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xBBE8D2A0);c.drawCircle(kx,ky,22*getResources().getDisplayMetrics().density,paint);
        paint.setStyle(Paint.Style.FILL);
    }
    @Override public boolean onTouchEvent(android.view.MotionEvent e) {
        float density=getResources().getDisplayMetrics().density;
        if(e.getAction()==MotionEvent.ACTION_DOWN) {
            if(e.getX()>getWidth()-100*density && e.getY()<80*density){if(onExit!=null)onExit.run();return true;}
            joyBaseX=112*density;joyBaseY=getHeight()-112*density;joystickHeld=true;joyX=e.getX();joyY=e.getY();
            boolean wasMoving = movement.isActive();
            movement.setVector(joyX-joyBaseX,joyY-joyBaseY,58*density);
            if (!wasMoving && movement.isActive()) walkStartedAt=SystemClock.uptimeMillis();
            invalidate();return true;
        }
        if(e.getAction()==MotionEvent.ACTION_MOVE && joystickHeld) {
            joyX=e.getX();joyY=e.getY();
            boolean wasMoving = movement.isActive();
            movement.setVector(joyX-joyBaseX,joyY-joyBaseY,58*density);
            if (!wasMoving && movement.isActive()) walkStartedAt=SystemClock.uptimeMillis();
            int dir=movement.direction();if(dir!=Mir2Movement.NONE)facing=dir;invalidate();return true;
        }
        if(e.getAction()==MotionEvent.ACTION_UP || e.getAction()==MotionEvent.ACTION_CANCEL) {
            joystickHeld=false;movement.release();invalidate();return true;
        }
        return true;
    }
}