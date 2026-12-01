package com.example.mir2tester;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.os.SystemClock;
import androidx.documentfile.provider.DocumentFile;
import java.io.*;
import java.util.*;
import org.json.JSONObject;

/** Native Canvas map viewport using original MAP cell geometry, WIL layers, tile-step actor movement and touch joystick. */
public final class Mir2GameView extends View {
    private final DocumentFile root;
    private final Runnable onExit;
    private final Mir2Connection session;
    private final int spawnX,spawnY;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Mir2Movement movement = new Mir2Movement();
    private final Mir2GameRuntime runtime;
    private Mir2MapReader.MapData map;
    private Mir2WixWilReader tiles, smtiles, objects, hum, hairLib, weaponLib;
    private final LinkedHashMap<String, Bitmap> cache = new LinkedHashMap<>(128,0.75f,true);
    private long cachedBitmapBytes;
    private static final long MAX_BITMAP_CACHE_BYTES = 64L*1024L*1024L;
    private final Map<String, Mir2WixWilReader> libraries = new HashMap<>();
    private final Set<String> missingLibraries = new HashSet<>();
    private String status = "正在读取本地传奇资源…";
    private float playerX, playerY, joyX, joyY, joyBaseX, joyBaseY;
    private int playerSex, playerHair;
    private boolean stepActive, stepRunning;
    private float stepStartX, stepStartY, stepTargetX, stepTargetY;
    private long stepStartedAt, stepDurationMs=540L, nextStepAt;
    private boolean joystickHeld;
    private long lastFrame;
    private int facing = 4;
    private long walkStartedAt;
    private float scale = 1f;

    public Mir2GameView(Context context, DocumentFile root, Runnable onExit) {
        this(context,root,onExit,0,0,350,350,Mir2Connection.activeSession);
    }

    public Mir2GameView(Context context, DocumentFile root, Runnable onExit,int sex,int hair) {
        this(context,root,onExit,sex,hair,350,350,Mir2Connection.activeSession);
    }

