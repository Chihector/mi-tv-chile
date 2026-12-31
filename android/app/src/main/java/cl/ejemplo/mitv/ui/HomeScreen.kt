package cl.ejemplo.mitv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Tab
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cl.ejemplo.mitv.data.Canal
import cl.ejemplo.mitv.data.M3uParser
import coil.compose.AsyncImage

@Composable
fun HomeScreen(
    canales: List<Canal>,
    isTv: Boolean,
    isLoading: Boolean,
    error: String?,
    onSelect: (Canal) -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    isCheckingAppUpdate: Boolean,
    appUpdateStatus: String?,
    appUpdateVersion: String?,
    onCheckAppUpdate: () -> Unit,
    onInstallAppUpdate: () -> Unit,
) {
    val categorias = remember(canales) {
        val presentes = canales.flatMap { it.categorias }.toSet()
        M3uParser.APP_CATEGORIES.filter { it in presentes }
    }
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val tabIndex = selectedTab.coerceIn(0, (categorias.size - 1).coerceAtLeast(0))
    val categoriaActiva = categorias.getOrNull(tabIndex)

    val visibles = remember(canales, categoriaActiva, query) {
        canales.filter { canal ->
            val enCategoria = categoriaActiva == null || categoriaActiva in canal.categorias
            val enBusqueda = query.isBlank() ||
                canal.nombre.contains(query, ignoreCase = true) ||
                canal.categorias.any { it.contains(query, ignoreCase = true) }
            enCategoria && enBusqueda
        }
    }

    val focusRequesters = remember(visibles) { visibles.associate { it.id to FocusRequester() } }
    var lastFocusedId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(focusRequesters, isTv) {
        if (!isTv || focusRequesters.isEmpty()) return@LaunchedEffect
        val targetId = lastFocusedId?.takeIf { it in focusRequesters } ?: focusRequesters.keys.first()
        try {
            focusRequesters[targetId]?.requestFocus()
        } catch (_: IllegalStateException) {
            // El foco puede no estar listo todavia; se reintenta en la siguiente recomposicion.
        }
    }

    val overscan = if (isTv) 48.dp else 12.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = overscan),
    ) {
        Spacer(Modifier.height(if (isTv) 20.dp else 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Mi TV Chile",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (isLoading) "Actualizando…" else "${visibles.size} canales",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            )
            Spacer(Modifier.width(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onRefresh, enabled = !isLoading) {
                Text("↻ Actualizar canales")
            }
            TextButton(onClick = onCheckAppUpdate, enabled = !isCheckingAppUpdate) {
                Text(if (isCheckingAppUpdate) "Buscando…" else "Buscar actualización")
            }
        }
        if (appUpdateStatus != null) {
            Text(
                appUpdateStatus,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (appUpdateVersion != null) {
            Button(onClick = onInstallAppUpdate) {
                Text("Instalar actualización $appUpdateVersion")
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Buscar canal o categoría...") },
            label = { Text("Buscar") },
        )
        if (categorias.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            SecondaryScrollableTabRow(selectedTabIndex = tabIndex, edgePadding = 0.dp) {
                categorias.forEachIndexed { index, cat ->
                    Tab(
                        selected = index == tabIndex,
                        onClick = { selectedTab = index },
                        text = { Text(cat, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        when {
            isLoading && canales.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            error != null && canales.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error, color = MaterialTheme.colorScheme.onBackground)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onRetry) { Text("Reintentar") }
                    }
                }
            }
            visibles.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No hay canales para esta búsqueda")
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = if (isTv) 320.dp else 168.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = overscan + 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items = visibles, key = { it.id }) { canal ->
                        ChannelCard(
                            canal = canal,
                            isTv = isTv,
                            focusRequester = focusRequesters.getValue(canal.id),
                            onFocus = { lastFocusedId = canal.id },
                            onClick = { onSelect(canal) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelCard(
    canal: Canal,
    isTv: Boolean,
    focusRequester: FocusRequester,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val highlight = focused && isTv
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlight) Color(0xFF1E3A5F) else MaterialTheme.colorScheme.surface)
            .border(
                BorderStroke(if (highlight) 3.dp else 1.dp, if (highlight) Color(0xFF38BDF8) else Color(0xFF2A3B57)),
                RoundedCornerShape(12.dp),
            )
            .focusRequester(focusRequester)
            .onFocusChanged { state -> focused = state.isFocused; if (state.isFocused) onFocus() }
            .focusable()
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isTv) 78.dp else 60.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0F172A)),
            contentAlignment = Alignment.Center,
        ) {
            if (!canal.logo.isNullOrBlank()) {
                AsyncImage(
                    model = canal.logo,
                    contentDescription = canal.nombre,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(width = 120.dp, height = 56.dp),
                )
            } else {
                Text(
                    canal.nombre.take(2).uppercase(),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            canal.nombre,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            canal.categoriaPrincipal,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
