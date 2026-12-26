/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package chromahub.rhythm.app.shared.presentation.screens.settings



import chromahub.rhythm.app.infrastructure.network.ProjectRepository
import chromahub.rhythm.app.ui.LocalMiniPlayerPadding
import androidx.compose.foundation.layout.PaddingValues
import chromahub.rhythm.app.shared.presentation.components.icons.RhythmIcons
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.shared.presentation.components.icons.Icon

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import chromahub.rhythm.app.core.device.DeviceCapabilitiesProvider
import chromahub.rhythm.app.core.device.HiFiCapabilityChecker
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import chromahub.rhythm.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import chromahub.rhythm.app.BuildConfig
import chromahub.rhythm.app.util.HapticUtils
import chromahub.rhythm.app.util.HapticType
import chromahub.rhythm.app.shared.presentation.components.common.CollapsibleHeaderScreen
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.LicensesBottomSheet
import chromahub.rhythm.app.ui.utils.LazyListStateSaver
import chromahub.rhythm.app.shared.presentation.viewmodel.AppUpdaterViewModel
import chromahub.rhythm.app.shared.presentation.viewmodel.rememberAppUpdaterViewModel
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import chromahub.rhythm.app.shared.presentation.components.Material3SettingsGroup

import chromahub.rhythm.app.shared.data.model.AppSettings
import androidx.core.net.toUri



