package com.olyx.assistant

data class LocalRouteResult(
    val action: OlyxAction,
    val spokenReply: String
)

/**
 * Instant on-device Hinglish + English intent router (< 0.3s latency).
 * Handles phone commands locally without waiting for Render/LLM cold starts.
 */
object OlyxLocalRouter {

    fun routeAny(candidates: List<String>): LocalRouteResult? {
        for (raw in candidates) {
            val hit = route(raw)
            if (hit != null) return hit
        }
        return null
    }

    fun route(raw: String): LocalRouteResult? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        val low = t.lowercase()
            .replace(Regex("^(hey|ok|okay|hi)\\s+(olyx|olix|olex|alex|alice)\\s*"), "")
            .trim()
        if (low.isEmpty()) return null

        // Flashlight
        if (low.contains("flashlight") || low.contains("torch") || low.contains("light")) {
            if (low.contains("off") || low.contains("band") || low.contains("bnd")) {
                return LocalRouteResult(OlyxAction("torch_off", "", ""), "Flashlight off.")
            }
            if (low.contains("on") || low.contains("chalu") || low.contains("jala") || low.contains("open")) {
                return LocalRouteResult(OlyxAction("torch_on", "", ""), "Flashlight on.")
            }
        }

        // Volume Control
        if (low.contains("volume") || low.contains("awaz") || low.contains("awaaz") || low.contains("sound")) {
            if (low.contains("mute") || low.contains("silent") || low.contains("band")) {
                return LocalRouteResult(OlyxAction("adjust_volume", "mute", ""), "Volume mute kar diya.")
            }
            if (low.contains("max") || low.contains("full") || low.contains("100")) {
                return LocalRouteResult(OlyxAction("adjust_volume", "max", ""), "Volume full kar diya.")
            }
            if (low.contains("down") || low.contains("low") || low.contains("kam") || low.contains("ghata")) {
                return LocalRouteResult(OlyxAction("adjust_volume", "down", ""), "Volume kam kar diya.")
            }
            if (low.contains("up") || low.contains("high") || low.contains("badha") || low.contains("zyada") || low.contains("tez")) {
                return LocalRouteResult(OlyxAction("adjust_volume", "up", ""), "Volume badha diya.")
            }
        }

        // System Navigation / Accessibility UI
        if (low == "go back" || low == "back" || low == "peeche jao" || low == "piche jao") {
            return LocalRouteResult(OlyxAction("ui_back", "", ""), "Back.")
        }
        if (low == "go home" || low == "home screen" || low == "home") {
            return LocalRouteResult(OlyxAction("ui_home", "", ""), "Home.")
        }
        if (low.contains("scroll down") || low.contains("neeche scroll") || low.contains("niche karo")) {
            return LocalRouteResult(OlyxAction("ui_scroll_down", "", ""), "Scrolling down.")
        }
        if (low.contains("scroll up") || low.contains("upar scroll") || low.contains("upar karo")) {
            return LocalRouteResult(OlyxAction("ui_scroll_up", "", ""), "Scrolling up.")
        }
        if (low.contains("notification")) {
            return LocalRouteResult(OlyxAction("ui_notifications", "", ""), "Opening notifications.")
        }
        if (low.contains("wifi setting") || low == "wifi" || low == "open wifi") {
            return LocalRouteResult(OlyxAction("wifi_settings", "", ""), "Opening Wi-Fi settings.")
        }
        if (low.contains("bluetooth")) {
            return LocalRouteResult(OlyxAction("bt_settings", "", ""), "Opening Bluetooth settings.")
        }

        // Direct Calling (English + Hinglish)
        parseCall(low)?.let { target ->
            return LocalRouteResult(
                OlyxAction("call", target, ""),
                "$target ko call laga raha hoon."
            )
        }

        // WhatsApp / SMS Messaging (English + Hinglish)
        parseMessage(t, low)?.let { (channel, target, msg) ->
            return LocalRouteResult(
                OlyxAction(channel, target, msg),
                "$target ko message bhej raha hoon."
            )
        }

