package com.aurawild.xr.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FrontHand
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurawild.xr.model.AnimalBehavior
import com.aurawild.xr.model.AnimalCatalog
import com.aurawild.xr.model.AnimalSpecies
import com.aurawild.xr.model.CoatVariant
import com.aurawild.xr.model.HabitatCategory
import com.aurawild.xr.model.InteractionMode
import com.aurawild.xr.model.PlacedAnimalUiModel
import com.aurawild.xr.model.RoomPerceptionSummary
import com.aurawild.xr.model.SurfaceFilter
import com.aurawild.xr.spatial.SpatialMath
import com.aurawild.xr.ui.theme.AuraColors

@Composable
fun AnimalShelvesSection(
    speciesList: List<AnimalSpecies>,
    selectedSpecies: AnimalSpecies,
    highlightedSpeciesId: String?,
    isSpatialActive: Boolean,
    onSelectSpecies: (AnimalSpecies) -> Unit,
    onArmPlaceSpecies: (AnimalSpecies) -> Unit,
    modifier: Modifier = Modifier,
    spatialShelfOverlay: (@Composable BoxScope.() -> Unit)? = null
) {
    val tiers = listOf(speciesList.take(3), speciesList.drop(3))

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = AuraColors.CardSurface,
        border = BorderStroke(1.dp, AuraColors.BorderSubtle)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Pets,
                        contentDescription = null,
                        tint = AuraColors.CyanPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Animal Shelves",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Text(
                    text = "${speciesList.size} lined up • Pick up & drop on floor",
                    fontSize = 12.sp,
                    color = AuraColors.CyanPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(8.dp))

            // Main showcase Box: 2 equal rows, alcove(0.76) + ledge(4dp) + nameplate(0.24)
            // aligns 1:1 with SpatialMath plank heights (+0.12 and -0.38 from center)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    tiers.forEach { rowSpecies ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            // Upper 76%: Illuminated display alcoves where 3D figurines stand
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(0.76f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowSpecies.forEach { species ->
                                    val accent = Color(species.accentColorHex)
                                    val isActive = species.id == highlightedSpeciesId ||
                                        species.id == selectedSpecies.id
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                                            .background(
                                                Brush.verticalGradient(
                                                    colors = listOf(
                                                        accent.copy(alpha = if (isActive) 0.14f else 0.04f),
                                                        accent.copy(alpha = if (isActive) 0.06f else 0.02f),
                                                        AuraColors.DeepObsidian.copy(alpha = 0.65f)
                                                    )
                                                )
                                            )
                                            .clickable {
                                                onSelectSpecies(species)
                                                onArmPlaceSpecies(species)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (!isSpatialActive) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(54.dp)
                                                        .clip(CircleShape)
                                                        .background(accent.copy(alpha = 0.22f))
                                                        .border(1.5.dp, accent.copy(alpha = 0.75f), CircleShape),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(text = species.emojiBadge, fontSize = 26.sp)
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = accent.copy(alpha = 0.18f)
                                                ) {
                                                    Text(
                                                        text = species.habitat.label,
                                                        color = accent,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Horizontal shelf ledge bar (walnut + warm amber edge glow)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(
                                                Color(0xFF7B4D28),
                                                Color(0xFFB87B46),
                                                Color(0xFF7B4D28)
                                            )
                                        )
                                    )
                            )

                            // Lower 24%: Aligned clickable nameplates
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(0.24f)
                                    .padding(top = 4.dp, bottom = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowSpecies.forEach { species ->
                                    val accent = Color(species.accentColorHex)
                                    val isHighlighted = species.id == highlightedSpeciesId
                                    val isSelected = species.id == selectedSpecies.id
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clickable {
                                                onSelectSpecies(species)
                                                onArmPlaceSpecies(species)
                                            },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isHighlighted || isSelected) {
                                            accent.copy(alpha = 0.16f)
                                        } else {
                                            AuraColors.DeepObsidian
                                        },
                                        border = BorderStroke(
                                            width = if (isHighlighted) 2.dp else if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isHighlighted || isSelected) accent else AuraColors.BorderSubtle
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 8.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = species.name,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = AuraColors.TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = if (isHighlighted) "Pinch to Grab" else species.approxSizeLabel,
                                                    fontSize = 11.sp,
                                                    color = if (isHighlighted) accent else AuraColors.TextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (isSpatialActive) {
                                                Text(text = species.emojiBadge, fontSize = 14.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                spatialShelfOverlay?.invoke(this)
            }
        }
    }
}

