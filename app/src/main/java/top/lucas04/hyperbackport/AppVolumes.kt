// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import kotlin.math.roundToInt

/** An app that plays media, with its volume from 0 to 1. */
internal class PlayingApp(
    val packageName: String,
    val userId: Int,
    val name: String,
    val icon: Drawable,
    val badge: Drawable?,
    val volume: Float,
    val player: AudioPlaybackConfiguration,
)

/** The volume of single apps, through the hidden player volume of HyperOS and the store of the sound app. */
internal class AppVolumes(private val context: Context) {
    private class Candidate(val uid: Int, val packageName: String, val player: AudioPlaybackConfiguration) {
        val started = invokeIfPresent(player, "getPlayerState") == STATE_STARTED
        val lastActive = invokeIfPresent(player, "getLastActiveElapsedTimeMillis") as? Long ?: 0L
        val playerId = invokeIfPresent(player, "getPlayerInterfaceId") as? Int ?: 0
    }

    private val audio = context.getSystemService(AudioManager::class.java)
    private val supported = findMethod(AudioManager::class.java, "getPlayerVolume", 1) != null &&
        findMethod(AudioManager::class.java, "setPlayerVolume", 2) != null

    /** At most [MAX_APPS] apps, starting with those that are playing now. */
    fun playingApps(): List<PlayingApp> {
        if (!supported) return emptyList()
        val order = compareByDescending<Candidate> { it.started }
            .thenByDescending { it.lastActive }
            .thenByDescending { it.playerId }
        return audio.activePlaybackConfigurations
            .mapNotNull(::candidate)
            .sortedWith(order)
            .distinctBy { it.uid }
            .take(MAX_APPS)
            .mapNotNull(::describe)
    }

    private fun candidate(player: AudioPlaybackConfiguration): Candidate? {
        val uid = invokeIfPresent(player, "getClientUid") as? Int ?: return null
        val state = invokeIfPresent(player, "getPlayerState")
        val attributes = player.audioAttributes
        val isMedia = attributes.usage == AudioAttributes.USAGE_MEDIA || attributes.volumeControlStream == AudioManager.STREAM_MUSIC
        if (uid < Process.FIRST_APPLICATION_UID || state != STATE_STARTED && state != STATE_PAUSED || !isMedia) return null
        val currentUser = runCatching { ActivityManager::class.java.getMethod("getCurrentUser").invoke(null) as Int }.getOrDefault(0)
        val user = userId(uid)
        if (user != currentUser && !(currentUser == 0 && user == DUAL_APP_USER)) return null
        val packageName = context.packageManager.getPackagesForUid(uid)?.firstOrNull() ?: return null
        return if (packageName == WALLPAPER) null else Candidate(uid, packageName, player)
    }

    private fun describe(app: Candidate): PlayingApp? {
        val packages = context.packageManager
        val info = try {
            packages.getApplicationInfo(app.packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        val user = UserHandle.getUserHandleForUid(app.uid)
        val badge = if (user == Process.myUserHandle()) null else runCatching {
            val blank = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
            packages.getUserBadgedIcon(BitmapDrawable(context.resources, blank), user)
        }.getOrNull()
        val userId = userId(app.uid)
        return PlayingApp(
            app.packageName, userId, packages.getApplicationLabel(info).toString(), packages.getApplicationIcon(info),
            badge, volume(storeKey(userId, app.packageName)), app.player,
        )
    }

    private fun userId(uid: Int) = uid / 100_000

    private fun storeKey(userId: Int, packageName: String) = if (userId == 0) packageName else "$userId:$packageName"

    private fun volume(key: String): Float {
        val current = invokeIfPresent(audio, "getPlayerVolume", key) as? Float
        val volume = current?.takeUnless { it.isNaN() } ?: storedVolume(key) ?: 1f
        return volume.coerceIn(0f, 1f)
    }

    private fun storedVolume(key: String): Float? = runCatching {
        context.contentResolver.query(STORE, arrayOf(COLUMN_VOLUME), SELECTION, arrayOf(key), null)
            ?.use { if (it.moveToFirst()) it.getFloat(0) / 100f else null }
    }.getOrNull()

    fun setVolume(app: PlayingApp, volume: Float) {
        invokeIfPresent(audio, "setPlayerVolume", app.player, volume)
    }

    /** Stores the volume for the next time the app plays something. */
    fun saveVolume(app: PlayingApp, volume: Float) {
        val key = storeKey(app.userId, app.packageName)
        val values = ContentValues().apply {
            put(COLUMN_PACKAGE, key)
            put(COLUMN_VOLUME, (volume * 100f).roundToInt())
        }
        runCatching {
            if (context.contentResolver.update(STORE, values, SELECTION, arrayOf(key)) <= 0) {
                context.contentResolver.insert(STORE, values)
            }
        }
    }

    private companion object {
        const val MAX_APPS = 4
        const val STATE_STARTED = 2
        const val STATE_PAUSED = 3
        const val DUAL_APP_USER = 999
        const val WALLPAPER = "com.miui.miwallpaper"
        const val COLUMN_PACKAGE = "_package_name"
        const val COLUMN_VOLUME = "_volume"
        const val SELECTION = "$COLUMN_PACKAGE = ?"
        val STORE: Uri = Uri.parse("content://com.miui.misound.AppVolumeProvider/assistant")
    }
}
