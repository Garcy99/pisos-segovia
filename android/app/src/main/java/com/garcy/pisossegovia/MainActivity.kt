package com.garcy.pisossegovia

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.garcy.pisossegovia.ui.detail.DetailScreen
import com.garcy.pisossegovia.ui.favorites.CompareScreen
import com.garcy.pisossegovia.ui.favorites.FavoritesScreen
import com.garcy.pisossegovia.ui.list.CatalogScreen
import com.garcy.pisossegovia.ui.map.MapScreen
import com.garcy.pisossegovia.ui.settings.SettingsScreen
import com.garcy.pisossegovia.ui.theme.PisosTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // pantalla inicial opcional (la usan las capturas automáticas del workflow)
        val start = intent?.getStringExtra("screen")
        setContent { PisosTheme { AppRoot(vm, start) } }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh(silent = true)  // al volver a la app, comprobar si hay catálogo nuevo
    }
}

private data class Tab(val route: String, val label: String, val on: ImageVector, val off: ImageVector)

private val tabs = listOf(
    Tab("lista", "Inicio", Icons.Filled.Home, Icons.Outlined.Home),
    Tab("mapa", "Mapa", Icons.Filled.Map, Icons.Outlined.Map),
    Tab("favoritos", "Favoritos", Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder),
    Tab("ajustes", "Ajustes", Icons.Filled.Settings, Icons.Outlined.Settings),
)

@Composable
fun AppRoot(vm: MainViewModel, start: String? = null) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val snack = remember { SnackbarHostState() }
    val message by vm.message.collectAsStateWithLifecycle()
    val user by vm.user.collectAsStateWithLifecycle()

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(message) {
        message?.let { snack.showSnackbar(it); vm.message.value = null }
    }

    val open: (String) -> Unit = { id -> nav.navigate("ficha/${android.net.Uri.encode(id)}") }
    val visibleHomes by vm.visible.collectAsStateWithLifecycle()
    var startDone by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(start, visibleHomes.isNotEmpty()) {
        if (start == null || startDone) return@LaunchedEffect
        when (start) {
            "mapa", "favoritos", "ajustes", "comparar" -> { nav.navigate(start); startDone = true }
            "ficha" -> visibleHomes.firstOrNull { it.main.price != null && it.main.photos.isNotEmpty() }?.let {
                open(it.id); startDone = true
            }
            else -> startDone = true
        }
    }

    val update by vm.update.collectAsStateWithLifecycle()
    val progress by vm.updateProgress.collectAsStateWithLifecycle()
    update?.let { info ->
        AlertDialog(
            onDismissRequest = { if (progress == null) vm.dismissUpdate() },
            title = { Text("Nueva versión ${info.versionName}") },
            text = {
                Column {
                    Text("Hay una versión nueva de Pisos Segovia. Se instala encima de la actual sin perder favoritos ni notas.")
                    progress?.let { p ->
                        Spacer(Modifier.height(16.dp))
                        LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        Text("Descargando… ${(p * 100).toInt()} %", style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 6.dp))
                    }
                }
            },
            confirmButton = {
                Button(onClick = { vm.startUpdate() }, enabled = progress == null) { Text("Actualizar") }
            },
            dismissButton = {
                if (progress == null) TextButton(onClick = { vm.dismissUpdate() }) { Text("Más tarde") }
            },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (route == null || !(route.startsWith("ficha") || route == "comparar")) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    tabs.forEach { t ->
                        val selected = route == t.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                nav.navigate(t.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                if (t.route == "favoritos" && user.favorites.isNotEmpty()) {
                                    BadgedBox(badge = { Badge { Text("${user.favorites.size}") } }) {
                                        Icon(if (selected) t.on else t.off, t.label)
                                    }
                                } else {
                                    Icon(if (selected) t.on else t.off, t.label)
                                }
                            },
                            label = { Text(t.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            ),
                        )
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
            NavHost(nav, startDestination = "lista") {
                composable("lista") { CatalogScreen(vm, open) }
                composable("mapa") { MapScreen(vm, open) }
                composable("favoritos") { FavoritesScreen(vm, open) { nav.navigate("comparar") } }
                composable("comparar") { CompareScreen(vm, open) { nav.popBackStack() } }
                composable("ajustes") { SettingsScreen(vm) }
                composable("ficha/{id}") { e ->
                    val id = e.arguments?.getString("id") ?: return@composable
                    DetailScreen(vm, android.net.Uri.decode(id), onBack = { nav.popBackStack() },
                        onCompare = { nav.navigate("comparar") })
                }
            }
        }
    }
}
