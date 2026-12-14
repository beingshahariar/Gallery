package com.beingshahariar.gallery

import org.junit.Assert.*
import org.junit.Test

class TemporaryDurationTest {
    @Test fun presetsAreOrderedAndExact(){
        assertEquals(listOf(1800000L,3600000L,21600000L,86400000L,259200000L,604800000L,1296000000L,2592000000L),TemporaryDuration.presets.map{it.second})
    }
    @Test fun customUnits(){
        val now=1700000000000L
        assertEquals(1000L,TemporaryDuration.parse("1",TemporaryDuration.Unit.Seconds,now))
        assertEquals(120000L,TemporaryDuration.parse("2",TemporaryDuration.Unit.Minutes,now))
        assertEquals(10800000L,TemporaryDuration.parse("3",TemporaryDuration.Unit.Hours,now))
        assertEquals(345600000L,TemporaryDuration.parse("4",TemporaryDuration.Unit.Days,now))
        assertEquals(63072000000L,TemporaryDuration.parse("2",TemporaryDuration.Unit.Years,now))
    }
    @Test fun invalidAndOverflow(){
        assertNull(TemporaryDuration.parse("0",TemporaryDuration.Unit.Days,0))
        assertNull(TemporaryDuration.parse("-1",TemporaryDuration.Unit.Days,0))
        assertNull(TemporaryDuration.parse("999999999999999999",TemporaryDuration.Unit.Years,0))
        assertNull(TemporaryDuration.deadline(Long.MAX_VALUE,1L))
        assertEquals(1100L,TemporaryDuration.deadline(100L,1000L))
    }
}
