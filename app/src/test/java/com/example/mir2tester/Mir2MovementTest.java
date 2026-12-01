package com.example.mir2tester;

import org.junit.Test;
import static org.junit.Assert.*;

public class Mir2MovementTest {
    @Test public void mapsTouchVectorsToEightWayDirections() {
        Mir2Movement m=new Mir2Movement();
        m.setVector(0,-40,60); assertEquals(0,m.direction());
        m.setVector(40,0,60); assertEquals(2,m.direction());
        m.setVector(40,-40,60); assertEquals(1,m.direction());
        m.setVector(0,40,60); assertEquals(4,m.direction());
        m.setVector(40,40,60); assertEquals(3,m.direction());
        m.setVector(-40,0,60); assertEquals(6,m.direction());
        m.setVector(-40,40,60); assertEquals(5,m.direction());
        m.setVector(-40,-40,60); assertEquals(7,m.direction());
    }
    @Test public void releaseStopsMovement() {
        Mir2Movement m=new Mir2Movement();m.setVector(30,0,60);assertTrue(m.isActive());
        m.release();assertFalse(m.isActive());assertEquals(Mir2Movement.NONE,m.direction());
    }
    @Test public void innerRingWalksAndOuterRingRuns() {
        Mir2Movement m=new Mir2Movement();
        m.setVector(30,0,60);
        assertFalse(m.isRunning());
        assertEquals(1,m.stepTiles());
        assertEquals(2.8f,m.getSpeed(2.8f,4.6f),0.001f);
        m.setVector(58,0,60);
        assertTrue(m.isRunning());
        assertEquals(2,m.stepTiles());
        assertEquals(4.6f,m.getSpeed(2.8f,4.6f),0.001f);
    }
    @Test public void directionMapsToOriginalTileDelta() {
        Mir2Movement m=new Mir2Movement();
        m.setVector(0,-60,60);
        assertEquals(0,m.deltaX()); assertEquals(-1,m.deltaY());
        m.setVector(60,0,60);
        assertEquals(1,m.deltaX()); assertEquals(0,m.deltaY());
        m.setVector(0,60,60);
        assertEquals(0,m.deltaX()); assertEquals(1,m.deltaY());
    }

}
