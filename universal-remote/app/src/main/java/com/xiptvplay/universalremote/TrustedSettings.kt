package com.xiptvplay.universalremote

/** Called only after a unique discovery match AND accepted existing LG registration.
 * Copy configuration, never a live routing grant. Existing destination settings win.
 */
internal object TrustedSettings {
    private fun profileKey(id: String) = "remote_profile_" + id
    // One atomic setting record, bound to a learned TV identity. No session grants.
    fun snapshot(values: Map<String,*>, ip: String): Map<String,Any> {
        val id = values["tv_identity_$ip"] as? String ?: return emptyMap()
        if (id.isBlank()) return emptyMap()
        val box = values["box_app_$ip"] as? String ?: return emptyMap()
        if (!BackgroundRouteSafety.validBox(box)) return emptyMap()
        val enabled = values["auto_route_$ip"] as? Boolean ?: false
        return mapOf(profileKey(id) to "$box|$enabled")
    }
    fun restore(values: Map<String,*>, ip: String, id: String?): Map<String,Any> {
        if (id.isNullOrBlank() || !LocalNetworkPolicy.privateIpv4(ip)) return emptyMap()
        val parts = (values[profileKey(id)] as? String)?.split('|') ?: return emptyMap()
        if (parts.size != 2 || !BackgroundRouteSafety.validBox(parts[0]) || parts[1] !in listOf("true","false")) return emptyMap()
        return mapOf("box_app_$ip" to parts[0], "auto_route_$ip" to (parts[1] == "true"))
    }
    fun copies(values: Map<String,*>, old: String, dest: String): Map<String,Any> {
        if (old == dest || !LocalNetworkPolicy.privateIpv4(old) || !LocalNetworkPolicy.privateIpv4(dest)) return emptyMap()
        val profile = restore(values,dest,values["tv_identity_$old"] as? String)
        if (profile.isNotEmpty()) return profile
        val out = linkedMapOf<String,Any>()
        val box = values["box_app_$old"] as? String
        val existing = values["box_app_$dest"] as? String
        if (box != null && BackgroundRouteSafety.validBox(box) && !values.containsKey("box_app_$dest")) out["box_app_$dest"] = box
        if (box != null && BackgroundRouteSafety.validBox(box) && (existing == null || existing == box) &&
            (out.containsKey("box_app_$dest") || existing == box) && !values.containsKey("auto_route_$dest") &&
            values["auto_route_$old"] is Boolean) out["auto_route_$dest"] = values.getValue("auto_route_$old") as Boolean
        return out
    }
}
