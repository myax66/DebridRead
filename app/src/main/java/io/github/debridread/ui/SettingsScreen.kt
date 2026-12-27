package io.github.debridread.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.debridread.BuildConfig
import io.github.debridread.R
import io.github.debridread.data.AppPreferences
import io.github.debridread.domain.AppAccent
import io.github.debridread.domain.AppThemeMode
import io.github.debridread.network.TorznabIndexerConfig
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    model: SettingsViewModel,
    prefs: AppPreferences,
    onAccentChange: (AppAccent) -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit = {},
) {
    val config by model.config.collectAsStateWithLifecycle()
    val status by model.status.collectAsStateWithLifecycle()

    var apiKeyDraft by remember(config.allDebridApiKey) { mutableStateOf(config.allDebridApiKey) }

    var c411Enabled by remember(config.c411ApiKey) { mutableStateOf(config.c411ApiKey.isNotBlank()) }
    var c411Key by remember(config.c411ApiKey) { mutableStateOf(config.c411ApiKey) }
    var c411Url by remember(config.c411Url) { mutableStateOf(config.c411Url) }
    var c411Category by remember(config.c411Category) { mutableStateOf(config.c411Category) }

    var yggEnabled by remember(config.yggrebornPasskey) { mutableStateOf(config.yggrebornPasskey.isNotBlank()) }
    var yggPasskey by remember(config.yggrebornPasskey) { mutableStateOf(config.yggrebornPasskey) }
    var yggUrl by remember(config.yggrebornUrl) { mutableStateOf(config.yggrebornUrl) }
    var yggCategory by remember(config.yggrebornCategory) { mutableStateOf(config.yggrebornCategory) }

    var v3xEnabled by remember(config.v3xApiKey) { mutableStateOf(config.v3xApiKey.isNotBlank()) }
    var v3xKey by remember(config.v3xApiKey) { mutableStateOf(config.v3xApiKey) }
    var v3xUrl by remember(config.v3xUrl) { mutableStateOf(config.v3xUrl) }
    var v3xCategory by remember(config.v3xCategory) { mutableStateOf(config.v3xCategory) }
    var showFrenchAdvanced by remember { mutableStateOf(false) }

    var editingIndexer by remember { mutableStateOf<TorznabIndexerConfig?>(null) }
    var showAddIndexer by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(config.jackettEnabled || config.prowlarrEnabled) }

    var jackettUrl by remember(config.jackettUrl) { mutableStateOf(config.jackettUrl) }
    var jackettKey by remember(config.jackettApiKey) { mutableStateOf(config.jackettApiKey) }
    var prowlarrUrl by remember(config.prowlarrUrl) { mutableStateOf(config.prowlarrUrl) }
    var prowlarrKey by remember(config.prowlarrApiKey) { mutableStateOf(config.prowlarrApiKey) }

    var includeSecretsInBackup by remember { mutableStateOf(true) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) model.exportBackup(uri, includeSecrets = includeSecretsInBackup)
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) model.importBackup(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Réglages", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)

        // AllDebrid section
        SettingsCard("AllDebrid") {
            Text(
                "Votre clé API est stockée de manière chiffrée sur cet appareil (Android Keystore). Aucun serveur tiers n'est utilisé.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SecretField(value = apiKeyDraft, onValueChange = { apiKeyDraft = it }, label = "Clé API AllDebrid")
            if (status.accountStatus != null) {
                Text(status.accountStatus!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (status.accountError != null) {
                Text(status.accountError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { model.testAndSaveAllDebrid(apiKeyDraft) },
                    enabled = !status.busy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (config.hasAllDebrid) "Tester et mettre à jour" else "Tester et enregistrer")
                }
                if (config.hasAllDebrid) {
                    OutlinedButton(onClick = model::disconnectAllDebrid) {
                        Text("Déconnecter")
                    }
                }
            }
        }

        // Built-in French providers (C411, YggReborn, V3X)
        val enabledFrenchCount = listOf(c411Enabled, yggEnabled, v3xEnabled).count { it }
        SettingsCard("Fournisseurs français (C411, YggReborn, V3X)") {
            Text(
                "$enabledFrenchCount / 3 activé(s) — préconfigurés pour les ebooks (C411/V3X : cat. 7020, YggReborn : cat. 7100).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // C411
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("C411", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Switch(checked = c411Enabled, onCheckedChange = { c411Enabled = it })
            }
            if (c411Enabled) {
                SecretField(value = c411Key, onValueChange = { c411Key = it }, label = "Clé API C411")
                TextButton(
                    onClick = {
                        model.testBuiltInProvider(
                            name = "C411",
                            url = c411Url,
                            key = c411Key,
                            categories = c411Category,
                            delayMs = io.github.debridread.network.StandaloneConfig.DEFAULT_C411_DELAY_MS,
                        )
                    },
                    enabled = !status.busy && c411Key.isNotBlank(),
                ) { Text("Tester C411") }
            }

            HorizontalDivider()

            // YggReborn
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("YggReborn", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Switch(checked = yggEnabled, onCheckedChange = { yggEnabled = it })
            }
            if (yggEnabled) {
                SecretField(value = yggPasskey, onValueChange = { yggPasskey = it }, label = "Passkey API YggReborn")
                TextButton(
                    onClick = {
                        model.testBuiltInProvider(
                            name = "YggReborn",
                            url = yggUrl,
                            key = yggPasskey,
                            categories = yggCategory,
                            delayMs = io.github.debridread.network.StandaloneConfig.DEFAULT_YGGREBORN_DELAY_MS,
                        )
                    },
                    enabled = !status.busy && yggPasskey.isNotBlank(),
                ) { Text("Tester YggReborn") }
            }

            HorizontalDivider()

            // V3X
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("V3X", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Switch(checked = v3xEnabled, onCheckedChange = { v3xEnabled = it })
            }
            if (v3xEnabled) {
                SecretField(value = v3xKey, onValueChange = { v3xKey = it }, label = "Clé API V3X")
                TextButton(
                    onClick = {
                        model.testBuiltInProvider(
                            name = "V3X",
                            url = v3xUrl,
                            key = v3xKey,
                            categories = v3xCategory,
                            delayMs = io.github.debridread.network.StandaloneConfig.DEFAULT_V3X_DELAY_MS,
                        )
                    },
                    enabled = !status.busy && v3xKey.isNotBlank(),
                ) { Text("Tester V3X") }
            }

            TextButton(onClick = { showFrenchAdvanced = !showFrenchAdvanced }) {
                Text(if (showFrenchAdvanced) "Masquer les options avancées" else "Options avancées (URLs & catégories)")
            }
            if (showFrenchAdvanced) {
                if (c411Enabled) {
                    OutlinedTextField(c411Url, { c411Url = it }, label = { Text("URL C411") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(c411Category, { c411Category = it }, label = { Text("Catégorie C411 (défaut 7020)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                if (yggEnabled) {
                    OutlinedTextField(yggUrl, { yggUrl = it }, label = { Text("URL YggReborn") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(yggCategory, { yggCategory = it }, label = { Text("Catégorie YggReborn (défaut 7100)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                if (v3xEnabled) {
                    OutlinedTextField(v3xUrl, { v3xUrl = it }, label = { Text("URL V3X") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(v3xCategory, { v3xCategory = it }, label = { Text("Catégorie V3X (défaut 7020)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }

            if (status.frenchProvidersStatus != null) {
                Text(status.frenchProvidersStatus!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (status.frenchProvidersError != null) {
                Text(status.frenchProvidersError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = {
                    model.saveFrenchProviders(
                        c411Enabled = c411Enabled,
                        c411Key = c411Key,
                        c411Url = c411Url,
                        c411Category = c411Category,
                        yggEnabled = yggEnabled,
                        yggPasskey = yggPasskey,
                        yggUrl = yggUrl,
                        yggCategory = yggCategory,
                        v3xEnabled = v3xEnabled,
                        v3xKey = v3xKey,
                        v3xUrl = v3xUrl,
                        v3xCategory = v3xCategory,
                    )
                },
                enabled = !status.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Enregistrer les fournisseurs")
            }
        }

        // Open Catalog section
        SettingsCard("Catalogue ouvert") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Project Gutenberg (Gutendex)", style = MaterialTheme.typography.titleSmall)
                    Text("Livres du domaine public, gratuit, sans clé API", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = config.gutendexEnabled,
                    onCheckedChange = { enabled -> model.updateConfigField { it.copy(gutendexEnabled = enabled) } },
                )
            }
        }

        // Torznab Indexers
        SettingsCard("Indexeurs Torznab (Ebooks)") {
            Text(
                "Ajoutez n'importe quel indexeur compatible Torznab (catégorie ebooks 7020 par défaut).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (config.indexers.isEmpty()) {
                Text(
                    "Aucun indexeur configuré.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                config.indexers.forEach { indexer ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(indexer.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${indexer.url} · cat. ${indexer.categories}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = indexer.enabled,
                                    onCheckedChange = { model.toggleIndexer(indexer.id, it) },
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { model.testIndexer(indexer) }, enabled = !status.busy) {
                                    Text("Tester")
                                }
                                IconButton(onClick = { editingIndexer = indexer }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Modifier", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { model.deleteIndexer(indexer.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Supprimer", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
            if (status.indexerStatus != null) {
                Text(status.indexerStatus!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            OutlinedButton(onClick = { showAddIndexer = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Ajouter un indexeur Torznab")
            }

            HorizontalDivider()
            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(if (showAdvanced) "Masquer Jackett & Prowlarr" else "Configurer Jackett / Prowlarr (optionnel)")
            }
            if (showAdvanced) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Jackett", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Switch(
                        checked = config.jackettEnabled,
                        onCheckedChange = { v -> model.updateConfigField { it.copy(jackettEnabled = v) } },
                    )
                }
                if (config.jackettEnabled) {
                    OutlinedTextField(jackettUrl, { jackettUrl = it }, label = { Text("URL Jackett") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    SecretField(jackettKey, { jackettKey = it }, "Clé API Jackett")
                    TextButton(onClick = {
                        model.updateConfigField { it.copy(jackettUrl = jackettUrl.trim().trimEnd('/'), jackettApiKey = jackettKey.trim()) }
                    }) { Text("Enregistrer Jackett") }
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Prowlarr", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Switch(
                        checked = config.prowlarrEnabled,
                        onCheckedChange = { v -> model.updateConfigField { it.copy(prowlarrEnabled = v) } },
                    )
                }
                if (config.prowlarrEnabled) {
                    OutlinedTextField(prowlarrUrl, { prowlarrUrl = it }, label = { Text("URL Prowlarr") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    SecretField(prowlarrKey, { prowlarrKey = it }, "Clé API Prowlarr")
                    TextButton(onClick = {
                        model.updateConfigField { it.copy(prowlarrUrl = prowlarrUrl.trim().trimEnd('/'), prowlarrApiKey = prowlarrKey.trim()) }
                    }) { Text("Enregistrer Prowlarr") }
                }
            }
        }

        // Search preferences
        SettingsCard("Préférences de recherche") {
            Text("Langue par défaut", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("" to "Toutes", "fr" to "Français", "en" to "Anglais").forEach { (code, label) ->
                    FilterChip(
                        selected = config.languageFilter == code,
                        onClick = { model.updateConfigField { it.copy(languageFilter = code) } },
                        label = { Text(label) },
                    )
                }
            }
            Text("Format préféré", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("" to "Tous", "epub" to "EPUB", "pdf" to "PDF", "txt" to "TXT").forEach { (code, label) ->
                    FilterChip(
                        selected = config.preferredFormat == code,
                        onClick = { model.updateConfigField { it.copy(preferredFormat = code) } },
                        label = { Text(label) },
                    )
                }
            }
        }

        // Appearance
        SettingsCard("Apparence") {
            Text("Mode d'affichage", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = prefs.themeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        label = { Text(mode.label) },
                    )
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Couleurs dynamiques du système", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "Adapte automatiquement l'interface aux couleurs Material You de votre appareil Android.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = prefs.dynamicColor,
                        onCheckedChange = onDynamicColorChange,
                    )
                }
            }
            if (!prefs.dynamicColor || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                Text("Couleur d'accentuation", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppAccent.entries.forEach { accent ->
                        FilterChip(
                            selected = prefs.accent == accent,
                            onClick = { onAccentChange(accent) },
                            label = { Text(accent.label) },
                        )
                    }
                }
            }
        }

        // Backup
        SettingsCard("Sauvegarde & restauration") {
            Text(
                "Exporte votre bibliothèque, progressions, marque-pages, surlignages, temps de lecture, paramètres d'apparence/lecteur et (au choix) vos clés API et indexeurs.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Inclure les clés API et indexeurs", style = MaterialTheme.typography.labelLarge)
                    if (includeSecretsInBackup) {
                        Text(
                            "Conservez ce fichier en lieu sûr : il contient vos clés AllDebrid et fournisseurs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                Switch(
                    checked = includeSecretsInBackup,
                    onCheckedChange = { includeSecretsInBackup = it },
                )
            }
            if (status.backupMessage != null) {
                Text(status.backupMessage!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { exportLauncher.launch("debridread-backup.json") },
                    modifier = Modifier.weight(1f),
                ) { Text("Exporter") }
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                    modifier = Modifier.weight(1f),
                ) { Text("Importer") }
            }
        }

        // About
        SettingsCard("À propos") {
            Text("DebridRead v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.about_legal_notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))
    }

    if (showAddIndexer || editingIndexer != null) {
        IndexerEditorDialog(
            existing = editingIndexer,
            onDismiss = {
                showAddIndexer = false
                editingIndexer = null
            },
            onSave = { saved ->
                model.upsertIndexer(saved)
                showAddIndexer = false
                editingIndexer = null
            },
        )
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun SecretField(value: String, onValueChange: (String) -> Unit, label: String) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (visible) "Masquer" else "Afficher",
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun IndexerEditorDialog(
    existing: TorznabIndexerConfig?,
    onDismiss: () -> Unit,
    onSave: (TorznabIndexerConfig) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var url by remember { mutableStateOf(existing?.url.orEmpty()) }
    var apiKey by remember { mutableStateOf(existing?.apiKey.orEmpty()) }
    var categories by remember { mutableStateOf(existing?.categories ?: "7020") }
    var language by remember { mutableStateOf(existing?.language.orEmpty()) }
    var delayMs by remember { mutableStateOf((existing?.delayMs ?: 1500L).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Nouvel indexeur Torznab" else "Modifier l'indexeur") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(name, { name = it }, label = { Text("Nom") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(url, { url = it }, label = { Text("URL Torznab (HTTPS ou LAN)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                SecretField(apiKey, { apiKey = it }, "Clé API / Passkey")
                OutlinedTextField(categories, { categories = it }, label = { Text("Catégories Ebooks (ex. 7020)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(language, { language = it }, label = { Text("Langue par défaut (fr / en / vide)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    delayMs,
                    { delayMs = it },
                    label = { Text("Délai min. entre requêtes (ms)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        TorznabIndexerConfig(
                            id = existing?.id ?: UUID.randomUUID().toString(),
                            name = name.trim(),
                            url = url.trim(),
                            apiKey = apiKey.trim(),
                            categories = categories.trim().ifBlank { "7020" },
                            language = language.trim().lowercase(),
                            delayMs = delayMs.toLongOrNull()?.coerceIn(0L, 30_000L) ?: 1500L,
                            enabled = existing?.enabled ?: true,
                        ),
                    )
                },
                enabled = name.isNotBlank() && url.isNotBlank() && apiKey.isNotBlank(),
            ) {
                Text("Enregistrer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        },
    )
}