@Composable
fun AnimalCatalogSection(
    selectedHabitat: HabitatCategory,
    selectedSpecies: AnimalSpecies,
    onSelectHabitat: (HabitatCategory) -> Unit,
    onSelectSpecies: (AnimalSpecies) -> Unit,
    onQuickSpawnSpecies: (AnimalSpecies) -> Unit,
    modifier: Modifier = Modifier
) {
    val filteredSpecies = AnimalCatalog.filterByHabitat(selectedHabitat)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = AuraColors.CardSurface,
        border = BorderStroke(1.dp, AuraColors.BorderSubtle)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Pets,
                        contentDescription = null,
                        tint = AuraColors.CyanPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "3D Animal Catalog",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Text(
                    text = "${filteredSpecies.size} species",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AuraColors.CyanPrimary
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HabitatCategory.entries.forEach { category ->
                    val isSelected = category == selectedHabitat
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectHabitat(category) },
                        label = {
                            Text(
                                text = category.label,
                                fontSize = 14.sp,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AuraColors.CyanPrimary.copy(alpha = 0.24f),
                            selectedLabelColor = AuraColors.TextPrimary,
                            containerColor = AuraColors.CardElevated,
                            labelColor = AuraColors.TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            selectedBorderColor = AuraColors.CyanPrimary,
                            borderColor = AuraColors.BorderSubtle
                        )
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 172.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                items(filteredSpecies, key = { it.id }) { species ->
                    SpeciesCatalogCard(
                        species = species,
                        isSelected = species.id == selectedSpecies.id,
                        onSelect = { onSelectSpecies(species) },
                        onQuickSpawn = {
                            onSelectSpecies(species)
                            onQuickSpawnSpecies(species)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeciesCatalogCard(
    species: AnimalSpecies,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onQuickSpawn: () -> Unit
) {
    val accent = Color(species.accentColorHex)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(18.dp),
        color = if (isSelected) AuraColors.CardElevated else AuraColors.DeepObsidian,
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) accent else AuraColors.BorderSubtle
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.20f))
                        .border(1.dp, accent.copy(alpha = 0.65f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = species.emojiBadge, fontSize = 20.sp)
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accent.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = species.habitat.label,
                        color = accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = species.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${species.approxSizeLabel} • ${species.preferredSurface.badge}",
                fontSize = 12.sp,
                color = AuraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(6.dp))

            Text(
                text = species.funFact,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = AuraColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(10.dp))

            Button(
                onClick = onQuickSpawn,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isSelected) accent else AuraColors.CardElevated,
                    contentColor = if (isSelected) Color(0xFF07111E) else AuraColors.TextPrimary
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddLocationAlt,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isSelected) "Arm Placement" else "Place in Room",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun SurfacePlacementAndInspectorSection(
    perception: RoomPerceptionSummary,
    selectedSpecies: AnimalSpecies,
    interactionMode: InteractionMode,
    surfaceFilter: SurfaceFilter,
    airPinchPlaceEnabled: Boolean,
    isPlacingAnimal: Boolean = false,
    repeatPlaceEnabled: Boolean = false,
    placedAnimals: List<PlacedAnimalUiModel>,
    selectedAnimalId: String?,
    isSpatialActive: Boolean,
    highlightedSpeciesId: String? = null,
    onSelectSpecies: (AnimalSpecies) -> Unit = {},
    onSurfaceFilterChange: (SurfaceFilter) -> Unit,
    onToggleAirPinchPlace: () -> Unit,
    onToggleRepeatPlace: () -> Unit = {},
    onPlaceOnSurface: () -> Unit,
    onPlaceInFront: () -> Unit,
    onSelectAnimal: (String) -> Unit,
    onPetAnimal: (String) -> Unit,
    onFeedAnimal: (String) -> Unit,
    onChangeBehavior: (String, AnimalBehavior) -> Unit,
    onChangeScale: (String, Float) -> Unit,
    onChangeCoat: (String, CoatVariant) -> Unit,
    onMoveToReticle: (String) -> Unit,
    onRemoveAnimal: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeAnimal = placedAnimals.firstOrNull { it.instanceId == selectedAnimalId }
        ?: placedAnimals.lastOrNull()

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = AuraColors.CardSurface,
        border = BorderStroke(1.dp, AuraColors.BorderSubtle)
    ) {
        Column(
            modifier = Modifier
                .padding(14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Surface Reticle & Spawn Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = AuraColors.DeepObsidian,
                border = BorderStroke(
                    1.dp,
                    if (perception.hasSurfaceHit) AuraColors.EmeraldAccent else AuraColors.BorderSubtle
                )
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (perception.hasSurfaceHit) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.Explore
                                },
                                contentDescription = null,
                                tint = if (perception.hasSurfaceHit) {
                                    AuraColors.EmeraldAccent
                                } else {
                                    AuraColors.CyanPrimary
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (perception.hasSurfaceHit) {
                                    val dist = perception.targetedDistanceMeters?.let { " • ${"%.2f".format(it)}m" } ?: ""
                                    "Locked: ${perception.targetedSurfaceLabel}$dist"
                                } else {
                                    if (isSpatialActive) perception.targetedSurfaceLabel else "2D Room Sandbox"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = if (perception.hasSurfaceHit) {
                                    AuraColors.EmeraldAccent
                                } else {
                                    AuraColors.TextPrimary
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (isSpatialActive) {
                            "Grab any animal off the 3D shelves on the left and drop it on a surface, or pick one below. Reach out to pet, or pinch with two hands to zoom."
                        } else {
                            interactionMode.hint
                        },
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = AuraColors.TextSecondary
                    )

                    if (isSpatialActive) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AnimalCatalog.allSpecies.forEach { species ->
                                val isSelected = species.id == selectedSpecies.id
                                val isHighlighted = species.id == highlightedSpeciesId
                                val accent = Color(species.accentColorHex)
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = when {
                                        isHighlighted -> AuraColors.AmberHighlight.copy(alpha = 0.25f)
                                        isSelected -> accent.copy(alpha = 0.24f)
                                        else -> AuraColors.CardSurface
                                    },
                                    border = BorderStroke(
                                        width = if (isSelected || isHighlighted) 1.5.dp else 1.dp,
                                        color = when {
                                            isHighlighted -> AuraColors.AmberHighlight
                                            isSelected -> accent
                                            else -> AuraColors.BorderSubtle
                                        }
                                    ),
                                    modifier = Modifier.clickable { onSelectSpecies(species) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(text = species.emojiBadge, fontSize = 13.sp)
                                        Text(
                                            text = species.name.substringBefore(" "),
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected || isHighlighted) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected || isHighlighted) AuraColors.TextPrimary else AuraColors.TextSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Surface Filter Chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SurfaceFilter.entries.forEach { filter ->
                            val selected = filter == surfaceFilter
                            FilterChip(
                                selected = selected,
                                onClick = { onSurfaceFilterChange(filter) },
                                label = { Text(filter.label, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AuraColors.EmeraldAccent.copy(alpha = 0.22f),
                                    selectedLabelColor = AuraColors.TextPrimary
                                )
                            )
                        }
                    }

                    if (isSpatialActive) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Repeat Place after drop",
                                fontSize = 13.sp,
                                color = AuraColors.TextSecondary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = repeatPlaceEnabled,
                                onCheckedChange = { onToggleRepeatPlace() },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = AuraColors.EmeraldAccent,
                                    checkedTrackColor = AuraColors.EmeraldAccent.copy(alpha = 0.35f)
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onPlaceOnSurface,
                            modifier = Modifier.weight(1.35f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isPlacingAnimal) AuraColors.CyanPrimary else AuraColors.EmeraldAccent,
                                contentColor = Color(0xFF042117)
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = if (isSpatialActive) {
                                    if (isPlacingAnimal) {
                                        "Drop Here"
                                    } else {
                                        "Aim & Place ${selectedSpecies.emojiBadge}"
                                    }
                                } else {
                                    "Place ${selectedSpecies.emojiBadge} on Surface"
                                },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onPlaceInFront,
                            modifier = Modifier.weight(0.95f),
                            border = BorderStroke(1.dp, AuraColors.CyanPrimary),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = if (isSpatialActive) "Near Hand" else "In Room",
                                fontSize = 13.sp,
                                color = AuraColors.CyanPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // 2. Placed Animals & Interactive Inspector
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Room Menagerie (${placedAnimals.size})",
                    style = MaterialTheme.typography.titleSmall
                )
                if (placedAnimals.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onClearAll,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        border = BorderStroke(1.dp, AuraColors.CoralDanger.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = null,
                            tint = AuraColors.CoralDanger,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Clear", fontSize = 12.sp, color = AuraColors.CoralDanger)
                    }
                }
            }

            if (placedAnimals.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AuraColors.DeepObsidian,
                    border = BorderStroke(1.dp, AuraColors.BorderSubtle)
                ) {
                    Text(
                        text = "No animals in your room yet. Pick an animal on the left and tap \"Place on Surface\" (or pinch while aiming the cyan reticle at a table or floor).",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                // Horizontal selector of placed animals
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    placedAnimals.forEach { animal ->
                        val selected = activeAnimal?.instanceId == animal.instanceId
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectAnimal(animal.instanceId) },
                            label = {
                                Text(
                                    text = "${animal.species.emojiBadge} ${animal.nickname} (${animal.surfaceLabel})",
                                    fontSize = 13.sp,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AuraColors.CyanPrimary.copy(alpha = 0.25f),
                                selectedLabelColor = AuraColors.TextPrimary
                            )
                        )
                    }
                }

                activeAnimal?.let { animal ->
                    ActiveAnimalInspectorCard(
                        animal = animal,
                        canMoveToReticle = perception.hasSurfaceHit && isSpatialActive,
                        onPet = { onPetAnimal(animal.instanceId) },
                        onFeed = { onFeedAnimal(animal.instanceId) },
                        onBehavior = { b -> onChangeBehavior(animal.instanceId, b) },
                        onScale = { s -> onChangeScale(animal.instanceId, s) },
                        onCoat = { c -> onChangeCoat(animal.instanceId, c) },
                        onMoveToReticle = { onMoveToReticle(animal.instanceId) },
                        onRemove = { onRemoveAnimal(animal.instanceId) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveAnimalInspectorCard(
    animal: PlacedAnimalUiModel,
    canMoveToReticle: Boolean,
    onPet: () -> Unit,
    onFeed: () -> Unit,
    onBehavior: (AnimalBehavior) -> Unit,
    onScale: (Float) -> Unit,
    onCoat: (CoatVariant) -> Unit,
    onMoveToReticle: () -> Unit,
    onRemove: () -> Unit
) {
    val accent = Color(animal.species.accentColorHex)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = AuraColors.DeepObsidian,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${animal.species.emojiBadge} ${animal.nickname}",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "${animal.surfaceLabel} • ${animal.lastStatusNote}",
                        fontSize = 12.sp,
                        color = AuraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onRemove) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Remove animal",
                        tint = AuraColors.CoralDanger
                    )
                }
            }

            // Bond & Happiness Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = AuraColors.CoralDanger,
                    modifier = Modifier.size(16.dp)
                )
                LinearProgressIndicator(
                    progress = { animal.happinessPercent / 100f },
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = AuraColors.EmeraldAccent,
                    trackColor = AuraColors.CardElevated
                )
                Text(
                    text = "${animal.happinessPercent}%",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AuraColors.EmeraldAccent
                )
            }

            // Primary Interactive Actions: Pet/Call, Feed Treat, Play Trick
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ActionButtonChip(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    label = "Pet & Call",
                    tint = AuraColors.CyanPrimary,
                    onClick = onPet,
                    modifier = Modifier.weight(1f)
                )
                ActionButtonChip(
                    icon = Icons.Rounded.Restaurant,
                    label = "Feed Treat",
                    tint = AuraColors.AmberHighlight,
                    onClick = onFeed,
                    modifier = Modifier.weight(1f)
                )
                ActionButtonChip(
                    icon = Icons.Rounded.PlayArrow,
                    label = "Trick",
                    tint = AuraColors.EmeraldAccent,
                    onClick = { onBehavior(AnimalBehavior.TRICK) },
                    modifier = Modifier.weight(1f)
                )
            }

            // Behavior State Chips: Idle, Roam Surface, Look at Me
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    AnimalBehavior.IDLE,
                    AnimalBehavior.ROAMING,
                    AnimalBehavior.LOOK_AT_USER
                ).forEach { b ->
                    val active = animal.behavior == b
                    FilterChip(
                        selected = active,
                        onClick = { onBehavior(b) },
                        label = { Text(b.label, fontSize = 12.sp, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent.copy(alpha = 0.25f),
                            selectedLabelColor = AuraColors.TextPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (canMoveToReticle) {
                OutlinedButton(
                    onClick = onMoveToReticle,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, AuraColors.EmeraldAccent),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = null,
                        tint = AuraColors.EmeraldAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Move to Locked Surface Reticle", fontSize = 13.sp, color = AuraColors.EmeraldAccent)
                }
            }

            // Size Slider + Quick Presets
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Scale: ${"%.2f".format(animal.scaleMultiplier)}x • 2-Hand Pinch Zoom",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = AuraColors.TextPrimary
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "0.25x" to 0.25f,
                        "0.5x" to 0.5f,
                        "1.0x" to 1.0f,
                        "2.0x" to 2.0f,
                        "3.5x" to 3.5f
                    ).forEach { (label, factor) ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = AuraColors.CardElevated,
                            modifier = Modifier.clickable { onScale(factor) }
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                color = AuraColors.CyanPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                Slider(
                    value = animal.scaleMultiplier,
                    onValueChange = onScale,
                    valueRange = animal.species.minScaleMultiplier..animal.species.maxScaleMultiplier,
                    colors = SliderDefaults.colors(
                        thumbColor = AuraColors.CyanPrimary,
                        activeTrackColor = AuraColors.CyanPrimary
                    )
                )
            }

            // PBR Coat Material Variants (great for XREAL AURA OST visibility!)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = AuraColors.CyanPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "PBR Coat Finish",
                        fontSize = 13.sp,
                        color = AuraColors.TextSecondary
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CoatVariant.entries.forEach { variant ->
                        val active = animal.coatVariant == variant
                        FilterChip(
                            selected = active,
                            onClick = { onCoat(variant) },
                            label = { Text(variant.label, fontSize = 12.sp, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AuraColors.CyanPrimary.copy(alpha = 0.25f),
                                selectedLabelColor = AuraColors.TextPrimary
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionButtonChip(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = tint.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = AuraColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

fun modeIconFor(mode: InteractionMode): ImageVector {
    return when (mode) {
        InteractionMode.AIM_AND_PLACE -> Icons.Rounded.AddLocationAlt
        InteractionMode.INTERACT_AND_PET -> Icons.Rounded.FrontHand
        InteractionMode.HAND_SCULPT -> Icons.Rounded.PanTool
    }
}

@Composable
fun StatusPillChip(
    text: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = accent.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f))
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = AuraColors.TextPrimary,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun PlacedAnimalsMenuSection(
    placedAnimals: List<PlacedAnimalUiModel>,
    selectedAnimalId: String?,
    onSelectAnimal: (String) -> Unit,
    onToggleRoam: (String) -> Unit,
    onChangeScale: (String, Float) -> Unit,
    onRemoveAnimal: (String) -> Unit,
    onClearAll: () -> Unit,
    onAllLook: () -> Unit,
    onAllRoam: () -> Unit,
    onAllTrick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasAnimals = placedAnimals.isNotEmpty()
    val allLooking = hasAnimals && placedAnimals.all { it.behavior == AnimalBehavior.LOOK_AT_USER }
    val allRoaming = hasAnimals && placedAnimals.all { it.behavior == AnimalBehavior.ROAMING }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Single-line Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Pets,
                    contentDescription = null,
                    tint = AuraColors.CyanPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Placed Animals (${placedAnimals.size})",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (hasAnimals) {
                OutlinedButton(
                    onClick = onClearAll,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    border = BorderStroke(1.dp, AuraColors.CoralDanger.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        tint = AuraColors.CoralDanger,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Clear", fontSize = 12.sp, color = AuraColors.CoralDanger, maxLines = 1)
                }
            }
        }

        // 2. Scrollable Single-Line Animal List
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (!hasAnimals) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = AuraColors.CardSurface,
                    border = BorderStroke(1.dp, AuraColors.BorderSubtle)
                ) {
                    Text(
                        text = "No animals placed yet. Pick any animal off the 3D shelf on the left and drop it in your room.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AuraColors.TextSecondary,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    placedAnimals.forEach { animal ->
                        PlacedAnimalSingleLineRow(
                            animal = animal,
                            isSelected = animal.instanceId == selectedAnimalId,
                            onSelect = { onSelectAnimal(animal.instanceId) },
                            onToggleRoam = { onToggleRoam(animal.instanceId) },
                            onScaleDown = {
                                onChangeScale(
                                    animal.instanceId,
                                    SpatialMath.stepScaleMultiplier(
                                        currentMultiplier = animal.scaleMultiplier,
                                        direction = -1,
                                        minMultiplier = animal.species.minScaleMultiplier,
                                        maxMultiplier = animal.species.maxScaleMultiplier
                                    )
                                )
                            },
                            onResetScale = { onChangeScale(animal.instanceId, 1.0f) },
                            onScaleUp = {
                                onChangeScale(
                                    animal.instanceId,
                                    SpatialMath.stepScaleMultiplier(
                                        currentMultiplier = animal.scaleMultiplier,
                                        direction = +1,
                                        minMultiplier = animal.species.minScaleMultiplier,
                                        maxMultiplier = animal.species.maxScaleMultiplier
                                    )
                                )
                            },
                            onDelete = { onRemoveAnimal(animal.instanceId) }
                        )
                    }
                }
            }
        }

        // 3. Bottom Action Bar: Look, Roam, Trick
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onAllLook,
                enabled = hasAnimals,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (allLooking) AuraColors.CyanPrimary.copy(alpha = 0.22f) else Color.Transparent,
                    contentColor = if (allLooking) AuraColors.CyanPrimary else AuraColors.TextPrimary
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = when {
                        !hasAnimals -> AuraColors.BorderSubtle
                        allLooking -> AuraColors.CyanPrimary
                        else -> AuraColors.BorderGlow
                    }
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
            ) {
                Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("Look", fontSize = 13.sp, maxLines = 1, softWrap = false)
            }

            OutlinedButton(
                onClick = onAllRoam,
                enabled = hasAnimals,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (allRoaming) AuraColors.CyanPrimary.copy(alpha = 0.22f) else Color.Transparent,
                    contentColor = if (allRoaming) AuraColors.CyanPrimary else AuraColors.TextPrimary
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = when {
                        !hasAnimals -> AuraColors.BorderSubtle
                        allRoaming -> AuraColors.CyanPrimary
                        else -> AuraColors.BorderGlow
                    }
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
            ) {
                Icon(Icons.Rounded.Waves, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("Roam", fontSize = 13.sp, maxLines = 1, softWrap = false)
            }

            Button(
                onClick = onAllTrick,
                enabled = hasAnimals,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AuraColors.EmeraldAccent,
                    contentColor = Color(0xFF042117),
                    disabledContainerColor = AuraColors.EmeraldAccent.copy(alpha = 0.25f),
                    disabledContentColor = AuraColors.TextSecondary
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("Trick", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun PlacedAnimalSingleLineRow(
    animal: PlacedAnimalUiModel,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onToggleRoam: () -> Unit,
    onScaleDown: () -> Unit,
    onResetScale: () -> Unit,
    onScaleUp: () -> Unit,
    onDelete: () -> Unit
) {
    val accent = Color(animal.species.accentColorHex)
    val isRoaming = animal.behavior == AnimalBehavior.ROAMING
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) accent.copy(alpha = 0.14f) else AuraColors.CardSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isSelected) accent else AuraColors.BorderSubtle
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = animal.species.emojiBadge,
                fontSize = 18.sp,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = animal.nickname,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = AuraColors.TextPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                modifier = Modifier
                    .size(32.dp)
                    .clickable(onClick = onToggleRoam),
                shape = RoundedCornerShape(10.dp),
                color = if (isRoaming) AuraColors.CyanPrimary.copy(alpha = 0.24f) else AuraColors.DeepObsidian,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isRoaming) AuraColors.CyanPrimary else AuraColors.BorderSubtle
                )
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Waves,
                        contentDescription = if (isRoaming) "Stop roaming ${animal.nickname}" else "Roam ${animal.nickname}",
                        tint = if (isRoaming) AuraColors.CyanPrimary else AuraColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Surface(
                modifier = Modifier
                    .size(32.dp)
                    .clickable(onClick = onScaleDown),
                shape = RoundedCornerShape(10.dp),
                color = AuraColors.DeepObsidian,
                border = BorderStroke(1.dp, AuraColors.CyanPrimary.copy(alpha = 0.45f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Scale down ${animal.nickname}",
                        tint = AuraColors.CyanPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Surface(
                modifier = Modifier
                    .width(48.dp)
                    .height(32.dp)
                    .clickable(onClick = onResetScale),
                shape = RoundedCornerShape(10.dp),
                color = AuraColors.DeepObsidian,
                border = BorderStroke(1.dp, AuraColors.CyanPrimary.copy(alpha = 0.45f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = formatScaleBadge(animal.scaleMultiplier),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AuraColors.CyanPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Surface(
                modifier = Modifier
                    .size(32.dp)
                    .clickable(onClick = onScaleUp),
                shape = RoundedCornerShape(10.dp),
                color = AuraColors.DeepObsidian,
                border = BorderStroke(1.dp, AuraColors.CyanPrimary.copy(alpha = 0.45f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Scale up ${animal.nickname}",
                        tint = AuraColors.CyanPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Surface(
                modifier = Modifier
                    .size(32.dp)
                    .clickable(onClick = onDelete),
                shape = RoundedCornerShape(10.dp),
                color = AuraColors.CoralDanger.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, AuraColors.CoralDanger.copy(alpha = 0.55f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete ${animal.nickname}",
                        tint = AuraColors.CoralDanger,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

private fun formatScaleBadge(scale: Float): String {
    val raw = "%.2f".format(scale).trimEnd('0')
    return if (raw.endsWith('.')) "${raw}0x" else "${raw}x"
}
