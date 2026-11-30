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
}