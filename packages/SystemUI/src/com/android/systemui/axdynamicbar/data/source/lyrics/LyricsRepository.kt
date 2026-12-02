/*
 * SPDX-FileCopyrightText: The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.axdynamicbar.data.source.lyrics

import android.content.Context
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import android.util.LruCache
import com.android.systemui.axdynamicbar.model.LyricLine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.json.JSONException

/**
 * The one lyrics lookup of SystemUI, shared by the Dynamic Bar, the Dynamic Island, the status bar
 * lyrics and Now Playing.
 *
 * A track is looked up on the lyric servers set for the Dynamic Bar and then on LRCLIB, once,
 * whoever asks first. Callers asking while that lookup runs wait for the same one, and later
 * callers get it from the cache, so turning on several lyric features costs one lookup per song.
 * The lines are kept as the source gave them; each caller picks the language it shows.
 */
internal object LyricsRepository {
    private const val TAG = "LyricsRepository"

    /** How long a track without lyrics is remembered as such before it is looked up again. */
    private const val MISS_TTL_MS = 12 * 60 * 60 * 1000L

    /** Lyrics of a track: timed [lines], or untimed [plain] text when only that was found. */
    class Lyrics(val lines: List<LyricLine>?, val plain: String?)

    /**
     * The result of a lookup. [lyrics] null with [conclusive] true means the track has none;
     * with [conclusive] false the lookup failed, such as without a connection, and is worth
     * trying again later.
     */
    class Lookup(val lyrics: Lyrics?, val conclusive: Boolean)

    /** Receives a lookup started with [lookUpAsync], on a background thread. */
    fun interface Callback {
        fun onLookup(lookup: Lookup)
    }

    // A miss is kept with its time, so the track is asked about again after a while.
    private class Entry(val lyrics: Lyrics?, val atMs: Long)

    private val cache = LruCache<String, Entry>(32)
    private val lock = Any()
    private val inFlight = HashMap<String, Deferred<Lookup>>()

    // Lookups outlive the caller that started them, so the result still reaches the cache and
    // anyone else waiting for it.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The lyric servers set for the Dynamic Bar, asked before LRCLIB. */
    @JvmStatic
    fun servers(context: Context): List<String> =
        Settings.Secure.getStringForUser(
                context.contentResolver,
                Settings.Secure.AX_DYNAMIC_BAR_LYRICS_SOURCES,
                UserHandle.USER_CURRENT,
            )
            .orEmpty()
            .split(';')
            .map { it.trim() }
            .filter { it.startsWith("https://", ignoreCase = true) }

    /** Looks the track up, or returns what an earlier lookup of it found. */
    suspend fun lookUp(track: LyricsTrack, servers: List<String>): Lookup {
        val key = key(track, servers)
        cached(key)?.let {
            return it
        }
        val lookup =
            synchronized(lock) {
                inFlight[key]
                    ?: scope
                        .async { fetch(track, servers, key) }
                        .also { started ->
                            inFlight[key] = started
                            started.invokeOnCompletion {
                                synchronized(lock) {
                                    if (inFlight[key] === started) inFlight.remove(key)
                                }
                            }
                        }
            }
        return lookup.await()
    }

    /**
     * [lookUp] for callers without coroutines. The callback is not called once the returned job
     * is cancelled, though the lookup itself still finishes for the cache.
     */
    @JvmStatic
    fun lookUpAsync(track: LyricsTrack, servers: List<String>, callback: Callback): Job =
        scope.launch { callback.onLookup(lookUp(track, servers)) }

    private fun key(track: LyricsTrack, servers: List<String>) =
        "${track.artist}\u0000${track.title}\u0000${servers.joinToString(";")}"

    private fun cached(key: String): Lookup? {
        val entry = cache.get(key) ?: return null
        if (entry.lyrics != null || SystemClock.elapsedRealtime() - entry.atMs < MISS_TTL_MS) {
            return Lookup(entry.lyrics, true)
        }
        cache.remove(key)
        return null
    }

    private suspend fun fetch(track: LyricsTrack, servers: List<String>, key: String): Lookup {
        var conclusive = true
        var plain: String? = null
        val sources = servers.map { HttpLyricsSource(it) } + LrcLibLyricsSource()
        for (source in sources) {
            // A reply that does not parse holds no lyrics, and would not on a retry either.
            val result =
                try {
                    source.fetch(track)
                } catch (e: JSONException) {
                    Log.w(TAG, "Bad lyrics reply", e)
                    continue
                }
            result.lines?.let { lines ->
                val lyrics = Lyrics(lines, null)
                cache.put(key, Entry(lyrics, SystemClock.elapsedRealtime()))
                return Lookup(lyrics, true)
            }
            plain = plain ?: result.plain
            if (!result.conclusive) conclusive = false
        }
        if (plain == null && !conclusive) return Lookup(null, false)
        val lyrics = plain?.let { Lyrics(null, it) }
        cache.put(key, Entry(lyrics, SystemClock.elapsedRealtime()))
        return Lookup(lyrics, true)
    }
}
