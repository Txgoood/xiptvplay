package com.xiptvplay.universalremote

/** Called only after a unique discovery match AND accepted existing LG registration.
 * Copy configuration, never a live routing grant. Existing destination settings win.
 */
internal object TrustedSettings {
    fun copies(values: Map<String,*>, old: String, dest: String): Map<String,Any> {
        if (old == dest || !LocalNetworkPolicy.privateIpv4(old) || !LocalNetworkPolicy.privateIpv4(dest)) return emptyMap()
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
