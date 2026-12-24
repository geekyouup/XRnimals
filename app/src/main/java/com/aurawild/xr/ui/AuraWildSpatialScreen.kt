package com.aurawild.xr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.xr.compose.platform.LocalSession
import androidx.xr.compose.platform.LocalSpatialCapabilities
import androidx.xr.compose.spatial.Orbiter
import androidx.xr.compose.spatial.OrbiterPosition
import androidx.xr.compose.spatial.PlanarEmbeddedSubspace
import androidx.xr.compose.spatial.Subspace
import androidx.xr.compose.subspace.SceneCoreEntity
import androidx.xr.compose.subspace.SpatialPanel
import androidx.xr.compose.subspace.SpatialRow
import androidx.xr.compose.subspace.SpatialSpacer
import androidx.xr.compose.subspace.layout.SpatialAlignment
import androidx.xr.compose.subspace.layout.SpatialArrangement
import androidx.xr.compose.subspace.layout.SpatialRoundedCornerShape
import androidx.xr.compose.subspace.layout.SubspaceModifier
import androidx.xr.compose.subspace.layout.height
import androidx.xr.compose.subspace.layout.movable
import androidx.xr.compose.subspace.layout.width
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.scene
import com.aurawild.xr.model.AnimalBehavior
import com.aurawild.xr.model.AnimalCatalog
import com.aurawild.xr.model.AnimalSpecies
import com.aurawild.xr.model.InteractionMode
import com.aurawild.xr.model.RoomPerceptionSummary
import com.aurawild.xr.spatial.XrMenagerieController
import com.aurawild.xr.ui.theme.AuraColors

@Composable
fun AuraWildRootScreen(
    controller: XrMenagerieController,
    onRequestPermissions: () -> Unit
) {
    val spatialCapabilities = LocalSpatialCapabilities.current
    val session = LocalSession.current

    if (spatialCapabilities.isSpatialUiEnabled) {
        Subspace {
            AuraWildFullSpaceView(
                controller = controller,
                onRequestPermissions = onRequestPermissions,
                onRequestHomeSpace = { session?.scene?.requestHomeSpace() }
            )
        }
    } else {
        AuraWildHomeSpaceScreen(
            controller = controller,
            canRequestFullSpace = session != null,
            onRequestPermissions = onRequestPermissions,
            onRequestFullSpace = { session?.scene?.requestFullSpace() }
        )
    }
}