    public Mir2GameView(Context context,DocumentFile root,Runnable onExit,int sex,int hair,int spawnX,int spawnY,Mir2Connection session) {
        super(context);
        this.root = root;
        this.onExit = onExit;
        this.session=session;
        this.spawnX=spawnX;
        this.spawnY=spawnY;
        this.runtime=new Mir2GameRuntime("勇士",spawnX,spawnY);
        this.playerSex=Math.max(0,Math.min(1,sex));
        this.playerHair=Math.max(0,Math.min(9,hair));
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
            float[] spawn = findNearestWalkable(map, spawnX, spawnY);
            playerX = spawn[0];
            playerY = spawn[1];
            tiles = openLibrary(files, "tiles");
            smtiles = openLibrary(files, "smtiles");
            objects = openLibrary(files, "objects");
            hum = openLibrary(files, "hum");
            hairLib = openLibrary(files, "hair");
            weaponLib = openLibrary(files, "weapon");
            loadReferencedLibraries(files, map);
            status = "地图 " + map.width + "×" + map.height + " · MAP " + map.bytesPerTile + " bytes/tile"
                    + " · tiles " + (tiles!=null) + " · smtiles " + (smtiles!=null)
                    + " · objects " + (objects!=null) + " · hum " + (hum!=null)
                    + (missingLibraries.isEmpty() ? " · extras OK" : " · 缺少图库 " + missingLibraries);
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
        missingLibraries.clear();
        for(String key:required) {
            if(!libraries.containsKey(key) && openLibrary(files,key)==null) {
                missingLibraries.add(key);
            }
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
    /** Draw one foreground pass using original Delphi object sizing and WIL anchors. */
    private void drawObjectLayer(Canvas c, Mir2MapReader.Tile tile, float left, float top, long now, boolean smallOnly) {
        if(tile==null || tile.object<0)return;
        Mir2WixWilReader target=library(objects,"objects",tile.objectFile);
        if(target==null)return;
        int image=tile.object+tile.doorImageOffset;
        if(tile.animation>0) {
            int tick=Math.max(0,tile.animationTick);
            int cycle=tile.animation*(1+tick);
            int frame=cycle>0?(int)((now/50L)%cycle)/(1+tick):0;
            image+=frame;
        }
        Mir2WixWilReader.Image info;
        try { info=target.imageInfo(image); } catch(Exception ignored) { return; }
        if(info==null)return;
        boolean small=info.width==48 && info.height==32;
        if(smallOnly!=small)return;
        Bitmap bitmap=texture(target,"objects"+(tile.objectFile==0?"":tile.objectFile),image);
        if(bitmap==null)return;
        float x=left, y=top+32*scale-bitmap.getHeight()*scale;
        if(tile.blend && !small) {
            x=left+(info.px-2)*scale;
            y=top+(info.py-68)*scale;
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
            c.drawBitmap(bitmap,null,new RectF(x,y,x+bitmap.getWidth()*scale,y+bitmap.getHeight()*scale),paint);
            paint.setXfermode(null);
        } else {
            c.drawBitmap(bitmap,null,new RectF(x,y,x+bitmap.getWidth()*scale,y+bitmap.getHeight()*scale),paint);
        }
    }

    private void beginTileStep(long now) {
        int dir=movement.direction();
        if(dir<0)return;
        int dx=movement.deltaX(),dy=movement.deltaY();
        if(dx==0 && dy==0)return;
        int sx=Math.round(playerX), sy=Math.round(playerY);
        stepRunning=movement.isRunning();
        facing=dir;
        int distance=movement.stepTiles();
        for(int n=1;n<=distance;n++) {
            Mir2MapReader.Tile next=map.at(sx+dx*n,sy+dy*n);
            if(next==null || !next.canStand) {
                nextStepAt=now+160L;
                return;
            }
        }
        stepStartX=playerX; stepStartY=playerY;
        stepTargetX=sx+dx*distance; stepTargetY=sy+dy*distance;
        if(session!=null) {
            JSONObject ack=session.sendGameMove(dir,stepRunning);
            if(ack==null) {
                nextStepAt=now+160L;
                return;
            }
            runtime.onMoveResult(ack,stepRunning);
            runtime.processPacket(now);
            if(!runtime.lastMoveAccepted()) {
                nextStepAt=now+160L;
                return;
            }
            // The server reply is queued first, then applied by the per-actor packet state.
            stepTargetX=runtime.hero().targetX();
            stepTargetY=runtime.hero().targetY();
        }
        stepStartedAt=now;
        stepDurationMs=stepRunning?720L:540L;
        walkStartedAt=now;
        stepActive=true;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now=SystemClock.uptimeMillis();
        runtime.processPacket(now);
        if(lastFrame==0)lastFrame=now;
        lastFrame=now;

        if(map!=null) {
            if(movement.isActive() && !stepActive) {
                int dir=movement.direction();
                if(dir!=Mir2Movement.NONE)facing=dir;
            }
            if(stepActive) {
                float p=Math.min(1f,(now-stepStartedAt)/(float)stepDurationMs);
                playerX=stepStartX+(stepTargetX-stepStartX)*p;
                playerY=stepStartY+(stepTargetY-stepStartY)*p;
                if(p>=1f) {
                    playerX=stepTargetX; playerY=stepTargetY;
                    stepActive=false; nextStepAt=now;
                }
            }
            if(!stepActive && movement.isActive() && now>=nextStepAt) beginTileStep(now);
            if(stepActive || movement.isActive()) postInvalidateOnAnimation();
        }

        canvas.drawColor(Color.rgb(19,25,20));
        // Keep original 48x32 cell proportions; scale to the full Android viewport without letterboxing.
        scale=Math.max(0.45f,Math.min(getWidth()/800f,getHeight()/480f));
        float tw=48*scale, th=32*scale;
        float cx=getWidth()/2f, cy=getHeight()*0.46f;
        if(map!=null) {
            // Camera follows the actor in the original rectangular map grid (not a diamond transform).
            float halfW=getWidth()/(2f*tw);
            float viewAbove=cy/th, viewBelow=(getHeight()-cy)/th;
            float cameraX=clampCamera(playerX,map.width,halfW,halfW);
            float cameraY=clampCamera(playerY,map.height,viewAbove,viewBelow);
            int left=Math.max(0,(int)Math.floor(cameraX-halfW)-2);
            int right=Math.min(map.width-1,(int)Math.ceil(cameraX+halfW)+2);
            int top=Math.max(0,(int)Math.floor(cameraY-viewAbove)-2);
            int bottom=Math.min(map.height-1,(int)Math.ceil(cameraY+viewBelow)+2);

            // Delphi PlayScn.DrawTileMap: 2x2 ground tiles only on even/even cells.
            for(int y=top;y<=bottom;y++) for(int x=left;x<=right;x++) {
                if((x&1)!=0 || (y&1)!=0)continue;
                Mir2MapReader.Tile t=map.at(x,y);
                float sx=cx+(x-cameraX)*tw-24*scale;
                float sy=cy+(y-cameraY)*th-16*scale;
                drawLayer(canvas,tiles,"tiles",x,y,t.back,t.backFile,sx,sy,false);
            }
            // Small ground overlay tiles are drawn for every cell.
            for(int y=top;y<=bottom;y++) for(int x=left;x<=right;x++) {
                Mir2MapReader.Tile t=map.at(x,y);
                float sx=cx+(x-cameraX)*tw-24*scale;
                float sy=cy+(y-cameraY)*th-16*scale;
                drawLayer(canvas,smtiles,"smtiles",x,y,t.middle,t.middleFile,sx,sy,false);
            }
            // First foreground pass: 48x32 objects across the whole visible region.
            for(int y=top;y<=bottom;y++) for(int x=left;x<=right;x++) {
                Mir2MapReader.Tile t=map.at(x,y);
                float sx=cx+(x-cameraX)*tw-24*scale;
                float sy=cy+(y-cameraY)*th-16*scale;
                drawObjectLayer(canvas,t,sx,sy,now,true);
            }
            // Second pass: tall objects then actors, row by row (y increases toward the viewer).
            int playerRow=Math.round(playerY);
            boolean playerDrawn=false;
            for(int y=top;y<=bottom;y++) {
                for(int x=left;x<=right;x++) {
                    Mir2MapReader.Tile t=map.at(x,y);
                    float sx=cx+(x-cameraX)*tw-24*scale;
                    float sy=cy+(y-cameraY)*th-16*scale;
                    drawObjectLayer(canvas,t,sx,sy,now,false);
                }
                if(!playerDrawn && y>=playerRow) {
                    drawPlayer(canvas,cx,cy,tw,th,now);
                    playerDrawn=true;
                }
            }
            if(!playerDrawn)drawPlayer(canvas,cx,cy,tw,th,now);
        }

        drawJoystick(canvas);
        paint.setColor(Color.WHITE);paint.setTextSize(14*getResources().getDisplayMetrics().density);paint.setStyle(Paint.Style.FILL);
        canvas.drawText(status,16,getHeight()-16,paint);
        paint.setColor(0xFFE8D2A0);paint.setTextSize(12*getResources().getDisplayMetrics().density);
        canvas.drawText((stepActive?stepRunning:movement.isRunning())?"跑步":"行走",
                joyBaseX>0?joyBaseX-20:92*getResources().getDisplayMetrics().density,
                joyBaseY>0?joyBaseY-72:getHeight()-184*getResources().getDisplayMetrics().density,paint);
        paint.setColor(0xFFE8D2A0);paint.setTextSize(16*getResources().getDisplayMetrics().density);
        canvas.drawText("返回",getWidth()-72,42,paint);
    }

    private static float clampCamera(float value,int mapSize,float before,float after) {
        if(mapSize<=1)return 0f;
        float min=before, max=mapSize-1-after;
        if(max<min)return (mapSize-1)/2f;
        return Math.max(min,Math.min(max,value));
    }

    private void drawPlayer(Canvas c,float cx,float cy,float tw,float th,long now) {
        float x=cx-24*scale,y=cy-16*scale;
        // The phone viewport is much wider than the legacy 800x600 client.
        // Preserve WIL anchors while making the local hero modestly larger on mobile.
        final float actorScale=scale*1.20f;
        boolean moving=stepActive;
        Mir2ActorAnimation.Action action = !moving
                ? Mir2ActorAnimation.Action.STAND
                : stepRunning ? Mir2ActorAnimation.Action.RUN : Mir2ActorAnimation.Action.WALK;
        int frame = Mir2ActorAnimation.INSTANCE.frameIndex(now, action, facing,
                moving ? walkStartedAt : 0L, 0L);
        int bodyIndex=600*playerSex+frame;
        boolean drawn=false;
        if(hum!=null) {
            Bitmap body=texture(hum,"hum",bodyIndex);
            if(body!=null) {
                Mir2WixWilReader.Image info=null;try{info=hum.imageInfo(bodyIndex);}catch(Exception ignored){}
                float px=info==null?0:info.px*actorScale, py=info==null?0:info.py*actorScale;
                // Delphi TActor.DrawEffSurface places the sprite at tile-origin + WIL px/py.
                // Scale both the WIL anchor and bitmap; the 1.20 mobile factor is presentation-only.
                c.drawBitmap(body,null,new RectF(
                        x+px, y+py,
                        x+px+body.getWidth()*actorScale,
                        y+py+body.getHeight()*actorScale),paint);
                drawn=true;
            }
        }
        if(playerHair>0 && hairLib!=null) {
            int hairIndex=600*(playerHair*2+playerSex)+frame;
            Bitmap hair=texture(hairLib,"hair",hairIndex);
            if(hair!=null) {
                Mir2WixWilReader.Image info=null;try{info=hairLib.imageInfo(hairIndex);}catch(Exception ignored){}
                float px=info==null?0:info.px*actorScale, py=info==null?0:info.py*actorScale;
                c.drawBitmap(hair,null,new RectF(
                        x+px, y+py,
                        x+px+hair.getWidth()*actorScale,
                        y+py+hair.getHeight()*actorScale),paint);
                drawn=true;
            }
        }
        if(!drawn) {
            paint.setColor(Color.rgb(244,205,120));paint.setStyle(Paint.Style.FILL);
            c.drawCircle(cx,cy,9*scale,paint);
            paint.setColor(Color.BLACK);paint.setTextSize(10*scale);c.drawText("人",cx-5*scale,cy+4*scale,paint);
        }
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