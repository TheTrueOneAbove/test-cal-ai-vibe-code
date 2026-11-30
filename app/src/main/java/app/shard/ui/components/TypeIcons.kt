package app.shard.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.ui.graphics.vector.ImageVector
import app.shard.data.ProjectType

val ProjectType.icon: ImageVector
    get() = when (this) {
        ProjectType.Mod -> Icons.Rounded.Extension
        ProjectType.Modpack -> Icons.Rounded.Inventory2
        ProjectType.ResourcePack -> Icons.Rounded.Palette
        ProjectType.Shader -> Icons.Rounded.WbSunny
        ProjectType.DataPack -> Icons.Rounded.DataObject
        ProjectType.Plugin -> Icons.Rounded.Power
    }