@Composable
private fun AuraWildFullSpaceView(
    controller: XrMenagerieController,
    onRequestPermissions: () -> Unit,
    onRequestHomeSpace: () -> Unit
) {
    val perception by controller.perceptionSummary.collectAsStateWithLifecycle()
    val placedAnimals by controller.placedAnimals.collectAsStateWithLifecycle()
    val selectedAnimalId by controller.selectedAnimalId.collectAsStateWithLifecycle()
    val selectedSpecies by controller.selectedSpecies.collectAsStateWithLifecycle()
    val isCompactHud by controller.isCompactHud.collectAsStateWithLifecycle()
    val isPlacingAnimal by controller.isPlacingAnimal.collectAsStateWithLifecycle()
    val activeZoomStatus by controller.activeZoomStatus.collectAsStateWithLifecycle()
    val activePetStatus by controller.activePetStatus.collectAsStateWithLifecycle()
    val activeShelfStatus by controller.activeShelfStatus.collectAsStateWithLifecycle()

    BackHandler(enabled = isPlacingAnimal) {
        controller.cancelPlacement()
    }

    if (isPlacingAnimal || isCompactHud) {
        val panelWidth = if (isPlacingAnimal) 640.dp else 620.dp
        val panelHeight = if (isPlacingAnimal) 164.dp else 156.dp

        SpatialPanel(
            modifier = SubspaceModifier
                .width(panelWidth)
                .height(panelHeight)
                .movable(),
            shape = SpatialRoundedCornerShape(CornerSize(28.dp))
        ) {
            Orbiter(
                position = OrbiterPosition.TopCenter(),
                shape = SpatialRoundedCornerShape(CornerSize(50))
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = AuraColors.DeepObsidian,
                    border = BorderStroke(1.dp, AuraColors.BorderGlow)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "AuraWild XR",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = AuraColors.CyanPrimary
                        )

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isPlacingAnimal) AuraColors.EmeraldAccent else AuraColors.CyanPrimary,
                            modifier = Modifier.clickable {
                                if (isPlacingAnimal) {
                                    controller.cancelPlacement()
                                } else {
                                    controller.startPlacingSpecies(selectedSpecies)
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isPlacingAnimal) Icons.Rounded.Close else Icons.Rounded.AddLocationAlt,
                                    contentDescription = null,
                                    tint = Color(0xFF04131E),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = if (isPlacingAnimal) {
                                        "Placing... (Pinch/Click)"
                                    } else {
                                        "Place ${selectedSpecies.emojiBadge} ${selectedSpecies.name}"
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF04131E)
                                )
                            }
                        }

                        IconButton(
                            onClick = { controller.toggleCompactHud() },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (isCompactHud) Icons.Rounded.OpenInFull else Icons.Rounded.CloseFullscreen,
                                contentDescription = "Toggle Compact OST HUD",
                                tint = AuraColors.CyanPrimary
                            )
                        }

                        OutlinedButton(
                            onClick = onRequestHomeSpace,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, AuraColors.BorderSubtle),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text("Home", fontSize = 12.sp, color = AuraColors.TextSecondary)
                        }
                    }
                }
            }

            if (placedAnimals.isNotEmpty()) {
                Orbiter(
                    position = OrbiterPosition.BottomCenter(),
                    shape = SpatialRoundedCornerShape(CornerSize(50))
                ) {
                    RoomSwarmOrbiterContent(
                        placedCount = placedAnimals.size,
                        onAllLook = { controller.applyBehaviorToAll(AnimalBehavior.LOOK_AT_USER) },
                        onAllRoam = { controller.applyBehaviorToAll(AnimalBehavior.ROAMING) },
                        onAllTrick = { controller.applyBehaviorToAll(AnimalBehavior.TRICK) }
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxSize(),
                color = AuraColors.DeepObsidian,
                border = BorderStroke(1.5.dp, AuraColors.BorderGlow),
                shape = RoundedCornerShape(28.dp)
            ) {
                if (isPlacingAnimal) {
                    PlacementArmedHudContent(
                        selectedSpecies = selectedSpecies,
                        perception = perception,
                        onDropHere = controller::confirmPlacement,
                        onCancel = controller::cancelPlacement
                    )
                } else {
                    CompactOstHudContent(
                        controller = controller,
                        selectedSpeciesName = "${selectedSpecies.emojiBadge} ${selectedSpecies.name}",
                        surfaceTargetText = if (perception.hasSurfaceHit) {
                            "Target: ${perception.targetedSurfaceLabel}"
                        } else {
                            "Look at a table, floor, or wall"
                        },
                        onCycleSpecies = {
                            val list = AnimalCatalog.allSpecies
                            val nextIdx = (list.indexOfFirst { it.id == selectedSpecies.id } + 1) % list.size
                            controller.selectSpecies(list[nextIdx])
                        }
                    )
                }
            }
        }
    } else {
        // Open-air 2-tier 3D wooden shelf rack floats in the left 520dp spacer with zero dark backing box
        SpatialRow(
            verticalAlignment = SpatialAlignment.CenterVertically,
            horizontalArrangement = SpatialArrangement.spacedBy(24.dp)
        ) {
            SpatialSpacer(
                modifier = SubspaceModifier
                    .width(520.dp)
                    .height(530.dp)
            )

            SpatialPanel(
                modifier = SubspaceModifier
                    .width(450.dp)
                    .height(530.dp)
                    .movable(),
                shape = SpatialRoundedCornerShape(CornerSize(28.dp))
            ) {
                // Compact Top Orbiter sized cleanly within 450dp so it never overhangs the 3D shelves
                Orbiter(
                    position = OrbiterPosition.TopCenter(),
                    shape = SpatialRoundedCornerShape(CornerSize(50))
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = AuraColors.DeepObsidian,
                        border = BorderStroke(1.dp, AuraColors.BorderGlow)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "AuraWild XR",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = AuraColors.CyanPrimary
                            )

                            IconButton(
                                onClick = { controller.toggleCompactHud() },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloseFullscreen,
                                    contentDescription = "Toggle Compact OST HUD",
                                    tint = AuraColors.CyanPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            OutlinedButton(
                                onClick = onRequestHomeSpace,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                border = BorderStroke(1.dp, AuraColors.BorderSubtle),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text("Home", fontSize = 12.sp, color = AuraColors.TextSecondary)
                            }
                        }
                    }
                }

                // Main 450dp Spatial Inspector Body (focused on placed animals list + bottom Look/Roam/Trick bar)
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = AuraColors.DeepObsidian,
                    border = BorderStroke(1.5.dp, AuraColors.BorderGlow),
                    shape = RoundedCornerShape(28.dp)
                ) {
                    val session = LocalSession.current
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (session != null) {
                            DisposableEffect(session) {
                                onDispose {
                                    controller.unbindShelfAnchorEntity()
                                }
                            }
                            Box(modifier = Modifier.size(1.dp)) {
                                PlanarEmbeddedSubspace {
                                    SceneCoreEntity(
                                        factory = {
                                            Entity.create(session, "PanelPoseAnchor")
                                                .also(controller::bindShelfAnchorEntity)
                                        }
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Show transient 1-line status pill only during active shelf/zoom/pet feedback
                            val activeStatus = activeShelfStatus
                                ?: activeZoomStatus
                                ?: activePetStatus
                            if (activeStatus != null) {
                                val statusAccent = when {
                                    activeShelfStatus != null -> AuraColors.AmberHighlight
                                    activeZoomStatus != null -> AuraColors.EmeraldAccent
                                    else -> Color(0xFFF472B6)
                                }
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = statusAccent.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, statusAccent.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = activeStatus,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = statusAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            // Permission / Perception banner if permissions are missing
                            if (!perception.hasScenePermission || !perception.hasHandPermission) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = AuraColors.AmberHighlight.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, AuraColors.AmberHighlight.copy(alpha = 0.6f))
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = perception.statusBanner,
                                            fontSize = 12.sp,
                                            color = AuraColors.TextPrimary,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Button(
                                            onClick = onRequestPermissions,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = AuraColors.AmberHighlight,
                                                contentColor = Color(0xFF1A1202)
                                            ),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text("Enable", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }

                            PlacedAnimalsMenuSection(
                                placedAnimals = placedAnimals,
                                selectedAnimalId = selectedAnimalId,
                                onSelectAnimal = controller::selectPlacedAnimal,
                                onToggleRoam = controller::toggleAnimalRoam,
                                onChangeScale = controller::setAnimalScale,
                                onRemoveAnimal = controller::removeAnimal,
                                onClearAll = controller::clearRoom,
                                onAllLook = { controller.applyBehaviorToAll(AnimalBehavior.LOOK_AT_USER) },
                                onAllRoam = { controller.applyBehaviorToAll(AnimalBehavior.ROAMING) },
                                onAllTrick = { controller.applyBehaviorToAll(AnimalBehavior.TRICK) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomSwarmOrbiterContent(
    placedCount: Int,
    onAllLook: () -> Unit,
    onAllRoam: () -> Unit,
    onAllTrick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = AuraColors.DeepObsidian,
        border = BorderStroke(1.dp, AuraColors.BorderGlow)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "$placedCount in room",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = AuraColors.EmeraldAccent
            )
            OutlinedButton(
                onClick = onAllLook,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(Icons.Rounded.Visibility, null, Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Look", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onAllRoam,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(Icons.Rounded.Waves, null, Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Roam", fontSize = 12.sp)
            }
            Button(
                onClick = onAllTrick,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AuraColors.EmeraldAccent,
                    contentColor = Color(0xFF042117)
                )
            ) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Trick!", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PlacementArmedHudContent(
    selectedSpecies: AnimalSpecies,
    perception: RoomPerceptionSummary,
    onDropHere: () -> Unit,
    onCancel: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Placing ${selectedSpecies.emojiBadge} ${selectedSpecies.name}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = AuraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val lockLabel = if (perception.hasSurfaceHit) {
                    val dist = perception.targetedDistanceMeters?.let { " • ${"%.2f".format(it)}m" } ?: ""
                    "Locked: ${perception.targetedSurfaceLabel}$dist"
                } else {
                    "Aim Anywhere"
                }
                StatusPillChip(
                    text = lockLabel,
                    accent = if (perception.hasSurfaceHit) AuraColors.EmeraldAccent else AuraColors.CyanPrimary
                )
            }
            Text(
                text = "Look or point anywhere in the room, then Pinch Fingers or Click Anywhere to drop",
                fontSize = 13.sp,
                lineHeight = 17.sp,
                color = AuraColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onDropHere,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AuraColors.EmeraldAccent,
                    contentColor = Color(0xFF042117)
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Drop Here", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = onCancel,
                border = BorderStroke(1.dp, AuraColors.BorderGlow),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = AuraColors.TextPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Cancel", fontSize = 14.sp, color = AuraColors.TextPrimary)
            }
        }
    }
}

@Composable
private fun CompactOstHudContent(
    controller: XrMenagerieController,
    selectedSpeciesName: String,
    surfaceTargetText: String,
    onCycleSpecies: () -> Unit
) {
    val isPlacingAnimal by controller.isPlacingAnimal.collectAsStateWithLifecycle()

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedButton(
            onClick = onCycleSpecies,
            border = BorderStroke(1.dp, AuraColors.CyanPrimary),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(
                text = "$selectedSpeciesName ↻",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = AuraColors.TextPrimary
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = surfaceTargetText,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = AuraColors.EmeraldAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Compact OST HUD • 85%+ clear real-world view",
                fontSize = 12.sp,
                color = AuraColors.TextSecondary,
                maxLines = 1
            )
        }

        Button(
            onClick = {
                if (isPlacingAnimal) {
                    controller.confirmPlacement()
                } else {
                    controller.startPlacingSpecies()
                }
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = AuraColors.EmeraldAccent,
                contentColor = Color(0xFF042117)
            ),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Place Here", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }

        OutlinedButton(
            onClick = controller::toggleCompactHud,
            border = BorderStroke(1.dp, AuraColors.BorderGlow),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Shelves", fontSize = 14.sp, color = AuraColors.CyanPrimary)
        }
    }
}

@Composable
fun AuraWildHomeSpaceScreen(
    controller: XrMenagerieController,
    canRequestFullSpace: Boolean,
    onRequestPermissions: () -> Unit,
    onRequestFullSpace: () -> Unit
) {
    val perception by controller.perceptionSummary.collectAsStateWithLifecycle()
    val placedAnimals by controller.placedAnimals.collectAsStateWithLifecycle()
    val selectedAnimalId by controller.selectedAnimalId.collectAsStateWithLifecycle()
    val selectedSpecies by controller.selectedSpecies.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060B16))
            .padding(18.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header Card
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = AuraColors.CardSurface,
                border = BorderStroke(1.dp, AuraColors.BorderGlow)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Pets,
                                contentDescription = null,
                                tint = AuraColors.CyanPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "AuraWild XR • XREAL AURA Menagerie",
                                style = MaterialTheme.typography.headlineSmall
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (canRequestFullSpace) {
                                "Currently in Home Space window. Enter Full Space to detect real tables, floors & walls with 3D animals."
                            } else {
                                "2D Room Preview Mode. Install on XREAL AURA or Android XR Emulator for live surface anchoring & hand tracking."
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!perception.hasScenePermission || !perception.hasHandPermission) {
                            OutlinedButton(
                                onClick = onRequestPermissions,
                                border = BorderStroke(1.dp, AuraColors.AmberHighlight)
                            ) {
                                Text("Permissions", color = AuraColors.AmberHighlight)
                            }
                        }
                        if (canRequestFullSpace) {
                            Button(
                                onClick = onRequestFullSpace,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AuraColors.CyanPrimary,
                                    contentColor = Color(0xFF04131E)
                                ),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.Fullscreen, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Enter Full Space 3D", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Quick simulated surfaces bar in 2D companion mode
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Quick Sandbox Surface:",
                    style = MaterialTheme.typography.labelLarge,
                    color = AuraColors.TextSecondary
                )
                listOf("Coffee Table", "Hardwood Floor", "Bookshelf Wall").forEach { surfaceName ->
                    OutlinedButton(
                        onClick = { controller.spawnSandboxAnimal(selectedSpecies, surfaceName) },
                        border = BorderStroke(1.dp, AuraColors.EmeraldAccent.copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Place ${selectedSpecies.emojiBadge} on $surfaceName",
                            fontSize = 13.sp,
                            color = AuraColors.EmeraldAccent
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                AnimalShelvesSection(
                    speciesList = AnimalCatalog.allSpecies,
                    selectedSpecies = selectedSpecies,
                    highlightedSpeciesId = null,
                    isSpatialActive = false,
                    onSelectSpecies = controller::selectSpecies,
                    onArmPlaceSpecies = { controller.spawnSandboxAnimal(it, "Coffee Table") },
                    modifier = Modifier.height(340.dp)
                )

                PlacedAnimalsMenuSection(
                    placedAnimals = placedAnimals,
                    selectedAnimalId = selectedAnimalId,
                    onSelectAnimal = controller::selectPlacedAnimal,
                    onToggleRoam = controller::toggleAnimalRoam,
                    onChangeScale = controller::setAnimalScale,
                    onRemoveAnimal = controller::removeAnimal,
                    onClearAll = controller::clearRoom,
                    onAllLook = { controller.applyBehaviorToAll(AnimalBehavior.LOOK_AT_USER) },
                    onAllRoam = { controller.applyBehaviorToAll(AnimalBehavior.ROAMING) },
                    onAllTrick = { controller.applyBehaviorToAll(AnimalBehavior.TRICK) },
                    modifier = Modifier
                        .height(340.dp)
                        .fillMaxWidth()
                )
            }
        }
    }
}
