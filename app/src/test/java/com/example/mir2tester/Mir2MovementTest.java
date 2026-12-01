package com.example.mir2tester;

import org.junit.Test;
import static org.junit.Assert.*;

public class Mir2MovementTest {
    @Test public void mapsTouchVectorsToEightWayDirections() {
        Mir2Movement m=new Mir2Movement();
        m.setVector(0,-40,60); assertEquals(0,m.direction());
        m.setVector(40,0,60); assertEquals(2,m.direction());
        m.setVector(0,40,60); assertEquals(4,m.direction());
        m.setVector(-40,0,60); assertEquals(6,m.direction());
    }
    @Test public void releaseStopsMovement() {
        Mir2Movement m=new Mir2Movement();m.setVector(30,0,60);assertTrue(m.isActive());
        m.release();assertFalse(m.isActive());assertEquals(Mir2Movement.NONE,m.direction());
    }
    @Test public void innerRingWalksAndOuterRingRuns() {
        Mir2Movement m=new Mir2Movement();
        m.setVector(30,0,60);
        assertFalse(m.isRunning());
        assertEquals(2.8f,m.getSpeed(2.8f,4.6f),0.001f);
        m.setVector(58,0,60);
        assertTrue(m.isRunning());
        assertEquals(4.6f,m.getSpeed(2.8f,4.6f),0.001f);
    }
    @Test public void screenJoystickIsConvertedToIsometricMapAxes() {
        Mir2Movement m=new Mir2Movement();
        m.setVector(60,0,60);
        assertEquals(0.5f,m.getMapVelocityX(1f),0.001f);
        assertEquals(-0.5f,m.getMapVelocityY(1f),0.001f);
    }
}
