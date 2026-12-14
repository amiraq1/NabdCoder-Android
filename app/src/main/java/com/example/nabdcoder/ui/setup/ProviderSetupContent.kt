package com.example.nabdcoder.ui.setup

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.nabdcoder.R
import com.example.nabdcoder.providers.ConnectionTestOutcome
import com.example.nabdcoder.providers.ProviderConfig
import com.example.nabdcoder.providers.ProviderManager
import com.example.nabdcoder.ui.motion.MotionSection
import com.example.nabdcoder.log.OperationHistory
import com.example.nabdcoder.log.OperationKind
import com.example.nabdcoder.log.SharedPreferencesOperationHistoryStorage

@Composable
fun ProviderSetupContent() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val manager = remember(context) { ProviderManager(context) }
    val history = remember(context) {
        OperationHistory(SharedPreferencesOperationHistoryStorage(context.applicationContext))
    }
    val providers = remember(manager) {
        mutableStateListOf<ProviderConfig>().apply { addAll(manager.providers()) }
    }
    val outcomes = remember { mutableStateMapOf<String, ConnectionTestOutcome>() }
    val testing = remember { mutableStateMapOf<String, Boolean>() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var name by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }

    val intro = stringResource(R.string.provider_setup_intro)
    val saveError = stringResource(R.string.provider_save_error)
    val testInProgress = stringResource(R.string.provider_testing)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(intro, style = MaterialTheme.typography.bodyLarge)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.provider_add_title), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; formError = null },
                    label = { Text(stringResource(R.string.provider_name_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; formError = null },
                    label = { Text(stringResource(R.string.provider_base_url_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it; formError = null },
                    label = { Text(stringResource(R.string.provider_api_key_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Text(
                    stringResource(R.string.provider_key_storage_note),
                    style = MaterialTheme.typography.bodySmall,
                )
                MotionSection(visible = formError != null) {
                    formError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
                Button(
                    onClick = {
                        try {
                            val saved = manager.addProvider(name, baseUrl, apiKey)
                            history.record(OperationKind.PROVIDER_ADDED)
                            providers.add(saved)
                            name = ""
                            baseUrl = ""
                            apiKey = ""
                            formError = null
                        } catch (_: IllegalArgumentException) {
                            formError = resources.getString(R.string.provider_invalid_fields)
                        } catch (_: Exception) {
                            formError = saveError
                        }
                    },
                    enabled = name.isNotBlank() && baseUrl.isNotBlank() && apiKey.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.provider_save_button))
                }
            }
        }

        MotionSection(visible = providers.isEmpty()) {
            Text(stringResource(R.string.provider_empty_list))
        }
        if (providers.isNotEmpty()) {
            Text(stringResource(R.string.provider_list_title), style = MaterialTheme.typography.titleMedium)
            providers.forEachIndexed { index, provider ->
                key(provider.id) {
                    MotionSection(visible = true, delayMillis = index.coerceAtMost(4) * 28) {
                        ProviderCard(
                            provider = provider,
                            outcome = outcomes[provider.id],
                            isTesting = testing[provider.id] == true,
                            onTest = {
                                if (testing[provider.id] != true) {
                                    testing[provider.id] = true
                                    outcomes.remove(provider.id)
                                    Thread {
                                        val outcome = manager.testConnection(provider.id)
                                        history.record(
                                            if (outcome is ConnectionTestOutcome.Success) OperationKind.PROVIDER_CONNECTION_SUCCEEDED
                                            else OperationKind.PROVIDER_CONNECTION_FAILED,
                                        )
                                        mainHandler.post {
                                            testing.remove(provider.id)
                                            outcomes[provider.id] = outcome
                                        }
                                    }.apply { isDaemon = true }.start()
                                }
                            },
                            onSelectModel = { model ->
                                try {
                                    val updated = manager.saveSelectedModel(provider.id, model)
                                    val providerIndex = providers.indexOfFirst { it.id == provider.id }
                                    if (providerIndex >= 0) providers[providerIndex] = updated
                                } catch (_: Exception) {
                                    outcomes[provider.id] = ConnectionTestOutcome.Failure(
                                        ConnectionTestOutcome.Reason.INVALID_CONFIGURATION,
                                    )
                                }
                            },
                            onRemove = {
                                try {
                                    manager.removeProvider(provider.id)
                                    history.record(OperationKind.PROVIDER_REMOVED)
                                    providers.removeAll { it.id == provider.id }
                                    outcomes.remove(provider.id)
                                    testing.remove(provider.id)
                                } catch (_: Exception) {
                                    outcomes[provider.id] = ConnectionTestOutcome.Failure(
                                        ConnectionTestOutcome.Reason.INVALID_CONFIGURATION,
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderCard(
    provider: ProviderConfig,
    outcome: ConnectionTestOutcome?,
    isTesting: Boolean,
    onTest: () -> Unit,
    onSelectModel: (String) -> Unit,
    onRemove: () -> Unit,
) {
    var modelMenuExpanded by remember(provider.id) { mutableStateOf(false) }
    var confirmRemove by remember(provider.id) { mutableStateOf(false) }
    val noModel = stringResource(R.string.provider_no_model_selected)
    val selectedModel = provider.selectedModel ?: noModel

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(provider.name, style = MaterialTheme.typography.titleMedium)
            Text(provider.baseUrl, style = MaterialTheme.typography.bodySmall)
            Text(
                stringResource(R.string.provider_current_model, selectedModel),
                style = MaterialTheme.typography.bodyMedium,
            )

            if (outcome is ConnectionTestOutcome.Success && outcome.models.isNotEmpty()) {
                Box {
                    OutlinedButton(onClick = { modelMenuExpanded = true }) {
                        Text(provider.selectedModel ?: stringResource(R.string.provider_choose_model))
                    }
                    DropdownMenu(
                        expanded = modelMenuExpanded,
                        onDismissRequest = { modelMenuExpanded = false },
                    ) {
                        outcome.models.forEach { model ->
                            DropdownMenuItem(
                                text = { Text(model) },
                                onClick = {
                                    onSelectModel(model)
                                    modelMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            }

            MotionSection(visible = outcome != null) {
                when (outcome) {
                    is ConnectionTestOutcome.Success -> Text(
                        text = if (outcome.models.isEmpty()) {
                            stringResource(R.string.provider_connection_no_models)
                        } else {
                            stringResource(R.string.provider_connection_success, outcome.models.size)
                        },
                        color = MaterialTheme.colorScheme.primary,
                    )
                    is ConnectionTestOutcome.Failure -> Text(
                        text = connectionFailureMessage(outcome),
                        color = MaterialTheme.colorScheme.error,
                    )
                    null -> Unit
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onTest, enabled = !isTesting) {
                    Text(if (isTesting) stringResource(R.string.provider_testing) else stringResource(R.string.provider_test_button))
                }
                TextButton(onClick = { confirmRemove = true }) {
                    Text(stringResource(R.string.provider_remove_button))
                }
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.provider_remove_title)) },
            text = { Text(stringResource(R.string.provider_remove_confirmation, provider.name)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    onRemove()
                }) {
                    Text(stringResource(R.string.provider_remove_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun connectionFailureMessage(outcome: ConnectionTestOutcome.Failure): String = when (outcome.reason) {
    ConnectionTestOutcome.Reason.INVALID_CONFIGURATION -> stringResource(R.string.provider_error_configuration)
    ConnectionTestOutcome.Reason.INVALID_URL -> stringResource(R.string.provider_error_url)
    ConnectionTestOutcome.Reason.KEY_UNAVAILABLE -> stringResource(R.string.provider_error_key)
    ConnectionTestOutcome.Reason.SECRET_LOCKED -> stringResource(R.string.biometric_unlock_required)
    ConnectionTestOutcome.Reason.HTTP_STATUS -> stringResource(
        R.string.provider_error_http,
        outcome.httpStatus ?: 0,
    )
    ConnectionTestOutcome.Reason.INVALID_RESPONSE -> stringResource(R.string.provider_error_response)
    ConnectionTestOutcome.Reason.NETWORK -> stringResource(R.string.provider_error_network)
}
