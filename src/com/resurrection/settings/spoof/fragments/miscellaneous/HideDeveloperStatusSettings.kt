/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.resurrection.settings.spoof.fragments.miscellaneous

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.internal.logging.nano.MetricsProto
import com.android.settings.R
import com.android.settings.SettingsPreferenceFragment
import com.android.settingslib.spa.framework.theme.SettingsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HideDeveloperStatusSettings : SettingsPreferenceFragment() {

    companion object {
        const val APPS_KEY = "hide_developer_status"

        fun loadApps(context: Context): Set<String> =
            Settings.Secure.getString(context.contentResolver, APPS_KEY)
                .orEmpty()
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()

        fun saveApps(context: Context, apps: Collection<String>) {
            Settings.Secure.putString(
                context.contentResolver,
                APPS_KEY,
                apps.sorted().joinToString("\n"),
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requireActivity().title = getString(R.string.hide_developer_status_title)
    }

    override fun getMetricsCategory() = MetricsProto.MetricsEvent.VIEW_UNKNOWN

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {}

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            SettingsTheme {
                HideDeveloperStatusContent(context = requireContext())
            }
        }
    }
}

@Composable
private fun HideDeveloperStatusContent(context: Context) {
    val scope = rememberCoroutineScope()
    val activityManager = remember { context.getSystemService(ActivityManager::class.java) }

    var searchQuery by remember { mutableStateOf("") }
    var showSystemApps by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    val allApps = remember { mutableStateListOf<AppListEntry>() }

    fun save() {
        HideDeveloperStatusSettings.saveApps(
            context,
            allApps.filter { it.isSelected }.map { it.packageName },
        )
    }

    fun setSelected(packages: Set<String>, selected: Boolean) {
        val changed = mutableSetOf<String>()
        allApps.indices.forEach { i ->
            val app = allApps[i]
            if (app.packageName in packages && app.isSelected != selected) {
                allApps[i] = app.copy(isSelected = selected)
                changed += app.packageName
            }
        }
        if (changed.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            save()
            killPackages(activityManager, changed)
        }
    }

    LaunchedEffect(showSystemApps) {
        isLoading = true
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val selected = HideDeveloperStatusSettings.loadApps(context)
            val installed = filterInstalledApps(
                pm = pm,
                showSystem = showSystemApps,
                targeted = selected,
                extraFilter = { it.packageName != context.packageName },
            )
            val installedPackages = installed.map { it.packageName }.toSet()
            if (!installedPackages.containsAll(selected)) {
                HideDeveloperStatusSettings.saveApps(context, selected.intersect(installedPackages))
            }
            val entries = installed
                .sortedWith(targetedFirstComparator(pm, selected))
                .map { app ->
                    AppListEntry(
                        packageName = app.packageName,
                        label = pm.getApplicationLabel(app).toString(),
                        icon = runCatching { pm.getApplicationIcon(app) }.getOrNull(),
                        isSystem = app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                        isSelected = app.packageName in selected,
                    )
                }
            withContext(Dispatchers.Main) {
                allApps.clear()
                allApps.addAll(entries)
                isLoading = false
            }
        }
    }

    val filteredApps = remember(searchQuery, allApps.toList()) {
        val query = searchQuery.lowercase()
        allApps.filter {
            query.isEmpty() ||
                it.label.lowercase().contains(query) ||
                it.packageName.lowercase().contains(query)
        }
    }
    val activeCount = allApps.count { it.isSelected }

    Scaffold(containerColor = Color.Transparent) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            SpoofingHeaderCard(
                title = stringResource(R.string.hide_developer_status_title),
                subtitle = if (activeCount == 0)
                    stringResource(R.string.hide_developer_status_none)
                else
                    pluralStringResource(
                        R.plurals.hide_developer_status_count, activeCount, activeCount),
            ) {
                Icon(
                    Icons.Default.DeveloperMode,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(26.dp),
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            AppPickerSearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
            )

            Spacer(modifier = Modifier.height(8.dp))

            FilterChip(
                selected = showSystemApps,
                onClick = { showSystemApps = !showSystemApps },
                label = { Text(stringResource(R.string.show_system_apps)) },
                leadingIcon = if (showSystemApps) {
                    {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                } else null,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = {
                        setSelected(filteredApps.map { it.packageName }.toSet(), true)
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        stringResource(R.string.action_select_all),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                OutlinedButton(
                    onClick = {
                        setSelected(allApps.map { it.packageName }.toSet(), false)
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        stringResource(R.string.hide_developer_status_clear),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            AppListAnimatedContent(
                isLoading = isLoading,
                isEmpty = filteredApps.isEmpty(),
                hasSearchQuery = searchQuery.isNotEmpty(),
                modifier = Modifier.weight(1f),
                emptyContent = {
                    SpoofingEmptyState(
                        icon = Icons.Default.DeveloperMode,
                        title = stringResource(R.string.hide_developer_status_none),
                        description = stringResource(R.string.hide_developer_status_empty),
                        modifier = Modifier.fillMaxSize(),
                    )
                },
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        AppPickerItem(
                            packageName = app.packageName,
                            label = app.label,
                            icon = app.icon,
                            isSystem = app.isSystem,
                            checked = app.isSelected,
                            onToggle = { setSelected(setOf(app.packageName), it) },
                        )
                    }
                    item { Spacer(modifier = Modifier.height(80.dp)) }
                }
            }
        }
    }
}