@Composable
fun AboutScreen(
    onBackClick: () -> Unit,
    onNavigateToUpdates: (() -> Unit)? = null,
    onNavigateTo: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val appUpdaterViewModel: AppUpdaterViewModel = rememberAppUpdaterViewModel()
    val appSettings = remember { AppSettings.getInstance(context) }
    var showLicensesSheet by remember { mutableStateOf(false) }

    val openUrl: (String) -> Unit = { url ->
        val intent = Intent(Intent.ACTION_VIEW, (url).toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    val copyToClipboard: (String, String) -> Unit = { label, text ->
        HapticUtils.performHapticFeedback(context, haptics, HapticType.LIGHT)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, context.getString(R.string.about_copied_format, label), Toast.LENGTH_SHORT).show()
    }

    CollapsibleHeaderScreen(
        title = context.getString(R.string.settings_about_title),
        showBackButton = true,
        onBackClick = onBackClick
    ) { modifier ->
        val lazyListState = rememberSaveable(
            saver = LazyListStateSaver
        ) {
            androidx.compose.foundation.lazy.LazyListState()
        }

        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp + LocalMiniPlayerPadding.current.calculateBottomPadding()),
            state = lazyListState,
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(modifier = Modifier.height(8.dp)) }

            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Image(
                                painter = painterResource(id = chromahub.rhythm.app.R.drawable.rhythm_splash_logo),
                                contentDescription = context.getString(R.string.updates_rhythm_logo_cd),
                                modifier = Modifier.size(82.dp)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = context.getString(R.string.app_name),
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }

                        Text(
                            text = context.getString(R.string.settings_about_music_player),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Text(
                            text = stringResource(R.string.onboarding_welcome_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            item {
                val appInfo = context.applicationInfo
                val buildType = when {
                    BuildConfig.DEBUG -> "Debug"
                    BuildConfig.IS_NIGHTLY -> "Nightly"
                    BuildConfig.VERSION_NAME.contains("Beta", ignoreCase = true) -> "Beta"
                    else -> "Stable"
                }
                val buildVariant = if (BuildConfig.FLAVOR.isNotBlank()) {
                    "$buildType (${BuildConfig.FLAVOR})"
                } else {
                    buildType
                }
                val detectedAbis = Build.SUPPORTED_ABIS
                    .take(2)
                    .joinToString(separator = ", ")
                    .ifBlank { context.getString(R.string.settings_about_architecture_value) }

                val isFloatCapable = remember { HiFiCapabilityChecker.isSupported() }
                val detailCards = listOf(
                    ProjectDetailCardData(
                        icon = RhythmIcons.Info,
                        label = context.getString(R.string.settings_about_version_label),
                        value = BuildConfig.VERSION_NAME
                    ),
                    ProjectDetailCardData(
                        icon = MaterialSymbolIcon("build"),
                        label = context.getString(R.string.settings_about_build),
                        value = "${BuildConfig.VERSION_CODE} • $buildVariant"
                    ),
                    ProjectDetailCardData(
                        icon = MaterialSymbolIcon("developer_mode"),
                        label = context.getString(R.string.settings_about_target_sdk),
                        value = appInfo.targetSdkVersion.toString()
                    ),
                    ProjectDetailCardData(
                        icon = MaterialSymbolIcon("memory"),
                        label = context.getString(R.string.settings_about_architecture),
                        value = detectedAbis
                    ),
                    ProjectDetailCardData(
                        icon = MaterialSymbolIcon("perm_device_information", filled = true),
                        label = stringResource(R.string.settings_category_native_capabilities_title),
                        value = "${Build.BRAND} • Hardware Audio",
                        onClick = { onNavigateTo?.invoke(SettingsRoutes.NATIVE_CAPABILITIES) }
                    ),
                    ProjectDetailCardData(
                        icon = MaterialSymbolIcon("graphic_eq", filled = true),
                        label = stringResource(R.string.settings_category_external_capabilities_title),
                        value = "Software Engine • Codecs",
                        onClick = { onNavigateTo?.invoke(SettingsRoutes.EXTERNAL_CAPABILITIES) }
                    )
                )

                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    detailCards.chunked(2).forEachIndexed { rowIndex, rowCards ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max)
                        ) {
                            rowCards.forEachIndexed { colIndex, card ->
                                ProjectDetailCard(
                                    icon = card.icon,
                                    label = card.label,
                                    value = card.value,
                                    shape = getDetailCardShape(rowIndex * 2 + colIndex, detailCards.size),
                                    onClick = card.onClick ?: { copyToClipboard(card.label, card.value) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        }
                    }

                    ProjectDetailCard(
                        icon = MaterialSymbolIcon("content_copy"),
                        label = context.getString(R.string.about_copy_system_info),
                        value = context.getString(R.string.about_copy_system_info_desc),
                        shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
                        onClick = {
                            val allInfo = buildString {
                                appendLine("=== ZeroMix System Information ===")
                                appendLine("App: ZeroMix")
                                appendLine("Version: ${BuildConfig.VERSION_NAME}")
                                appendLine("Build: ${BuildConfig.VERSION_CODE} ($buildVariant)")
                                appendLine("Target SDK: ${appInfo.targetSdkVersion}")
                                appendLine("Device OS: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                                appendLine("Brand/Manufacturer: ${Build.BRAND} / ${Build.MANUFACTURER}")
                                appendLine("Model (Product): ${Build.MODEL} (${Build.PRODUCT})")
                                appendLine("Board/Hardware: ${Build.BOARD} / ${Build.HARDWARE}")
                                appendLine("Architecture (ABIs): ${Build.SUPPORTED_ABIS.joinToString(", ")}")
                                appendLine()
                                append(DeviceCapabilitiesProvider.generateDiagnosticReport(context))
                            }
                            copyToClipboard(context.getString(R.string.about_copy_system_info), allInfo)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item {
                val actionItems = listOf(
                    toMaterial3SettingsItem(
                        context = context,
                        hapticFeedback = haptics,
                        item = SettingItem(
                            icon = RhythmIcons.Download,
                            title = context.getString(R.string.settings_about_check_updates),
                            description = context.getString(R.string.updates_check_again),
                            onClick = {
                                appUpdaterViewModel.checkForUpdates(force = true)
                                onNavigateToUpdates?.invoke()
                            }
                        )
                    ),
                    toMaterial3SettingsItem(
                        context = context,
                        hapticFeedback = haptics,
                        item = SettingItem(
                            icon = RhythmIcons.BugReport,
                            title = context.getString(R.string.settings_about_report_bug),
                            description = ProjectRepository.URL.removePrefix("https://"),
                            onClick = { openUrl(ProjectRepository.URL) }
                        )
                    ),
                    toMaterial3SettingsItem(
                        context = context,
                        hapticFeedback = haptics,
                        item = SettingItem(
                            icon = RhythmIcons.Settings,
                            title = context.getString(R.string.settings_about_open_source_libs),
                            description = context.getString(R.string.settings_about_view_dependencies),
                            onClick = { showLicensesSheet = true }
                        )
                    ),
                    toMaterial3SettingsItem(
                        context = context,
                        hapticFeedback = haptics,
                        item = SettingItem(
                            icon = RhythmIcons.Code,
                            title = stringResource(R.string.zm_about_based_on, ProjectRepository.ORIGINAL_NAME),
                            description = stringResource(R.string.zm_about_original_credit),
                            onClick = { openUrl(ProjectRepository.ORIGINAL_URL) }
                        )
                    ),
                    toMaterial3SettingsItem(
                        context = context,
                        hapticFeedback = haptics,
                        item = SettingItem(
                            icon = MaterialSymbolIcon("restart_alt", filled = true),
                            title = stringResource(R.string.about_replay_tour),
                            description = stringResource(R.string.about_replay_tour_desc),
                            onClick = {
                                appSettings.resetOnboardingTourState()
                                appSettings.setOnboardingCompleted(false)
                            }
                        )
                    )
                )

                Material3SettingsGroup(
                    title = context.getString(R.string.settings_about_actions),
                    items = actionItems,
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }

        if (showLicensesSheet) {
            LicensesBottomSheet(
                onDismiss = { showLicensesSheet = false }
            )
        }
    }
}


@Composable
fun FeatureItem(
    icon: ImageVector,
    title: String,
    description: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = CircleShape,
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier
                    .padding(8.dp)
                    .size(20.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}



@Composable
fun DetailRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1.5f),
            textAlign = TextAlign.End
        )
    }
}



@Composable
fun TechStackItem(
    technology: String,
    description: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.padding(top = 2.dp)
        ) {
            Text(
                text = "•",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = technology,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}



@Composable
fun CreditItem(
    name: String,
    role: String,
    description: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = role,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

private data class ProjectDetailCardData(
    val icon: Any,
    val label: String,
    val value: String,
    val onClick: (() -> Unit)? = null
)

private fun getDetailCardShape(index: Int, totalItems: Int): RoundedCornerShape {
    if (totalItems <= 1) {
        return RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
    }
    if (totalItems == 2) {
        return if (index == 0) {
            RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
        } else {
            RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
        }
    }
    return when (index) {
        0 -> RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
        1 -> RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
        else -> RoundedCornerShape(6.dp)
    }
}

@Composable
private fun ProjectDetailCard(
    icon: Any,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(20.dp)
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    Card(
        modifier = modifier,
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clickable {
                    HapticUtils.performHapticFeedback(context, haptics, HapticType.LIGHT)
                    onClick()
                }
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon is ImageVector) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = icon as MaterialSymbolIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
