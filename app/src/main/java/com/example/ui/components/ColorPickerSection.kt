package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.storage.ProjectIconProcessor
import com.example.ui.theme.PackageNameTextStyle

object BuilderColorPalette {
    val BACKGROUND_SWATCHES = listOf(
        "#0F4C81",
        "#00796B",
        "#3949AB",
        "#2E7D32",
        "#C27803",
        "#C62828",
        "#455A64",
        "#141C24",
        "#FFFFFF",
        "#EDF2F7"
    )

    val TEXT_SWATCHES = listOf(
        "#FFFFFF",
        "#141C24",
        "#0F4C81",
        "#00796B",
        "#C27803",
        "#C62828"
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPickerSection(
    label: String,
    selectedHex: String,
    swatches: List<String>,
    onColorSelected: (String) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier
) {
    var hexInput by remember(selectedHex) { mutableStateOf(selectedHex.uppercase()) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            swatches.forEach { hex ->
                val isSelected = selectedHex.equals(hex, ignoreCase = true)
                val color = Color(ProjectIconProcessor.parseColorSafe(hex))
                val checkTint = if (color.luminance() > 0.55f) Color.Black else Color.White

                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            shape = CircleShape
                        )
                        .clickable {
                            hexInput = hex.uppercase()
                            onColorSelected(hex.uppercase())
                        }
                        .testTag("${testTagPrefix}_${hex.removePrefix("#").lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = checkTint,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            OutlinedTextField(
                value = hexInput,
                onValueChange = { raw ->
                    val cleaned = buildString {
                        append('#')
                        raw.removePrefix("#").uppercase().filter {
                            it in '0'..'9' || it in 'A'..'F'
                        }.take(6).let { append(it) }
                    }
                    hexInput = cleaned
                    if (cleaned.length == 7) {
                        onColorSelected(cleaned)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_hex_input"),
                textStyle = PackageNameTextStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                label = {
                    Text(
                        text = stringResource(R.string.label_hex_color),
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                leadingIcon = {
                    val previewColor = Color(
                        ProjectIconProcessor.parseColorSafe(
                            if (hexInput.length == 7) hexInput else selectedHex
                        )
                    )
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(previewColor)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    )
                },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                )
            )
        }
    }
}
