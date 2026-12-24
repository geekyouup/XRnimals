package com.aurawild.xr

import com.aurawild.xr.model.AnimalCatalog
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BundledAssetsIntegrityTest {

    private fun resolveAssetsDir(): File {
        val candidates = listOf(
            File("src/main/assets"),
            File("app/src/main/assets")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("Could not locate app/src/main/assets from ${File(".").absolutePath}")
    }

    @Test
    fun allCatalogGlbModelsAndReticleAreValidGltf2Binaries() {
        val assetsDir = resolveAssetsDir()
        val expectedGlbs = AnimalCatalog.allSpecies.map { it.assetPath } + listOf(
            AnimalCatalog.RETICLE_ASSET_PATH,
            AnimalCatalog.SHELF_PLANK_ASSET_PATH,
            AnimalCatalog.PET_HEART_ASSET_PATH,
            AnimalCatalog.HAND_TOUCH_ORB_ASSET_PATH
        )
        val staticGlbs = setOf(
            "models/duck.glb",
            AnimalCatalog.SHELF_PLANK_ASSET_PATH,
            AnimalCatalog.HAND_TOUCH_ORB_ASSET_PATH
        )

        expectedGlbs.forEach { relPath ->
            val file = File(assetsDir, relPath)
            assertTrue("Missing asset: ${file.absolutePath}", file.exists())
            val bytes = file.readBytes()
            assertTrue("GLB too small: $relPath", bytes.size > 32)

            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = buf.getInt(0)
            val version = buf.getInt(4)
            val totalLength = buf.getInt(8)
            assertEquals("Invalid glTF magic for $relPath", 0x46546C67, magic)
            assertEquals("Invalid glTF version for $relPath", 2, version)
            assertEquals("GLB header length mismatch for $relPath", bytes.size, totalLength)

            val jsonChunkLen = buf.getInt(12)
            val jsonChunkType = buf.getInt(16)
            assertEquals("First chunk must be JSON in $relPath", 0x4E4F534A, jsonChunkType)

            val jsonText = String(bytes, 20, jsonChunkLen, Charsets.UTF_8)
            val gltf = JSONObject(jsonText)
            assertTrue("$relPath missing meshes", gltf.getJSONArray("meshes").length() >= 1)
            assertTrue("$relPath missing nodes", gltf.getJSONArray("nodes").length() >= 1)
            assertTrue("$relPath missing materials", gltf.getJSONArray("materials").length() >= 1)
            assertTrue("$relPath missing accessors", gltf.getJSONArray("accessors").length() >= 2)
            assertTrue("$relPath missing bufferViews", gltf.getJSONArray("bufferViews").length() >= 2)

            if (relPath !in staticGlbs) {
                val anims = gltf.optJSONArray("animations")
                assertTrue("$relPath should include animations", anims != null && anims.length() >= 1)
            }
        }
    }

    @Test
    fun allSpatialAudioWavsAreValidMono16BitPcm() {
        val assetsDir = resolveAssetsDir()
        val expectedWavs = AnimalCatalog.allSpecies.map { it.soundAssetPath } + listOf(
            AnimalCatalog.PLACE_POP_SOUND_PATH,
            AnimalCatalog.PET_CHIME_SOUND_PATH
        )

        expectedWavs.forEach { relPath ->
            val file = File(assetsDir, relPath)
            assertTrue("Missing sound asset: ${file.absolutePath}", file.exists())
            val bytes = file.readBytes()
            assertTrue("WAV too small: $relPath", bytes.size > 44)

            val header = String(bytes, 0, 4, Charsets.US_ASCII)
            val waveTag = String(bytes, 8, 4, Charsets.US_ASCII)
            assertEquals("RIFF", header)
            assertEquals("WAVE", waveTag)

            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val audioFormat = buf.getShort(20).toInt()
            val channels = buf.getShort(22).toInt()
            val sampleRate = buf.getInt(24)
            val bitsPerSample = buf.getShort(34).toInt()

            assertEquals("WAV must be uncompressed PCM: $relPath", 1, audioFormat)
            assertEquals("Spatial point-source WAV must be mono: $relPath", 1, channels)
            assertEquals("Expected 22050 Hz sample rate: $relPath", 22050, sampleRate)
            assertEquals("Expected 16-bit PCM: $relPath", 16, bitsPerSample)
        }
    }

    private fun readGlbJson(relPath: String): JSONObject {
        val file = File(resolveAssetsDir(), relPath)
        val bytes = file.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val jsonChunkLen = buf.getInt(12)
        return JSONObject(String(bytes, 20, jsonChunkLen, Charsets.UTF_8))
    }

    @Test
    fun foxHasSkinnedEyesAndElephantHasArticulatedAnatomy() {
        val fox = readGlbJson("models/fox.glb")
        val foxMeshes = (0 until fox.getJSONArray("meshes").length()).map {
            fox.getJSONArray("meshes").getJSONObject(it).optString("name")
        }
        assertTrue("fox.glb missing FoxEyesMesh: $foxMeshes", "FoxEyesMesh" in foxMeshes)

        val foxNodes = (0 until fox.getJSONArray("nodes").length()).map {
            fox.getJSONArray("nodes").getJSONObject(it)
        }
        val foxEyeNode = foxNodes.firstOrNull { it.optString("name") == "fox_eyes" }
        assertTrue("fox.glb missing fox_eyes node", foxEyeNode != null)
        assertEquals("fox_eyes should reference skin 0", 0, foxEyeNode!!.getInt("skin"))

        val foxMaterials = (0 until fox.getJSONArray("materials").length()).map {
            fox.getJSONArray("materials").getJSONObject(it).optString("name")
        }
        listOf("FoxEyeSclera", "FoxEyePupil", "FoxEyeCatchlight").forEach { matName ->
            assertTrue("fox.glb missing material $matName: $foxMaterials", matName in foxMaterials)
        }

        val foxAnims = (0 until fox.getJSONArray("animations").length()).map {
            fox.getJSONArray("animations").getJSONObject(it).optString("name")
        }
        listOf("Survey", "Walk", "Run").forEach { anim ->
            assertTrue("fox.glb missing animation $anim: $foxAnims", anim in foxAnims)
        }

        val elephant = readGlbJson("models/elephant.glb")
        val elephantNodeNames = (0 until elephant.getJSONArray("nodes").length()).map {
            elephant.getJSONArray("nodes").getJSONObject(it).optString("name")
        }
        listOf(
            "Body", "LegFL", "LegFR", "LegBL", "LegBR",
            "Head", "TrunkBase", "TrunkTip", "LeftEar", "RightEar", "Tail"
        ).forEach { nodeName ->
            assertTrue("elephant.glb missing node $nodeName: $elephantNodeNames", nodeName in elephantNodeNames)
        }

        val elephantAnims = (0 until elephant.getJSONArray("animations").length()).map {
            elephant.getJSONArray("animations").getJSONObject(it).optString("name")
        }
        listOf("Idle", "Interact", "Roam").forEach { anim ->
            assertTrue("elephant.glb missing animation $anim: $elephantAnims", anim in elephantAnims)
        }

        val turtle = readGlbJson("models/turtle.glb")
        val turtleNodeNames = (0 until turtle.getJSONArray("nodes").length()).map {
            turtle.getJSONArray("nodes").getJSONObject(it).optString("name")
        }
        listOf(
            "Shell", "Head", "FrontLeftFlipper", "FrontRightFlipper",
            "RearLeftFlipper", "RearRightFlipper"
        ).forEach { nodeName ->
            assertTrue("turtle.glb missing node $nodeName: $turtleNodeNames", nodeName in turtleNodeNames)
        }

        val turtleMaterials = (0 until turtle.getJSONArray("materials").length()).map {
            turtle.getJSONArray("materials").getJSONObject(it).optString("name")
        }
        listOf("TurtleScuteJade", "TurtleEyeSclera").forEach { matName ->
            assertTrue("turtle.glb missing material $matName: $turtleMaterials", matName in turtleMaterials)
        }

        val turtleAnims = (0 until turtle.getJSONArray("animations").length()).map {
            turtle.getJSONArray("animations").getJSONObject(it).optString("name")
        }
        listOf("Idle", "Interact", "Roam").forEach { anim ->
            assertTrue("turtle.glb missing animation $anim: $turtleAnims", anim in turtleAnims)
        }
    }
}
