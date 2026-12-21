package com.garcy.pisossegovia.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garcy.pisossegovia.BuildConfig
import com.garcy.pisossegovia.MainViewModel
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var token by remember { mutableStateOf(user.githubToken) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text("Ajustes", style = MaterialTheme.typography.headlineMedium)

        Section("Catálogo")
        val when_ = catalog?.generated?.let {
            runCatching {
                OffsetDateTime.parse(it).atZoneSameInstant(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("d/M/yyyy 'a las' HH:mm"))
            }.getOrDefault(it)
        }
        Text(
            if (when_ != null) "Último escaneo: $when_" else "Sin descargar todavía",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            "El escáner revisa las inmobiliarias y tus alertas de los portales una vez al día. La app descarga el resultado al abrirse y cada pocas horas.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(10.dp))
        Button(onClick = { vm.refresh() }, enabled = !refreshing) { Text(if (refreshing) "Actualizando…" else "Descargar ahora") }

        Section("Fuentes")
        catalog?.sources?.sortedByDescending { it.count }?.forEach { s ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (s.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, null,
                    tint = if (s.ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.name, style = MaterialTheme.typography.bodyLarge)
                    if (!s.ok && s.error != null) {
                        Text(s.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                Text("${s.count}", style = MaterialTheme.typography.titleSmall)
                s.web?.let { w ->
                    TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(w))) }) { Text("Web") }
                }
            }
        } ?: Text("—")

        Section("Avisos")
        Toggle("Viviendas nuevas que cumplen mis filtros", user.notifyNew) { vm.setNotify(new = it) }
        Toggle("Bajadas de precio y retirados en favoritos", user.notifyDrops) { vm.setNotify(drops = it) }
        Text(
            "Los avisos de viviendas nuevas usan los filtros que tengas puestos en la lista.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Section("Escanear ahora (opcional)")
        Text(
            "Para lanzar un escaneo sin esperar al diario, pega un token de GitHub de grano fino con acceso solo a este repositorio y permiso «Actions: lectura y escritura».",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = token, onValueChange = { token = it }, label = { Text("Token de GitHub") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Row(Modifier.padding(top = 8.dp)) {
            OutlinedButton(onClick = { vm.setToken(token) }) { Text("Guardar token") }
            Spacer(Modifier.width(10.dp))
            Button(onClick = { vm.setToken(token); vm.triggerScan() }, enabled = token.isNotBlank()) { Text("Escanear ahora") }
        }

        Section("Ocultos")
        Text("${user.hidden.size} anuncios ocultos con «No me interesa»", style = MaterialTheme.typography.bodyMedium)
        if (user.hidden.isNotEmpty()) TextButton(onClick = { vm.unhideAll() }) { Text("Volver a mostrarlos") }

        Section("Acerca de")
        Text("Pisos Segovia ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge)
        Text(
            "La app comprueba sola si hay versión nueva al abrirse y te avisa con una notificación.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { vm.checkUpdate(manual = true) }, modifier = Modifier.padding(vertical = 8.dp)) {
            Text("Buscar actualizaciones")
        }
        Text(
            "Mapas © OpenStreetMap contributors © CARTO. Los anuncios pertenecen a sus webs de origen; toca «Abrir» en cada ficha para verlos allí.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(18.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.height(14.dp))
    Text(title, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = value, onCheckedChange = onChange)
    }
}
