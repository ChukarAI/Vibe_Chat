package com.vibelocal.app.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.vibelocal.app.R
import com.vibelocal.app.core.API_PROVIDER_PRESETS
import com.vibelocal.app.core.GridApiProvider
import com.vibelocal.app.core.apiPresetForName
import com.vibelocal.app.ui.theme.VibeSpacing

/** Bundled brand mark for an API preset logo key (vector where
 * the maker set has one, PNG otherwise); null = generic plug. */
private fun apiLogoRes(logoKey: String?): Int? = when (logoKey) {
    "chukarai" -> R.drawable.ic_maker_chukarai
    "openai" -> R.drawable.ic_maker_openai
    "google" -> R.drawable.ic_maker_google
    "mistralai" -> R.drawable.ic_maker_mistralai
    "deepseek" -> R.drawable.ic_maker_deepseek
    "xai" -> R.drawable.ic_maker_xai
    "cohere" -> R.drawable.ic_maker_cohere
    "qwen" -> R.drawable.ic_maker_qwen
    "huggingface" -> R.drawable.ic_maker_huggingface
    "nvidia" -> R.drawable.ic_maker_nvidia
    else -> null
}

@Composable
fun ApiProviderLogo(logoKey: String?, name: String) {
    val res = apiLogoRes(logoKey)
    Box(
        modifier = Modifier.size(38.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (res != null) {
            Image(
                painter = painterResource(res),
                contentDescription = name,
                modifier = Modifier.size(22.dp),
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_keyline_plug_zap),
                contentDescription = name,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * API providers as list items, shared by Settings → API
 * providers and Models → API (user, 2026-12-21: the API option
 * belongs in Models too). Known providers with base URL ready
 * (Vibe Router first, Custom last), tap one to fill the form,
 * add key + model, save. One store everywhere
 * (`gridApiProviders`): a provider added here appears in
 * Settings, Grid, and to the chat model; local devices still
 * run first and every external call needs the user's Allow.
 * [onAdd] returns false when the form is invalid.
 */
fun LazyListScope.apiProvidersItems(
    providers: List<GridApiProvider>,
    onAdd: (
        name: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        capabilitiesCsv: String,
    ) -> Boolean,
    onRemove: (GridApiProvider) -> Unit,
) {
    item {
        SectionCard(
            shape = RoundedCornerShape(24.dp),
            title = stringResource(R.string.settings_page_api),
        ) {
            Text(
                stringResource(R.string.settings_api_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (providers.isNotEmpty()) {
        item {
            SectionCard(
                shape = RoundedCornerShape(24.dp),
                title = stringResource(R.string.settings_api_configured),
            ) {
                providers.forEach { provider ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        ApiProviderLogo(
                            apiPresetForName(provider.name)?.logoKey,
                            provider.name,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                provider.name,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                provider.model + " · " + provider.baseUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { onRemove(provider) }) {
                            Text(stringResource(R.string.grid_api_remove))
                        }
                    }
                }
            }
        }
    }
    // The preset list and the form share one item so the form
    // state survives recomposition of the configured list.
    item {
        var name by remember { mutableStateOf("") }
        var baseUrl by remember { mutableStateOf("") }
        var apiKey by remember { mutableStateOf("") }
        var model by remember { mutableStateOf("") }
        var capabilities by remember { mutableStateOf("llm") }
        var error by remember { mutableStateOf(false) }
        Column(
            verticalArrangement = Arrangement.spacedBy(
                VibeSpacing.sectionGap,
            ),
        ) {
            SectionCard(
                shape = RoundedCornerShape(24.dp),
                title = stringResource(R.string.settings_api_pick),
            ) {
                API_PROVIDER_PRESETS.forEach { preset ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .clickable {
                                name = if (preset.id == "custom") "" else preset.name
                                baseUrl = preset.baseUrl
                                model = preset.defaultModel
                                capabilities = preset.capabilities
                                    .sorted().joinToString(", ")
                                error = false
                            }
                            .padding(vertical = 6.dp),
                    ) {
                        ApiProviderLogo(preset.logoKey, preset.name)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                when (preset.id) {
                                    "custom" -> stringResource(R.string.api_preset_custom)
                                    "ollama" -> stringResource(
                                        R.string.api_preset_local, "Ollama",
                                    )
                                    "lmstudio" -> stringResource(
                                        R.string.api_preset_local, "LM Studio",
                                    )
                                    else -> preset.name
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (preset.baseUrl.isNotEmpty()) {
                                Text(
                                    preset.baseUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            SectionCard(shape = RoundedCornerShape(24.dp), title = null) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text(stringResource(R.string.grid_api_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = baseUrl, onValueChange = { baseUrl = it },
                    label = { Text(stringResource(R.string.grid_api_base_url)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey, onValueChange = { apiKey = it },
                    label = { Text(stringResource(R.string.grid_api_key)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(),
                )
                OutlinedTextField(
                    value = model, onValueChange = { model = it },
                    label = { Text(stringResource(R.string.grid_api_model)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = capabilities, onValueChange = { capabilities = it },
                    label = {
                        Text(stringResource(R.string.grid_api_capabilities))
                    },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                if (error) {
                    Text(
                        stringResource(R.string.grid_api_invalid),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                VibePrimaryButton(
                    onClick = {
                        error = !onAdd(
                            name, baseUrl, apiKey, model, capabilities,
                        )
                        if (!error) {
                            name = ""; baseUrl = ""; apiKey = ""
                            model = ""; capabilities = "llm"
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.grid_api_add)) }
            }
        }
    }
}
