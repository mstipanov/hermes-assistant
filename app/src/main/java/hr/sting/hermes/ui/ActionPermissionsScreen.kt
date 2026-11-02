package hr.sting.hermes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import hr.sting.hermes.R
import hr.sting.hermes.data.HermesUiState
import hr.sting.hermes.device.ActionPolicy
import hr.sting.hermes.device.DeviceActionCatalog
import hr.sting.hermes.device.RuntimePermissionInfo
import hr.sting.hermes.device.SpecialAccessInfo
import hr.sting.hermes.device.SystemPermissions

/**
 * The Allow / Confirm / Deny matrix for every device action Hermes can request,
 * plus the Android grants those actions need.
 *
 * The "System permissions" section above the matrix is the one place to fix everything
 * before an action fails: one row per runtime permission and per special access, with its
 * live state, the actions that use it, and a button that asks for it or opens its own
 * system page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionPermissionsScreen(
    state: HermesUiState,
    onBack: () -> Unit,
    onPolicy: (String, String) -> Unit,
    onRequestPermission: (List<String>) -> Unit,
) {
    BackHandler(onBack = onBack)
    val settings = state.settings
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var refresh by remember { mutableStateOf(0) }

    // A grant happens on a system page or in a system dialog, never on this screen: the
    // rows must be re-read when the activity comes back, not only on first composition.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.action_permissions_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        ) {
            item { SectionText(stringResource(R.string.action_permissions_matrix_desc)) }

            item {
                Text(
                    stringResource(R.string.access_section),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 14.dp),
                )
                SectionText(stringResource(R.string.access_section_desc))
            }

            item { SubSectionText(stringResource(R.string.access_runtime_section)) }
            items(SystemPermissions.runtimeEntries(), key = { it.permissions.joinToString() }) { info ->
                RuntimePermissionRow(
                    info = info,
                    granted = SystemPermissions.isGranted(context, info),
                    // Read so a resume re-evaluates every row instead of trusting the first read.
                    tick = refresh,
                    onGrant = { onRequestPermission(info.permissions) },
                )
            }

            item { SubSectionText(stringResource(R.string.access_special_section)) }
            items(SystemPermissions.special, key = { it.access.name }) { info ->
                SpecialAccessRow(
                    info = info,
                    granted = SystemPermissions.isGranted(context, info.access),
                    onOpen = { SystemPermissions.open(context, info.access) },
                )
            }

            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                Text(
                    stringResource(R.string.action_policy_section),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }

            items(DeviceActionCatalog.all, key = { it.id }) { spec ->
                val policy = DeviceActionCatalog.policy(settings, spec.id)
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    Text(
                        stringResource(spec.labelRes),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        stringResource(spec.descriptionRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 6.dp),
                    ) {
                        PolicyChip(
                            label = stringResource(R.string.policy_allow),
                            selected = policy == ActionPolicy.ALLOW,
                            onClick = { onPolicy(spec.id, ActionPolicy.ALLOW.wire) },
                        )
                        PolicyChip(
                            label = stringResource(R.string.policy_confirm),
                            selected = policy == ActionPolicy.CONFIRM,
                            onClick = { onPolicy(spec.id, ActionPolicy.CONFIRM.wire) },
                        )
                        PolicyChip(
                            label = stringResource(R.string.policy_deny),
                            selected = policy == ActionPolicy.DENY,
                            onClick = { onPolicy(spec.id, ActionPolicy.DENY.wire) },
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            }

            item {
                Text(
                    stringResource(R.string.action_permissions_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp, bottom = 20.dp),
                )
            }
        }
    }
}

@Composable
private fun SectionText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SubSectionText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun RuntimePermissionRow(
    info: RuntimePermissionInfo,
    granted: Boolean,
    tick: Int,
    onGrant: () -> Unit,
) {
    // tick is read here so a resume re-reads the grant even when this row's own inputs match.
    @Suppress("UNUSED_EXPRESSION")
    tick
    PermissionRow(
        title = stringResource(info.labelRes),
        purpose = stringResource(info.purposeRes),
        actionLabels = info.actions.mapNotNull { DeviceActionCatalog.find(it)?.labelRes }
            .map { stringResource(it) },
        granted = granted,
        buttonLabel = stringResource(R.string.access_grant),
        onClick = onGrant,
    )
}

@Composable
private fun SpecialAccessRow(
    info: SpecialAccessInfo,
    granted: Boolean,
    onOpen: () -> Unit,
) {
    PermissionRow(
        title = stringResource(info.labelRes),
        purpose = stringResource(info.purposeRes),
        actionLabels = info.actions.mapNotNull { DeviceActionCatalog.find(it)?.labelRes }
            .map { stringResource(it) },
        granted = granted,
        buttonLabel = stringResource(R.string.access_open_settings),
        onClick = onOpen,
    )
}

@Composable
private fun PermissionRow(
    title: String,
    purpose: String,
    actionLabels: List<String>,
    granted: Boolean,
    buttonLabel: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !granted, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                purpose,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (actionLabels.isNotEmpty()) {
                Text(
                    stringResource(R.string.access_used_by, actionLabels.joinToString(", ")),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                stringResource(
                    if (granted) R.string.access_granted else R.string.access_not_granted,
                ),
                style = MaterialTheme.typography.labelMedium,
                color = if (granted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (granted) {
            Icon(
                Icons.Filled.Check,
                contentDescription = stringResource(R.string.access_granted),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp),
            )
        } else {
            Button(
                onClick = onClick,
                modifier = Modifier.padding(start = 8.dp),
            ) {
                Text(buttonLabel)
            }
        }
    }
}

@Composable
private fun PolicyChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
            selectedLabelColor = MaterialTheme.colorScheme.primary,
        ),
    )
}