        // YouTube search/open
        if (low.contains("youtube")) {
            val q = low
                .replace(Regex("(open|play|search|on|mein|kholo|khol|chalao|chala|youtube|par|pe)"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return if (q.isNotEmpty() && q.length >= 2) {
                LocalRouteResult(OlyxAction("youtube", q, q), "YouTube par $q search kar raha hoon.")
            } else {
                LocalRouteResult(OlyxAction("open_app", "YouTube", ""), "YouTube khol raha hoon.")
            }
        }

        // Maps / Navigation
        val mapMatch = Regex("(?:navigate to|maps|directions to|rasta dikhao)\\s+(.+)").find(low)
        if (mapMatch != null) {
            val place = mapMatch.groupValues[1].trim()
            if (place.isNotEmpty()) {
                return LocalRouteResult(OlyxAction("maps", place, ""), "Maps par $place khol raha hoon.")
            }
        }

        // App Launching (English + Hinglish)
        val openEn = Regex("^(?:open|launch|start)\\s+([a-z0-9 ._-]+)$").find(low)
        val openHi = Regex("^([a-z0-9 ._-]+?)\\s+(?:kholo|khol|open karo|chalu karo)$").find(low)
        val appName = (openEn?.groupValues?.get(1) ?: openHi?.groupValues?.get(1))?.trim().orEmpty()
        if (appName.isNotEmpty() && appName !in listOf("flashlight", "torch", "light", "wifi", "bluetooth")) {
            return LocalRouteResult(
                OlyxAction("open_app", appName, ""),
                "$appName khol raha hoon."
            )
        }

        return null
    }

    private fun parseCall(low: String): String? {
        // "call mummy", "phone rahul", "dial 9876543210"
        val en = Regex("^(?:call|dial|phone)\\s+(.+)$").find(low)
        if (en != null) {
            val target = en.groupValues[1]
                .replace(Regex("\\b(ko|please|pls|now|abhi|par|pe)\\b"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (target.isNotEmpty()) return target
        }
        // "mummy ko call lagao", "rahul ko phone karo"
        val hi = Regex("^(.+?)\\s+(?:ko\\s+)?(?:call|phone)\\s*(?:lagao|laga|laga do|karo|kar|kar do)?$").find(low)
        if (hi != null) {
            val target = hi.groupValues[1].trim()
            if (target.isNotEmpty() && target != "call" && target != "phone") return target
        }
        return null
    }

    private fun parseMessage(raw: String, low: String): Triple<String, String, String>? {
        val isWhatsapp = low.contains("whatsapp") || low.contains("whats app")
        val isSms = low.contains("sms") || low.contains("text ") || low.contains("message")
        if (!isWhatsapp && !isSms) return null

        val channel = if (isWhatsapp) "whatsapp" else "send_message"

        // "whatsapp rahul hi kaise ho" / "send message to rahul hello"
        val en = Regex("^(?:send\\s+)?(?:a\\s+)?(?:whatsapp|whats app|sms|message|text)\\s+(?:to\\s+)?([a-z0-9+]+)\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw.trim())
        if (en != null) {
            val target = en.groupValues[1].trim()
            val msg = en.groupValues[2]
                .replace(Regex("^(?:saying|that|msg|message)\\s+", RegexOption.IGNORE_CASE), "")
                .trim()
            if (target.isNotEmpty() && msg.isNotEmpty()) {
                return Triple(channel, target, msg)
            }
        }

        // "rahul ko whatsapp bhejo hi kaise ho" / "mummy ko message karo main ghar aa raha hu"
        val hi = Regex("^([a-z0-9+]+)\\s+ko\\s+(?:whatsapp|whats app|sms|message|msg)\\s+(?:bhejo|bhej|bhej do|karo|kar|kar do|send karo)\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw.trim())
        if (hi != null) {
            val target = hi.groupValues[1].trim()
            val msg = hi.groupValues[2].trim()
            if (target.isNotEmpty() && msg.isNotEmpty()) {
                return Triple(channel, target, msg)
            }
        }
        return null
    }
}
