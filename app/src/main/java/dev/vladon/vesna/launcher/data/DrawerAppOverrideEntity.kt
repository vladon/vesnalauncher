package dev.vladon.vesna.launcher.data

import androidx.room.Entity

internal const val DRAWER_LABEL_MAX_CHARS = 1024

@Entity(tableName = "drawer_app_overrides", primaryKeys = ["packageName", "className", "userSerial"])
data class DrawerAppOverrideEntity(
    val packageName: String,
    val className: String,
    val userSerial: Long,
    val customLabel: String?,
    val iconOverride: String?,
)
