package com.cinetream.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        val api = Api(this)
        val progreso = Progreso(this)
        setContent { TemaCinetream { App(api, progreso) } }
    }
}

private sealed interface Pantalla {
    data object Cargando : Pantalla
    data object Ingreso : Pantalla
    data object Inicio : Pantalla
    data class Ficha(val pelicula: Pelicula) : Pantalla
    data object Buscar : Pantalla
    data object Ajustes : Pantalla
    data class Error(val mensaje: String) : Pantalla
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun App(api: Api, progreso: Progreso) {
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    var pila by remember { mutableStateOf<List<Pantalla>>(listOf(Pantalla.Cargando)) }
    var cuenta by remember { mutableStateOf<Cuenta?>(null) }
    var peliculas by remember { mutableStateOf<List<Pelicula>>(emptyList()) }
    var version by remember { mutableIntStateOf(0) } // sube al volver del reproductor: refresca «Seguir viendo»
    val actual = pila.last()

    fun ir(p: Pantalla) { pila = pila + p }
    fun volver() { if (pila.size > 1) pila = pila.dropLast(1) }
    fun reemplazar(p: Pantalla) { pila = listOf(p) }

    suspend fun cargar() {
        try {
            val c = api.yo()
            cuenta = c
            if (c == null) { reemplazar(Pantalla.Ingreso); return }
            peliculas = api.catalogo()
            reemplazar(Pantalla.Inicio)
        } catch (e: ErrorApi) {
            reemplazar(Pantalla.Error(e.message ?: "No se pudo conectar con Cinetream."))
        }
    }

    LaunchedEffect(Unit) { cargar() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { version++ }
    BackHandler(enabled = pila.size > 1) { volver() }

    fun reproducir(p: Pelicula, desdeElPrincipio: Boolean = false) {
        val punto = progreso.de(p.id)
        val desde = if (!desdeElPrincipio && punto?.enCurso == true) punto.segundos else 0L
        contexto.startActivity(Intent(contexto, ReproductorActivity::class.java).apply {
            putExtra("id", p.id)
            putExtra("titulo", p.titulo)
            putExtra("video", api.absoluta(p.video))
            putExtra("embed", p.embed)
            putExtra("bloquearVentanas", p.bloquearVentanas)
            putExtra("desde", desde)
            putExtra("anuncios", cuenta?.anuncios ?: true)
        })
    }

    Box(Modifier.fillMaxSize().background(Colores.fondo)) {
        AnimatedContent(targetState = actual, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "pantalla") { p ->
            when (p) {
                Pantalla.Cargando -> Centro { Logo(44); Spacer(Modifier.height(16.dp)); Text("Cargando…", color = Colores.suave) }
                is Pantalla.Error -> Centro {
                    Logo(40)
                    Spacer(Modifier.height(20.dp))
                    Text(p.mensaje, style = MaterialTheme.typography.titleLarge, color = Colores.texto)
                    Spacer(Modifier.height(24.dp))
                    val foco = remember { FocusRequester() }
                    Button(onClick = { reemplazar(Pantalla.Cargando); alcance.launch { cargar() } }, modifier = Modifier.focusRequester(foco)) { Text("Reintentar") }
                    LaunchedEffect(Unit) { foco.requestFocus() }
                }
                Pantalla.Ingreso -> Ingreso(api) { alcance.launch { reemplazar(Pantalla.Cargando); cargar() } }
                Pantalla.Inicio -> Inicio(
                    api, peliculas, progreso, version,
                    alElegir = { ir(Pantalla.Ficha(it)) },
                    alBuscar = { ir(Pantalla.Buscar) },
                    alAjustes = { ir(Pantalla.Ajustes) },
                )
                is Pantalla.Ficha -> Ficha(api, p.pelicula, progreso, version, peliculas,
                    alReproducir = { desdeCero -> reproducir(p.pelicula, desdeCero) },
                    alElegir = { ir(Pantalla.Ficha(it)) })
                Pantalla.Buscar -> Buscar(api, peliculas) { ir(Pantalla.Ficha(it)) }
                Pantalla.Ajustes -> Ajustes(api, cuenta, progreso,
                    alSalir = { alcance.launch { api.salir(); cuenta = null; reemplazar(Pantalla.Ingreso) } })
            }
        }
    }
}

@Composable
private fun Centro(contenido: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().padding(48.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally, content = contenido)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun Logo(tamano: Int = 30) {
    Row {
        Text("CINE", style = TextStyle(fontSize = tamano.sp, fontWeight = FontWeight.Black, color = Colores.texto, letterSpacing = 1.sp))
        Text("TREAM", style = TextStyle(fontSize = tamano.sp, fontWeight = FontWeight.Black, color = Colores.acento, letterSpacing = 1.sp))
    }
}

// ---------- Entrar con el celular ----------
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Ingreso(api: Api, alEntrar: () -> Unit) {
    var codigo by remember { mutableStateOf<String?>(null) }
    var direccion by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var intento by remember { mutableIntStateOf(0) }

    LaunchedEffect(intento) {
        error = null
        try {
            val (c, url) = api.codigoTV()
            codigo = c
            direccion = url.ifBlank { "${api.servidor}/activar.html" }
            // Se consulta cada 3 segundos si ya se escribió el código en el celular (el código vale 10 minutos)
            val hasta = System.currentTimeMillis() + 9 * 60_000
            while (System.currentTimeMillis() < hasta) {
                delay(3000)
                when (runCatching { api.estadoTV(c) }.getOrNull()) {
                    "listo" -> { alEntrar(); return@LaunchedEffect }
                    "vencido" -> break
                }
            }
            intento++ // código nuevo
        } catch (e: ErrorApi) {
            error = e.message
        }
    }

    Row(Modifier.fillMaxSize().padding(horizontal = 80.dp, vertical = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Logo(40)
            Spacer(Modifier.height(28.dp))
            Text("Entrá con tu celular", style = MaterialTheme.typography.displayLarge.copy(fontSize = 44.sp), color = Colores.texto)
            Spacer(Modifier.height(20.dp))
            Paso("1", "En el celular o la compu, abrí")
            Text(direccion.removePrefix("https://").removePrefix("http://"), style = MaterialTheme.typography.titleLarge, color = Colores.acento, modifier = Modifier.padding(start = 44.dp, top = 4.dp, bottom = 10.dp))
            Paso("2", "Ingresá a tu cuenta (o creala gratis)")
            Spacer(Modifier.height(10.dp))
            Paso("3", "Escribí este código:")
            if (error != null) {
                Spacer(Modifier.height(20.dp))
                Text(error!!, color = Color(0xFFFF8F8F))
                Spacer(Modifier.height(12.dp))
                Button(onClick = { intento++ }) { Text("Reintentar") }
            }
        }
        Box(
            Modifier.width(420.dp).clip(RoundedCornerShape(24.dp)).background(Colores.superficie).border(1.dp, Colores.linea, RoundedCornerShape(24.dp)).padding(36.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("TU CÓDIGO", style = MaterialTheme.typography.labelLarge, color = Colores.suave)
                Spacer(Modifier.height(12.dp))
                Text(codigo ?: "······", style = TextStyle(fontSize = 64.sp, fontWeight = FontWeight.Black, letterSpacing = 10.sp, color = Colores.acento))
                Spacer(Modifier.height(12.dp))
                Text("Se actualiza solo. Cuando lo escribas, la tele entra sola.", color = Colores.suave, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Paso(numero: String, texto: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(50)).background(Colores.acento), contentAlignment = Alignment.Center) {
            Text(numero, color = Colores.acentoTinta, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Text(texto, style = MaterialTheme.typography.titleLarge, color = Colores.texto)
    }
}

// ---------- Inicio ----------
private data class Fila(val titulo: String, val peliculas: List<Pelicula>)

private fun filas(peliculas: List<Pelicula>, progreso: Progreso): List<Fila> {
    val porId = peliculas.associateBy { it.id }
    val lista = mutableListOf<Fila>()
    progreso.enCurso().mapNotNull { porId[it] }.takeIf { it.isNotEmpty() }?.let { lista += Fila("Seguir viendo", it) }
    peliculas.sortedByDescending { it.alta }.take(12).takeIf { it.isNotEmpty() }?.let { lista += Fila("Recién agregadas", it) }
    peliculas.filter { it.destacada }.takeIf { it.isNotEmpty() }?.let { lista += Fila("Destacadas", it) }
    peliculas.filter { it.plus }.takeIf { it.isNotEmpty() }?.let { lista += Fila("Plus", it) }
    peliculas.flatMap { it.generos }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(8).forEach { (genero, _) ->
        lista += Fila(genero, peliculas.filter { genero in it.generos })
    }
    return lista
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Inicio(
    api: Api, peliculas: List<Pelicula>, progreso: Progreso, version: Int,
    alElegir: (Pelicula) -> Unit, alBuscar: () -> Unit, alAjustes: () -> Unit,
) {
    val listaFilas = remember(peliculas, version) { filas(peliculas, progreso) }
    var marcada by remember(peliculas) { mutableStateOf(peliculas.firstOrNull { it.destacada } ?: peliculas.firstOrNull()) }
    val primera = remember { FocusRequester() }

    Box(Modifier.fillMaxSize()) {
        // Portada: la película marcada, con su imagen o sus colores (como en Google TV)
        marcada?.let { Fondo(api, it) }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 56.dp, end = 56.dp, top = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(28)
                Spacer(Modifier.weight(1f))
                Button(onClick = alBuscar, colors = ButtonDefaults.colors(containerColor = Color(0x33FFFFFF))) { Text("Buscar") }
                Spacer(Modifier.width(12.dp))
                Button(onClick = alAjustes, colors = ButtonDefaults.colors(containerColor = Color(0x33FFFFFF))) { Text("Ajustes") }
            }
            marcada?.let { p ->
                Column(Modifier.padding(start = 56.dp, top = 22.dp).width(640.dp).height(150.dp)) {
                    Text(p.titulo.uppercase(), style = MaterialTheme.typography.displayLarge.copy(fontSize = 40.sp), color = Colores.texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    Text(datos(p), color = Colores.suave, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    Text(p.sinopsis, color = Colores.texto.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (listaFilas.isEmpty()) {
                Text("Todavía no hay películas publicadas.", color = Colores.suave, modifier = Modifier.padding(56.dp))
            }
            LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(listaFilas.size) { i ->
                    val fila = listaFilas[i]
                    Column {
                        Text(fila.titulo, style = MaterialTheme.typography.titleLarge, color = Colores.texto, modifier = Modifier.padding(start = 56.dp, bottom = 6.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 56.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(fila.peliculas, key = { "${fila.titulo}-${it.id}" }) { p ->
                                val primeraTarjeta = i == 0 && p == fila.peliculas.first()
                                Tarjeta(api, p, progreso.de(p.id),
                                    modifier = (if (primeraTarjeta) Modifier.focusRequester(primera) else Modifier).onFocusChanged { if (it.isFocused) marcada = p },
                                    alElegir = { alElegir(p) })
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(listaFilas) { if (listaFilas.isNotEmpty()) runCatching { primera.requestFocus() } }
}

fun datos(p: Pelicula) = listOfNotNull(
    p.anio.takeIf { it > 0 }?.toString(), p.duracionMin.takeIf { it > 0 }?.let { "$it min" }, p.clasificacion.ifBlank { null },
    p.generos.take(3).joinToString(" · ").ifBlank { null },
).joinToString("  ·  ")

@Composable
private fun Fondo(api: Api, p: Pelicula) {
    Box(Modifier.fillMaxSize()) {
        val imagen = api.absoluta(p.portada)
        if (imagen != null) {
            AsyncImage(model = imagen, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), alpha = 0.45f)
        } else {
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(p.colores.second).copy(alpha = 0.35f), Color(p.colores.first), Colores.fondo))))
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Colores.fondo, Colores.fondo.copy(alpha = 0.75f), Color.Transparent))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Colores.fondo)))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Tarjeta(api: Api, p: Pelicula, punto: Progreso.Punto?, modifier: Modifier = Modifier, alElegir: () -> Unit) {
    Card(
        onClick = alElegir,
        modifier = modifier.width(118.dp).aspectRatio(2f / 3f),
        shape = CardDefaults.shape(RoundedCornerShape(12.dp)),
        scale = CardDefaults.scale(focusedScale = 1.08f),
        border = CardDefaults.border(focusedBorder = Border(androidx.compose.foundation.BorderStroke(3.dp, Colores.texto), shape = RoundedCornerShape(12.dp))),
    ) {
        Box(Modifier.fillMaxSize()) {
            Afiche(api, p)
            if (p.plus) {
                Text("PLUS", color = Colores.acentoTinta, fontWeight = FontWeight.Black, fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(4.dp)).background(Colores.acento).padding(horizontal = 6.dp, vertical = 2.dp))
            }
            if (punto?.enCurso == true) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66FFFFFF))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(punto.fraccion).background(Colores.acento))
                }
            }
        }
    }
}

/** Portada de la película, o un afiche con sus colores y su título si no tiene imagen. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun Afiche(api: Api, p: Pelicula) {
    val imagen = api.absoluta(p.portada)
    if (imagen != null) {
        AsyncImage(model = imagen, contentDescription = p.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    } else {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(p.colores.second).copy(alpha = 0.55f), Color(p.colores.first), Color.Black)))) {
            Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                Text(p.titulo.uppercase(), color = Colores.texto, fontWeight = FontWeight.Black, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (p.anio > 0) Text(p.anio.toString(), color = Colores.texto.copy(alpha = 0.7f), fontSize = 12.sp)
            }
        }
    }
}

// ---------- Ficha ----------
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Ficha(api: Api, p: Pelicula, progreso: Progreso, version: Int, todas: List<Pelicula>, alReproducir: (Boolean) -> Unit, alElegir: (Pelicula) -> Unit) {
    val punto = remember(p.id, version) { progreso.de(p.id) }
    val foco = remember { FocusRequester() }
    val parecidas = remember(p.id) {
        todas.filter { it.id != p.id }.sortedByDescending { o -> o.generos.count { it in p.generos } }.take(10)
    }
    Box(Modifier.fillMaxSize()) {
        Fondo(api, p)
        // Con scroll: al bajar con el control a «Más como esta» la pantalla acompaña el foco
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 56.dp, top = 36.dp, end = 56.dp, bottom = 24.dp)) {
            Logo(24)
            Spacer(Modifier.height(22.dp))
            Text(p.titulo.uppercase(), style = MaterialTheme.typography.displayLarge, color = Colores.texto, maxLines = 2)
            Spacer(Modifier.height(10.dp))
            Text(datos(p), color = Colores.suave, style = MaterialTheme.typography.titleMedium)
            if (p.direccion.isNotBlank()) Text("Dirección: ${p.direccion}", color = Colores.suave, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(14.dp))
            Text(p.sinopsis, color = Colores.texto, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(720.dp))
            Spacer(Modifier.height(20.dp))
            when {
                p.bloqueada -> Column {
                    Text("★ Este título es parte de Cinetream Plus", color = Colores.acento, style = MaterialTheme.typography.titleLarge)
                    Text("Pasate a Plus desde el celular, en ${api.servidor.removePrefix("https://")}", color = Colores.suave, modifier = Modifier.padding(top = 6.dp))
                }
                !p.sePuedeVer -> Text("Próximamente", color = Colores.suave, style = MaterialTheme.typography.titleLarge)
                else -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val seguir = punto?.enCurso == true
                    Button(onClick = { alReproducir(false) }, modifier = Modifier.focusRequester(foco)) {
                        Text(if (seguir) "▶  Seguir · quedan ${((punto!!.duracion - punto.segundos) / 60).coerceAtLeast(1)} min" else "▶  Reproducir")
                    }
                    if (seguir) OutlinedButton(onClick = { alReproducir(true) }) { Text("Desde el principio") }
                }
            }
            if (parecidas.isNotEmpty()) {
                Spacer(Modifier.height(22.dp))
                Text("Más como esta", style = MaterialTheme.typography.titleLarge, color = Colores.texto)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(parecidas, key = { it.id }) { o -> Tarjeta(api, o, null) { alElegir(o) } }
                }
            }
        }
    }
    LaunchedEffect(p.id) { runCatching { foco.requestFocus() } }
}

// ---------- Buscar ----------
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Buscar(api: Api, peliculas: List<Pelicula>, alElegir: (Pelicula) -> Unit) {
    var texto by remember { mutableStateOf("") }
    val foco = remember { FocusRequester() }
    val normal = { s: String -> java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}"), "") }
    val resultados = remember(texto, peliculas) {
        val t = normal(texto.trim())
        if (t.isEmpty()) peliculas else peliculas.filter { p -> normal("${p.titulo} ${p.direccion} ${p.generos.joinToString(" ")} ${p.anio}").contains(t) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 36.dp)) {
        Logo(24)
        Spacer(Modifier.height(20.dp))
        BasicTextField(
            value = texto, onValueChange = { texto = it }, singleLine = true,
            textStyle = TextStyle(color = Colores.texto, fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
            cursorBrush = SolidColor(Colores.acento),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth().focusRequester(foco).clip(RoundedCornerShape(12.dp)).background(Colores.superficie)
                .border(2.dp, Colores.linea, RoundedCornerShape(12.dp)).padding(horizontal = 20.dp, vertical = 16.dp),
            decorationBox = { campo -> if (texto.isEmpty()) Text("Buscá por título, director, género o año", color = Colores.suave, fontSize = 22.sp); campo() },
        )
        Spacer(Modifier.height(20.dp))
        Text(if (texto.isBlank()) "Todo el catálogo" else "${resultados.size} resultados", color = Colores.suave)
        Spacer(Modifier.height(12.dp))
        LazyVerticalGrid(columns = GridCells.Adaptive(118.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
            items(resultados, key = { it.id }) { p -> Tarjeta(api, p, null) { alElegir(p) } }
        }
    }
    LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }
}

// ---------- Ajustes ----------
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Ajustes(api: Api, cuenta: Cuenta?, progreso: Progreso, alSalir: () -> Unit) {
    var confirmar by remember { mutableStateOf(false) }
    var borrado by remember { mutableStateOf(false) }
    val foco = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 40.dp)) {
        Logo(24)
        Spacer(Modifier.height(28.dp))
        Text("Ajustes", style = MaterialTheme.typography.displayLarge.copy(fontSize = 40.sp), color = Colores.texto)
        Spacer(Modifier.height(24.dp))
        cuenta?.let { c ->
            Text("Tu cuenta", style = MaterialTheme.typography.titleLarge, color = Colores.texto)
            Text("${c.email} · plan ${c.planNombre}", color = Colores.suave, modifier = Modifier.padding(top = 4.dp))
            Text("Podés ver en ${c.pantallas} ${if (c.pantallas == 1) "pantalla" else "pantallas"} a la vez." +
                if (!c.plus) " Para ver sin publicidad, pasate a Plus desde el celular." else "", color = Colores.suave)
            Spacer(Modifier.height(18.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Button(onClick = { if (confirmar) alSalir() else confirmar = true }, modifier = Modifier.focusRequester(foco)) {
                Text(if (confirmar) "¿Seguro? Apretá de nuevo" else "Cerrar sesión en esta tele")
            }
            OutlinedButton(onClick = { progreso.borrarTodo(); borrado = true }) { Text(if (borrado) "Historial borrado" else "Borrar «Seguir viendo»") }
        }
        Spacer(Modifier.height(28.dp))
        Text("Servidor: ${api.servidor}", color = Colores.suave)
        Text("Cinetream para Android TV · versión ${BuildConfig.VERSION_NAME}", color = Colores.suave)
        Text("Términos, privacidad y botón de baja: ${api.servidor.removePrefix("https://")}/legal.html", color = Colores.suave)
    }
    LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }
}
