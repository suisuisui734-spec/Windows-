package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.data.ControlElementType
import com.example.data.InputProfileEntity
import com.example.data.VirtualControlItem
import com.example.data.WinCoreRepository
import com.example.ui.components.TelemetryPill
import com.example.ui.components.WinCoreSectionHeader
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControlsScreen(
    profiles: List<InputProfileEntity>,
    onSaveProfile: (InputProfileEntity, List<VirtualControlItem>, Float) -> Unit,
    onCreateProfile: (String, List<VirtualControlItem>) -> Unit,
    onDeleteProfile: (InputProfileEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedProfileId by remember { mutableStateOf(profiles.firstOrNull()?.id ?: 0L) }
    val activeProfile = profiles.firstOrNull { it.id == selectedProfileId } ?: profiles.firstOrNull()

    var editableControls by remember(activeProfile?.id) {
        mutableStateOf(
            activeProfile?.let { WinCoreRepository.decodeControls(it.controlsJson) } ?: emptyList()
        )
    }
    var opacity by remember(activeProfile?.id) {
        mutableFloatStateOf(activeProfile?.opacity ?: 0.72f)
    }
    var selectedControlId by remember(activeProfile?.id) { mutableStateOf<String?>(null) }
    var showNewProfileDialog by remember { mutableStateOf(false) }

    LaunchedEffect(profiles) {
        if (activeProfile == null && profiles.isNotEmpty()) {
            selectedProfileId = profiles.first().id
        }
    }

    if (showNewProfileDialog) {
        var newName by remember { mutableStateOf("Profil Kustom") }
        AlertDialog(
            onDismissRequest = { showNewProfileDialog = false },
            title = { Text("Buat Profil Kontrol Baru") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Nama Profil") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    onCreateProfile(newName, editableControls)
                    showNewProfileDialog = false
                }) { Text("Buat") }
            },
            dismissButton = {
                TextButton(onClick = { showNewProfileDialog = false }) { Text("Batal") }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            WinCoreSectionHeader(
                title = "Editor Kontrol Sentuh Virtual",
                subtitle = "Seret tombol di kanvas untuk mengatur tata letak gamepad, mouse trackpad & hotkey PC",
                trailing = {
                    OutlinedButton(
                        onClick = { showNewProfileDialog = true },
                        modifier = Modifier.testTag("new_input_profile_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Profil")
                    }
                }
            )
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                profiles.forEach { profile ->
                    FilterChip(
                        selected = profile.id == activeProfile?.id,
                        onClick = { selectedProfileId = profile.id },
                        label = { Text(profile.name) }
                    )
                }
            }
        }

        if (activeProfile != null) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, Cyan400.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TelemetryPill(
                                label = "Seret elemen untuk geser posisi",
                                icon = Icons.Rounded.TouchApp,
                                accentColor = Cyan400
                            )
                            Text(
                                text = "Opasitas ${(opacity * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(250.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(14.dp)
                                )
                        ) {
                            val density = LocalDensity.current
                            val widthPx = with(density) { maxWidth.toPx() }
                            val heightPx = with(density) { maxHeight.toPx() }

                            Text(
                                text = "16:9 WORKSPACE PREVIEW",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                modifier = Modifier.align(Alignment.Center)
                            )

                            editableControls.forEach { item ->
                                val baseSizeDp = when (item.type) {
                                    ControlElementType.DPAD,
                                    ControlElementType.ANALOG_STICK,
                                    ControlElementType.MOUSE_PAD -> 62.dp
                                    else -> 44.dp
                                } * item.scale
                                val sizePx = with(density) { baseSizeDp.toPx() }
                                val isSelected = selectedControlId == item.id

                                Box(
                                    modifier = Modifier
                                        .offset {
                                            IntOffset(
                                                (item.xFraction * widthPx - sizePx / 2f)
                                                    .roundToInt()
                                                    .coerceIn(0, (widthPx - sizePx).roundToInt().coerceAtLeast(0)),
                                                (item.yFraction * heightPx - sizePx / 2f)
                                                    .roundToInt()
                                                    .coerceIn(0, (heightPx - sizePx).roundToInt().coerceAtLeast(0))
                                            )
                                        }
                                        .size(baseSizeDp)
                                        .alpha(opacity)
                                        .clip(
                                            if (item.type == ControlElementType.MOUSE_PAD ||
                                                item.type == ControlElementType.TRIGGER_BUTTON ||
                                                item.type == ControlElementType.KEY_BUTTON
                                            ) RoundedCornerShape(12.dp) else CircleShape
                                        )
                                        .background(
                                            if (isSelected) Cyan400.copy(alpha = 0.35f)
                                            else MaterialTheme.colorScheme.surfaceContainerHigh
                                        )
                                        .border(
                                            width = if (isSelected) 2.dp else 1.2.dp,
                                            color = if (isSelected) Amber400 else Cyan400,
                                            shape = if (item.type == ControlElementType.MOUSE_PAD ||
                                                item.type == ControlElementType.TRIGGER_BUTTON ||
                                                item.type == ControlElementType.KEY_BUTTON
                                            ) RoundedCornerShape(12.dp) else CircleShape
                                        )
                                        .pointerInput(item.id, widthPx, heightPx) {
                                            detectTapGestures { selectedControlId = item.id }
                                        }
                                        .pointerInput(item.id, widthPx, heightPx) {
                                            detectDragGestures { change, dragAmount ->
                                                change.consume()
                                                selectedControlId = item.id
                                                editableControls = editableControls.map { cur ->
                                                    if (cur.id == item.id) {
                                                        cur.copy(
                                                            xFraction = (cur.xFraction + dragAmount.x / widthPx).coerceIn(0.06f, 0.94f),
                                                            yFraction = (cur.yFraction + dragAmount.y / heightPx).coerceIn(0.10f, 0.90f)
                                                        )
                                                    } else cur
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = item.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = item.keyBinding,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Cyan400
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Text("Opasitas Overlay", style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = opacity,
                            onValueChange = { opacity = it },
                            valueRange = 0.25f..1.0f
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val newIdx = editableControls.size + 1
                                        val newBtn = VirtualControlItem(
                                            id = "key_$newIdx",
                                            label = "F$newIdx",
                                            type = ControlElementType.KEY_BUTTON,
                                            keyBinding = "ENTER",
                                            xFraction = 0.5f,
                                            yFraction = 0.3f,
                                            scale = 1.0f
                                        )
                                        editableControls = editableControls + newBtn
                                        selectedControlId = newBtn.id
                                    }
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Tombol")
                                }
                                if (profiles.size > 1) {
                                    IconButton(onClick = { onDeleteProfile(activeProfile) }) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Hapus Profil",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = { onSaveProfile(activeProfile, editableControls, opacity) },
                                modifier = Modifier.testTag("save_input_profile_button")
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Simpan Layout")
                            }
                        }
                    }
                }
            }

            val selectedItem = editableControls.firstOrNull { it.id == selectedControlId }
            if (selectedItem != null) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, Amber400.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Edit Elemen: ${selectedItem.label}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Amber400
                                )
                                TextButton(onClick = {
                                    editableControls = editableControls.filterNot { it.id == selectedItem.id }
                                    selectedControlId = null
                                }) {
                                    Text("Hapus Elemen", color = MaterialTheme.colorScheme.error)
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Pemetaan Tombol PC (Key Binding):", style = MaterialTheme.typography.labelLarge)
                            Spacer(modifier = Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                listOf(
                                    "WASD", "MOUSE", "MOUSE_L", "MOUSE_R",
                                    "SPACE", "ENTER", "ESC", "SHIFT", "CTRL", "TAB", "E", "R", "Q", "I"
                                ).forEach { binding ->
                                    FilterChip(
                                        selected = selectedItem.keyBinding == binding,
                                        onClick = {
                                            editableControls = editableControls.map {
                                                if (it.id == selectedItem.id) it.copy(keyBinding = binding) else it
                                            }
                                        },
                                        label = { Text(binding) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Skala Ukuran: ${(selectedItem.scale * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                            Slider(
                                value = selectedItem.scale,
                                onValueChange = { newScale ->
                                    editableControls = editableControls.map {
                                        if (it.id == selectedItem.id) it.copy(scale = newScale) else it
                                    }
                                },
                                valueRange = 0.7f..1.5f
                            )
                        }
                    }
                }
            } else {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Gamepad, contentDescription = null, tint = Emerald400)
                            Text(
                                text = "Ketuk salah satu tombol di kanvas di atas untuk mengubah pemetaan tombol keyboard/mouse Windows atau ukurannya.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(72.dp))
        }
    }
}
