package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.storage.ProjectIconProcessor
import java.io.File

@Composable
fun ProjectIconAvatar(
    projectName: String,
    iconType: ProjectIconType,
    iconKey: ProjectIconKey,
    adaptiveBgHex: String,
    iconFile: File?,
    iconVersion: Int,
    size: Dp = 56.dp,
    shape: Shape = MaterialTheme.shapes.medium,
    modifier: Modifier = Modifier
) {
    val showCustomFile = iconType == ProjectIconType.CUSTOM && iconFile != null && iconFile.exists()
    val contentDesc = stringResource(R.string.cd_project_icon, projectName)

    if (showCustomFile) {
        val context = LocalContext.current
        Surface(
            modifier = modifier.size(size),
            shape = shape,
            color = Color(ProjectIconProcessor.parseColorSafe(adaptiveBgHex)),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(iconFile)
                    .memoryCacheKey("${iconFile.absolutePath}_v$iconVersion")
                    .diskCacheKey("${iconFile.absolutePath}_v$iconVersion")
                    .crossfade(true)
                    .build(),
                contentDescription = contentDesc,
                modifier = Modifier
                    .size(size)
                    .clip(shape),
                contentScale = ContentScale.Crop
            )
        }
    } else {
        val visual = iconKey.toVisual()
        val bgColor = if (adaptiveBgHex.isNotBlank() && iconType == ProjectIconType.PRESET) {
            Color(ProjectIconProcessor.parseColorSafe(adaptiveBgHex))
        } else {
            visual.tintBackground
        }
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(bgColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = visual.icon,
                contentDescription = contentDesc,
                tint = Color.White,
                modifier = Modifier.size(size * 0.5f)
            )
        }
    }
}
