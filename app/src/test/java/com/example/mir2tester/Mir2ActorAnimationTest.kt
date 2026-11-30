package com.example.mir2tester

import org.junit.Assert.assertEquals
import org.junit.Test

class Mir2ActorAnimationTest {
    @Test fun standUsesEightDirectionBlocksAndFourFrames() {
        assertEquals(0, Mir2ActorAnimation.frameIndex(0, Mir2ActorAnimation.Action.STAND, 0))
        assertEquals(8, Mir2ActorAnimation.frameIndex(0, Mir2ActorAnimation.Action.STAND, 1))
        // Direction 7 starts at frame 56; four stand frames occupy 56..59 (60..63 are skip slots).
        assertEquals(59, Mir2ActorAnimation.frameIndex(600, Mir2ActorAnimation.Action.STAND, 7))
    }

    @Test fun walkUsesOriginalHaOffsetsAndNinetyMillisecondFrames() {
        assertEquals(64, Mir2ActorAnimation.frameIndex(0, Mir2ActorAnimation.Action.WALK, 0, 0))
        assertEquals(65, Mir2ActorAnimation.frameIndex(90, Mir2ActorAnimation.Action.WALK, 0, 0))
        assertEquals(72, Mir2ActorAnimation.frameIndex(0, Mir2ActorAnimation.Action.WALK, 1, 0))
    }

    @Test fun runAndAttackUseTheirOriginalSegments() {
        assertEquals(128, Mir2ActorAnimation.frameIndex(0, Mir2ActorAnimation.Action.RUN, 0, 0))
        assertEquals(200, Mir2ActorAnimation.frameIndex(0, Mir2ActorAnimation.Action.ATTACK, 0, 0))
        assertEquals(392, Mir2ActorAnimation.frameIndex(0, Mir2ActorAnimation.Action.SPELL, 0, 0))
    }
}
