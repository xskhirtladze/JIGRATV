package com.jigratv.app

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Arrays

/**
 * Host-based ad blocking. CI bundles assets/blocklist.txt, merged from several lists
 * (hosts format "0.0.0.0 host" or one domain per line). A listed domain also blocks
 * its subdomains.
 *
 * Hundreds of thousands of domains don't fit comfortably in an old projector's memory
 * as strings, so each domain is stored as a 64-bit hash in a sorted array (about 8 bytes each).
 */
object AdBlocker {
    @Volatile private var hashes: LongArray = LongArray(0)

    // Hosts the app itself needs: never blocked, whatever the lists say.
    private val allow = listOf(
        "appassets.androidplatform.net", "imdb.com", "media-imdb.com", "media-amazon.com",
        "tvmaze.com", "vidsrc.mov", "github.com", "githubusercontent.com"
    )

    fun load(context: Context) {
        Thread {
            var arr = LongArray(400_000)
            var n = 0
            try {
                context.assets.open("blocklist.txt").use { input ->
                    BufferedReader(InputStreamReader(input), 1 shl 16).forEachLine { raw ->
                        val host = parseLine(raw) ?: return@forEachLine
                        if (n == arr.size) arr = arr.copyOf(arr.size * 2)
                        arr[n++] = hash(host)
                    }
                }
            } catch (e: Exception) {
                Log.w("JigraTV", "No ad blocklist bundled: ${e.message}")
            }
            val sorted = arr.copyOf(n)
            Arrays.sort(sorted)
            hashes = sorted
            Log.i("JigraTV", "Ad blocklist loaded: $n hosts")
        }.start()
    }

    private fun parseLine(raw: String): String? {
        var line = raw
        val hashPos = line.indexOf('#')
        if (hashPos >= 0) line = line.substring(0, hashPos)
        line = line.trim()
        if (line.isEmpty()) return null
        val sp = line.lastIndexOf(' ').coerceAtLeast(line.lastIndexOf('\t'))
        val host = (if (sp >= 0) line.substring(sp + 1) else line).trim().lowercase()
        if (!host.contains('.') || host == "0.0.0.0" || host == "127.0.0.1") return null
        return host
    }

    fun isBlocked(host: String?): Boolean {
        if (host.isNullOrEmpty()) return false
        val list = hashes
        if (list.isEmpty()) return false
        var h = host.lowercase()
        for (a in allow) if (h == a || h.endsWith(".$a")) return false
        while (true) {
            if (Arrays.binarySearch(list, hash(h)) >= 0) return true
            val dot = h.indexOf('.')
            if (dot < 0 || h.indexOf('.', dot + 1) < 0) return false
            h = h.substring(dot + 1)
        }
    }

    // 64-bit FNV-1a
    private fun hash(s: String): Long {
        var x = -0x340d631b7bdddcdbL
        for (c in s) {
            x = x xor c.code.toLong()
            x *= 0x100000001b3L
        }
        return x
    }
}
