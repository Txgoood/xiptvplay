package com.xiptvplay.universalremote

import org.junit.Assert.*
import org.junit.Test

class IdleHomeRequestTest {
    private val r = IdleHomeRequest("id",3,"192.168.3.35","com.webos.app.hdmi2",5000)
    private fun allowed(id:String="id", gen:Int=3, ip:String="192.168.3.35",
        box:String="com.webos.app.hdmi2", enabled:Boolean=true, source:String="com.webos.app.livetv", now:Long=4999) =
        r.allows(id,gen,ip,box,enabled,source,now)
    @Test fun explicitLiveTvHome() { assertTrue(allowed()) }
    @Test fun alreadyOnBox() { assertFalse(allowed(source="com.webos.app.hdmi2")) }
    @Test fun otherHdmi() { assertFalse(allowed(source="com.webos.app.hdmi1")) }
    @Test fun unknownSource() { assertFalse(allowed(source="")) }
    @Test fun disabled() { assertFalse(allowed(enabled=false)) }
    @Test fun stale() { assertFalse(allowed(now=5000)) }
    @Test fun changedConnection() { assertFalse(allowed(gen=4)); assertFalse(allowed(ip="192.168.3.36")) }
    @Test fun wrongReplyOrTarget() { assertFalse(allowed(id="other")); assertFalse(allowed(box="com.webos.app.hdmi1")) }
}
