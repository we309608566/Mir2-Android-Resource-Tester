package com.example.mir2tester;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class Mir2GameRuntimeTest {
    @Test public void moveReplyIsQueuedThenAppliedToHeroActor() throws Exception {
        Mir2GameRuntime runtime=new Mir2GameRuntime("测试角色",100,100);
        JSONObject reply=new JSONObject()
            .put("type","moveResult").put("ok",true)
            .put("x",101).put("y",100).put("direction",2);
        runtime.onMoveResult(reply,false);
        assertEquals(1,runtime.pendingPacketCount());
        runtime.processPacket(1000L);
        assertEquals(0,runtime.pendingPacketCount());
        assertTrue(runtime.lastMoveAccepted());
        assertEquals(101f,runtime.hero().targetX(),0.001f);
        assertEquals(100f,runtime.hero().targetY(),0.001f);
        assertTrue(runtime.hero().isMoving());
        runtime.processPacket(1600L);
        assertEquals(101f,runtime.hero().x,0.001f);
        assertEquals(100f,runtime.hero().y,0.001f);
        assertFalse(runtime.hero().isMoving());
    }

    @Test public void actorTurnCreatesSeparateActorAndWalkUpdatesMotionQueue() throws Exception {
        Mir2GameRuntime runtime=new Mir2GameRuntime("测试角色",100,100);
        runtime.onSocketMessageRecieve(new JSONObject()
            .put("type","turn").put("identity",9001).put("gender",2)
            .put("name","比奇卫士").put("level",20).put("x",103).put("y",104).put("direction",4));
        runtime.processPacket(1000L);
        assertEquals(2,runtime.actors().size());
        Mir2GameRuntime.ActorState actor=runtime.actors().stream()
            .filter(a->a.identity==9001).findFirst().orElseThrow();
        assertEquals("比奇卫士",actor.name);
        assertEquals(2,actor.gender);
        assertEquals(103f,actor.x,0.001f);
        runtime.onSocketMessageRecieve(new JSONObject()
            .put("type","run").put("identity",9001).put("x",105).put("y",104).put("direction",2));
        runtime.processPacket(1100L);
        assertTrue(actor.isMoving());
        assertEquals(Mir2GameRuntime.Motion.RUN,actor.motion);
        runtime.processPacket(1600L);
        assertEquals(105f,actor.x,0.001f);
        assertFalse(actor.isMoving());
    }

    @Test public void rejectedMoveDoesNotAdvanceHero() throws Exception {
        Mir2GameRuntime runtime=new Mir2GameRuntime("测试角色",100,100);
        runtime.onMoveResult(new JSONObject().put("type","moveResult").put("ok",false),true);
        runtime.processPacket(1000L);
        assertFalse(runtime.lastMoveAccepted());
        assertEquals(100f,runtime.hero().x,0.001f);
        assertFalse(runtime.hero().isMoving());
    }
}
