package com.scrimmy.client.island;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IslandQueueTest {
    private void post(IslandQueue q,String key,int priority,double now) {
        q.post(key,"Test",IslandQueue.Type.INFO,key,"",null,priority,10,0,now);
    }
    @Test void deduplicatesActiveAndQueuedMessages() {
        IslandQueue q = new IslandQueue(); post(q,"a",2,0);
        var first = q.active; post(q,"a",2,1);
        assertSame(first,q.active); assertEquals(0,q.waiting()); assertEquals(10,q.active.remaining);
        post(q,"b",1,1); post(q,"b",1,2); assertEquals(1,q.waiting());
        q.advance(12); assertEquals("b",q.active.key); assertEquals(0,q.waiting());
    }
    @Test void interruptsImmediatelyAndResumesRemainingTime() {
        IslandQueue q = new IslandQueue(); post(q,"low",1,0); post(q,"high",5,3);
        assertEquals("high",q.active.key); assertEquals(1,q.waiting());
        q.advance(13); assertEquals("low",q.active.key); assertEquals(7,q.active.remaining,.00001);
        q.advance(20); assertNull(q.active);
    }
    @Test void overflowDropsOldestLowestPriorityAndNeverActive() {
        IslandQueue q = new IslandQueue(); post(q,"active",10,0);
        for (int i=0;i<10;i++) post(q,"queued"+i,1,0);
        assertEquals(8,q.waiting()); assertEquals("active",q.active.key);
        q.advance(10); assertEquals("queued2",q.active.key);
    }
    @Test void increasingQueuedPriorityPreemptsAndMutingRemovesAllSourceEvents() {
        IslandQueue q = new IslandQueue(); post(q,"a",1,0); post(q,"b",0,0); post(q,"b",4,2);
        assertEquals("b",q.active.key); assertEquals(1,q.waiting());
        q.mute("Test",2); assertNull(q.active); assertEquals(0,q.waiting());
    }
    @Test void clampsProgressAndKeepsFifoWithinPriority() {
        IslandQueue q = new IslandQueue();
        q.post("p","Test",IslandQueue.Type.PROGRESS,"Working",null,null,3,5,Float.NaN,0);
        assertEquals(0,q.active.progress); assertEquals("",q.active.detail);
        q.post("p","Test",IslandQueue.Type.PROGRESS,"Working",null,null,3,5,2,0);
        assertEquals(1,q.active.progress);
        post(q,"a",1,0); post(q,"b",1,0); q.advance(5); assertEquals("a",q.active.key);
        q.clear(); assertNull(q.active); assertEquals(0,q.waiting());
    }
    @Test void dismissCancelsOnlyTheMatchingSourceAndKey() {
        IslandQueue queue = new IslandQueue();
        post(queue, "unrelated", 20, 0);
        queue.post("roll", "LuckyRoll", IslandQueue.Type.PROGRESS, "Rolling", "", null, 20, 2, 0, 0);
        queue.dismiss("roll", "Other source", 1);
        assertEquals(1, queue.waiting());
        queue.dismiss("roll", "LuckyRoll", 1);
        assertEquals(0, queue.waiting());
        assertEquals("unrelated", queue.active.key);
    }
}
