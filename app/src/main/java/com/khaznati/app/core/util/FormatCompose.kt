package com.khaznati.app.core.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.khaznati.app.R

/**
 * Configuration-aware byte formatting for Compose screens (uses stringResource,
 * so locale/RTL changes are applied correctly — satisfies lint's
 * LocalContextGetResourceValueCall check).
 */
@Composable
fun formatBytes(size: Long): String = when {
    size < 1024 -> stringResource(R.string.size_bytes, size.toFloat())
    size < 1024 * 1024 -> stringResource(R.string.size_kb, size / 1024f)
    size < 1024L * 1024 * 1024 -> stringResource(R.string.size_mb, size / (1024f * 1024f))
    else -> stringResource(R.string.size_gb, size / (1024f * 1024f * 1024f))
}
