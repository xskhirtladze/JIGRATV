package com.homecinema.app

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Host-based ad blocking from a hosts-format list (StevenBlack unified hosts),
 * bundled at build time as assets/blocklist.txt. Parent domains are checked too,
 * so "ads.example.com" is blocked when "example.com" is listed.
 */
object AdBlocker {
    @Volatile private var hosts: Set<String> = emptySet()
    @Volatile var ready = false
        private set

    fun load(context: Context) {
        Thread {
            val set = HashSet<String>(200_000)
            try {
                context.assets.open("blocklist.txt").use { input ->
                    BufferedReader(InputStreamReader(input)).forEachLine { raw ->
                        val line = raw.substringBefore('#').trim()
                        if (line.isEmpty()) return@forEachLine
                        val parts = line.split(Regex("\\s+"))
                        val host = (if (parts.size >= 2) parts[1] else parts[0]).lowercase()
                        if (host.contains('.') && host != "localhost" && host != "0.0.0.0" &&
                            host != "local" && host != "broadcasthost") set.add(host)
                    }
                }
            } catch (e: Exception) {
                Log.w("HomeCinema", "No ad blocklist bundled: ${e.message}")
            }
            hosts = set
            ready = true
            Log.i("HomeCinema", "Ad blocklist loaded: ${set.size} hosts")
        }.start()
    }

    fun isBlocked(host: String?): Boolean {
        if (host.isNullOrEmpty()) return false
        val list = hosts
        if (list.isEmpty()) return false
        var h = host.lowercase()
        while (true) {
            if (list.contains(h)) return true
            val dot = h.indexOf('.')
            if (dot < 0 || h.indexOf('.', dot + 1) < 0) return false // stop at the registrable-ish domain
            h = h.substring(dot + 1)
        }
    }
}
