package com.example.mir2tester;

import org.json.JSONObject;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Android-side game packet pipeline modeled on the source article's
 * OnSocketMessageRecieve -> m_xWaitPacketQueue -> ProcessPacket ->
 * per-actor UpdatePacketState -> RenderScene sequence.
 *
 * This class consumes normalized messages from the local protocol adapter.
 * It does not claim that the adapter is a live GameGate socket.
 */
public final class Mir2GameRuntime {
    public enum Motion { STAND, TURN, WALK, RUN, HIT, DEATH }

    public static final class ActorState {
        public final int identity;
        public final int gender;
        public String name;
        public int level;
        public float x, y;
        public int direction;
        public Motion motion = Motion.STAND;
        public long motionStartedAt;
        public int frame;
        private final ArrayDeque<JSONObject> packetQueue = new ArrayDeque<>();
        private float fromX, fromY, toX, toY;
        private long moveStartedAt, moveDuration = 500L;
        private boolean moving;

        ActorState(int identity, int gender, String name, int level, float x, float y, int direction) {
            this.identity=identity; this.gender=gender; this.name=name; this.level=level;
            this.x=x; this.y=y; this.direction=direction;
            this.fromX=this.toX=x; this.fromY=this.toY=y;
        }

        void enqueue(JSONObject packet) { packetQueue.addLast(packet); }

        void updatePacketState(long now) {
            while (!packetQueue.isEmpty()) {
                JSONObject packet=packetQueue.removeFirst();
                String type=packet.optString("type", "");
                direction=clampDirection(packet.optInt("direction", direction));
                if ("actorTurn".equals(type) || "turn".equals(type)) {
                    motion=Motion.STAND; moving=false;
                    x=packet.optInt("x", Math.round(x));
                    y=packet.optInt("y", Math.round(y));
                    fromX=toX=x; fromY=toY=y;
                } else if ("actorWalk".equals(type) || "walk".equals(type) ||
                           "actorRun".equals(type) || "run".equals(type)) {
                    fromX=x; fromY=y;
                    toX=packet.optInt("x", Math.round(x));
                    toY=packet.optInt("y", Math.round(y));
                    moveStartedAt=now;
                    moveDuration=("actorRun".equals(type) || "run".equals(type))?360L:520L;
                    motion=("actorRun".equals(type) || "run".equals(type))?Motion.RUN:Motion.WALK;
                    moving=true;
                    motionStartedAt=now;
                } else if ("actorHit".equals(type) || "hit".equals(type)) {
                    motion=Motion.HIT; moving=false; motionStartedAt=now;
                } else if ("actorDeath".equals(type) || "death".equals(type)) {
                    motion=Motion.DEATH; moving=false; motionStartedAt=now;
                }
            }
        }

        void updateMotionState(long now) {
            if (moving) {
                float p=Math.min(1f,Math.max(0f,(now-moveStartedAt)/(float)moveDuration));
                x=fromX+(toX-fromX)*p;
                y=fromY+(toY-fromY)*p;
                if (p>=1f) { x=toX; y=toY; moving=false; motion=Motion.STAND; }
            } else if ((motion==Motion.HIT || motion==Motion.DEATH) && now-motionStartedAt>700L) {
                if (motion==Motion.HIT) motion=Motion.STAND;
            }
            long elapsed=Math.max(0L,now-motionStartedAt);
            frame=(int)(elapsed/(motion==Motion.RUN?75L:motion==Motion.WALK?110L:180L))%4;
        }

        public boolean isMoving() { return moving; }
        public float targetX() { return toX; }
        public float targetY() { return toY; }
        private static int clampDirection(int value) { return Math.max(0,Math.min(7,value)); }
    }

    private final ConcurrentLinkedQueue<JSONObject> waitPacketQueue = new ConcurrentLinkedQueue<>();
    private final Map<Integer,ActorState> actors = new HashMap<>();
    private final ActorState hero;
    private int lastMoveDirection=-1;
    private boolean lastMoveAccepted;

    public Mir2GameRuntime(String heroName, int spawnX, int spawnY) {
        hero=new ActorState(1,0,heroName,1,spawnX,spawnY,4);
        actors.put(hero.identity,hero);
    }

    /** Network/adapter callback boundary: enqueue only; game loop owns state mutation. */
    public void onSocketMessageRecieve(JSONObject message) {
        if (message==null) return;
        try { waitPacketQueue.offer(new JSONObject(message.toString())); }
        catch (Exception ignored) { }
    }

    /** Called from the frame loop; demultiplexes packets into hero or actor queues. */
    public void processPacket(long now) {
        JSONObject packet;
        while ((packet=waitPacketQueue.poll())!=null) {
            String type=packet.optString("type","");
            if ("moveResult".equals(type)) {
                lastMoveAccepted=packet.optBoolean("ok",false);
                lastMoveDirection=packet.optInt("direction",-1);
                if (lastMoveAccepted) {
                    try {
                        JSONObject heroPacket=new JSONObject();
                        heroPacket.put("type",packet.optBoolean("run",false)?"run":"walk");
                        heroPacket.put("direction",lastMoveDirection);
                        heroPacket.put("x",packet.optInt("x",Math.round(hero.x)));
                        heroPacket.put("y",packet.optInt("y",Math.round(hero.y)));
                        hero.enqueue(heroPacket);
                    } catch (Exception ignored) { lastMoveAccepted=false; }
                }
                continue;
            }
            if ("actorTurn".equals(type) || "turn".equals(type) ||
                "actorWalk".equals(type) || "walk".equals(type) ||
                "actorRun".equals(type) || "run".equals(type) ||
                "actorHit".equals(type) || "hit".equals(type) ||
                "actorDeath".equals(type) || "death".equals(type)) {
                int identity=packet.optInt("identity",packet.optInt("recog",0));
                if (identity==0) continue;
                int gender=packet.optInt("gender",0);
                ActorState actor=actors.get(identity);
                if (actor==null) {
                    actor=new ActorState(identity,gender,packet.optString("name",""),packet.optInt("level",1),
                        packet.optInt("x",0),packet.optInt("y",0),packet.optInt("direction",4));
                    actors.put(identity,actor);
                }
                actor.enqueue(packet);
            }
        }
        for (ActorState actor:actors.values()) {
            actor.updatePacketState(now);
            actor.updateMotionState(now);
        }
    }

    public void onMoveResult(JSONObject message, boolean running) {
        if (message==null) return;
        try {
            JSONObject normalized=new JSONObject(message.toString());
            normalized.put("run",running);
            onSocketMessageRecieve(normalized);
        } catch (Exception ignored) { }
    }

    public ActorState hero() { return hero; }
    public Collection<ActorState> actors() { return actors.values(); }
    public boolean lastMoveAccepted() { return lastMoveAccepted; }
    public int lastMoveDirection() { return lastMoveDirection; }
    public int pendingPacketCount() { return waitPacketQueue.size(); }
}
