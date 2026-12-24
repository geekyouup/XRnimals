package com.aurawild.xr.spatial

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import androidx.xr.runtime.Session
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.PointSourceParams
import androidx.xr.scenecore.SpatialCapability
import androidx.xr.scenecore.SpatialSoundPool
import androidx.xr.scenecore.scene
import com.aurawild.xr.model.AnimalCatalog
import java.io.Closeable

/**
 * Loads mono 16-bit PCM WAV effects into a sonification SoundPool and routes playback
 * through SceneCore's SpatialSoundPool at the target animal Entity's 3D world pose
 * (so sounds emanate accurately from the animal over XREAL AURA's Bose-tuned audio).
 */
class SpatialAudioController(context: Context) : Closeable {
    private val appContext = context.applicationContext
    private val soundIds = mutableMapOf<String, Int>()
    private val loadedIds = mutableSetOf<Int>()

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(
            AudioAttributes.Builder()
                // Required by Android XR SpatialSoundPool for positional point-source rendering
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .build()
        )
        .build().apply {
            setOnLoadCompleteListener { _, sampleId, status ->
                if (status == 0) {
                    synchronized(loadedIds) {
                        loadedIds.add(sampleId)
                    }
                }
            }
        }

    init {
        preloadAllSounds()
    }

    private fun preloadAllSounds() {
        val paths = buildSet {
            add(AnimalCatalog.PLACE_POP_SOUND_PATH)
            add(AnimalCatalog.PET_CHIME_SOUND_PATH)
            AnimalCatalog.allSpecies.forEach { add(it.soundAssetPath) }
        }
        paths.forEach { path ->
            runCatching {
                appContext.assets.openFd(path).use { afd ->
                    val id = soundPool.load(afd, 1)
                    soundIds[path] = id
                }
            }.onFailure { err ->
                Log.w(TAG, "Unable to preload sound $path: ${err.message}")
            }
        }
    }

    fun playAtEntity(
        session: Session?,
        entity: Entity?,
        soundAssetPath: String,
        volume: Float = 1.0f,
        rate: Float = 1.0f
    ) {
        val soundId = soundIds[soundAssetPath] ?: return
        val isReady = synchronized(loadedIds) { soundId in loadedIds }
        if (!isReady) return

        val canSpatialize = session != null &&
            entity != null &&
            runCatching {
                session.scene.spatialCapabilities.contains(SpatialCapability.SPATIAL_AUDIO)
            }.getOrDefault(false)

        if (canSpatialize) {
            val played = runCatching {
                SpatialSoundPool.play(
                    session = session!!,
                    soundPool = soundPool,
                    soundID = soundId,
                    params = PointSourceParams(),
                    entity = entity!!,
                    volume = volume,
                    priority = 1,
                    loop = 0,
                    rate = rate
                )
            }.getOrDefault(SpatialSoundPool.PLAY_FAILED)
            if (played != SpatialSoundPool.PLAY_FAILED) return
        }

        // Stereo fallback for 2D / Home Space preview
        soundPool.play(soundId, volume, volume, 1, 0, rate)
    }

    override fun close() {
        soundPool.release()
    }

    private companion object {
        const val TAG = "SpatialAudioController"
    }
}
