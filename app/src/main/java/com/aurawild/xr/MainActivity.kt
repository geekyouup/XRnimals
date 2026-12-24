package com.aurawild.xr

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.xr.compose.platform.LocalSession
import androidx.xr.compose.platform.LocalSpatialCapabilities
import androidx.xr.runtime.manifest.HAND_TRACKING
import androidx.xr.runtime.manifest.HEAD_TRACKING
import androidx.xr.runtime.manifest.SCENE_UNDERSTANDING_COARSE
import com.aurawild.xr.spatial.XrMenagerieController
import com.aurawild.xr.ui.AuraWildRootScreen
import com.aurawild.xr.ui.theme.AuraWildTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            AuraWildTheme {
                val context = LocalContext.current
                val session = LocalSession.current
                val spatialCapabilities = LocalSpatialCapabilities.current
                val controller = remember(context) { XrMenagerieController(context) }

                var permissionTick by remember { mutableIntStateOf(0) }

                val requiredPermissions = remember {
                    arrayOf(
                        SCENE_UNDERSTANDING_COARSE,
                        HAND_TRACKING,
                        HEAD_TRACKING
                    )
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    permissionTick++
                }

                val syncPermissions = {
                    val hasScene = ContextCompat.checkSelfPermission(
                        context,
                        SCENE_UNDERSTANDING_COARSE
                    ) == PackageManager.PERMISSION_GRANTED
                    val hasHand = ContextCompat.checkSelfPermission(
                        context,
                        HAND_TRACKING
                    ) == PackageManager.PERMISSION_GRANTED
                    val hasHead = ContextCompat.checkSelfPermission(
                        context,
                        HEAD_TRACKING
                    ) == PackageManager.PERMISSION_GRANTED
                    controller.updatePermissions(
                        sceneUnderstandingGranted = hasScene,
                        handTrackingGranted = hasHand,
                        headTrackingGranted = hasHead
                    )
                    hasScene && hasHand && hasHead
                }

                LaunchedEffect(Unit) {
                    val allGranted = syncPermissions()
                    if (!allGranted) {
                        permissionLauncher.launch(requiredPermissions)
                    }
                }

                LaunchedEffect(permissionTick) {
                    syncPermissions()
                }

                LaunchedEffect(session, spatialCapabilities.isContent3dEnabled) {
                    controller.attachSession(
                        session = session,
                        isSpatial3dEnabled = spatialCapabilities.isContent3dEnabled
                    )
                }

                DisposableEffect(controller) {
                    onDispose {
                        controller.close()
                    }
                }

                AuraWildRootScreen(
                    controller = controller,
                    onRequestPermissions = { permissionLauncher.launch(requiredPermissions) }
                )
            }
        }
    }
}
