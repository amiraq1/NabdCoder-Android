package com.example.nabdcoder.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.nabdcoder.R
import com.example.nabdcoder.limits.UsageLimits
import com.example.nabdcoder.log.OperationHistory
import com.example.nabdcoder.log.OperationKind
import com.example.nabdcoder.log.OperationRecord
import com.example.nabdcoder.log.SharedPreferencesOperationHistoryStorage
import com.example.nabdcoder.ui.motion.MotionSection
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsContent(
    onEnableBiometric: (onResult: (String?) -> Unit) -> Unit,
    onDisableBiometric: (onResult: (String?) -> Unit) -> Unit,
    onDeleteAllData: () -> Boolean,
) {
    val context = LocalContext.current
    val history = remember(context) {
        OperationHistory(SharedPreferencesOperationHistoryStorage(context.applicationContext))
    }
    var records by remember(history) { mutableStateOf(history.records()) }
    var biometricEnabled by remember(context) {
        mutableStateOf(com.example.nabdcoder.secrets.BiometricLockPreferences.isEnabled(context))
    }
    var biometricError by remember { mutableStateOf<String?>(null) }
    var dataError by remember { mutableStateOf(false) }
    var showClearHistory by remember { mutableStateOf(false) }
    var showDeleteAll by remember { mutableStateOf(false) }

    LaunchedEffect(history) { records = history.records() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.settings_intro), style = MaterialTheme.typography.bodyLarge)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.settings_biometric_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.settings_biometric_explanation), style = MaterialTheme.typography.bodyMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(if (biometricEnabled) R.string.settings_biometric_on else R.string.settings_biometric_off),
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Switch(
                        checked = biometricEnabled,
                        onCheckedChange = { enabled ->
                            biometricError = null
                            if (enabled) {
                                onEnableBiometric { error ->
                                    if (error == null) biometricEnabled = true else biometricError = error
                                }
                            } else {
                                onDisableBiometric { error ->
                                    if (error == null) biometricEnabled = false else biometricError = error
                                }
                            }
                        },
                    )
                }
                MotionSection(visible = biometricError != null) {
                    biometricError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.settings_limits_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.settings_limit_task, UsageLimits.MAX_TASK_CHARS))
                Text(stringResource(R.string.settings_limit_rounds, UsageLimits.MAX_MODEL_ROUNDS_PER_TURN))
                Text(stringResource(R.string.settings_limit_tools, UsageLimits.MAX_TOOL_CALLS_PER_TURN))
                Text(stringResource(R.string.settings_limit_context, UsageLimits.MAX_USER_TURNS_IN_CONTEXT))
                Text(stringResource(R.string.settings_limit_file, UsageLimits.MAX_FILE_CHARS_SENT_TO_MODEL))
                Text(stringResource(R.string.settings_limit_proposed_file, UsageLimits.MAX_PROPOSED_FILE_CHARS))
                Text(stringResource(R.string.settings_limit_proposals, UsageLimits.MAX_FILES_PER_PUBLISH))
                Text(stringResource(R.string.settings_limits_note), style = MaterialTheme.typography.bodySmall)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.settings_history_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.settings_history_privacy), style = MaterialTheme.typography.bodySmall)
                MotionSection(visible = records.isEmpty()) {
                    Text(stringResource(R.string.settings_history_empty))
                }
                if (records.isNotEmpty()) {
                    records.forEach { record ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(operationTitle(record.kind)))
                            Text(
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                    .format(Date(record.timestampMillis)),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                TextButton(
                    onClick = { showClearHistory = true },
                    enabled = records.isNotEmpty(),
                ) {
                    Text(stringResource(R.string.settings_clear_history))
                }
            }
        }

        MotionSection(visible = dataError) {
            Text(stringResource(R.string.settings_delete_error), color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick = { showDeleteAll = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.settings_delete_all_button))
        }
    }

    if (showClearHistory) {
        AlertDialog(
            onDismissRequest = { showClearHistory = false },
            title = { Text(stringResource(R.string.settings_clear_history_title)) },
            text = { Text(stringResource(R.string.settings_clear_history_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearHistory = false
                    try {
                        history.clear()
                        records = emptyList()
                    } catch (_: Exception) {
                        dataError = true
                    }
                }) { Text(stringResource(R.string.settings_clear_history_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistory = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showDeleteAll) {
        AlertDialog(
            onDismissRequest = { showDeleteAll = false },
            title = { Text(stringResource(R.string.settings_delete_all_title)) },
            text = { Text(stringResource(R.string.settings_delete_all_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteAll = false
                    dataError = !onDeleteAllData()
                    if (!dataError) records = emptyList()
                }) { Text(stringResource(R.string.settings_delete_all_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAll = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

private fun operationTitle(kind: OperationKind): Int = when (kind) {
    OperationKind.SESSION_STARTED -> R.string.history_session_started
    OperationKind.SESSION_COMPLETED -> R.string.history_session_completed
    OperationKind.SESSION_CANCELLED -> R.string.history_session_cancelled
    OperationKind.SESSION_FAILED -> R.string.history_session_failed
    OperationKind.TOOL_FAILED -> R.string.history_tool_failed
    OperationKind.EDIT_PROPOSED -> R.string.history_edit_proposed
    OperationKind.PROVIDER_ADDED -> R.string.history_provider_added
    OperationKind.PROVIDER_REMOVED -> R.string.history_provider_removed
    OperationKind.PROVIDER_CONNECTION_SUCCEEDED -> R.string.history_provider_test_ok
    OperationKind.PROVIDER_CONNECTION_FAILED -> R.string.history_provider_test_failed
    OperationKind.GITHUB_TOKEN_SAVED -> R.string.history_github_saved
    OperationKind.GITHUB_TOKEN_REMOVED -> R.string.history_github_removed
    OperationKind.PUBLISH_SUCCEEDED -> R.string.history_publish_succeeded
    OperationKind.PUBLISH_FAILED -> R.string.history_publish_failed
}
