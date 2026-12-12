package com.cinetream.tv

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Ver una película: primero se pide lugar (límite de pantallas), después el aviso del plan Gratis (si toca)
 * y al final la película, con ExoPlayer (archivo, R2, link o HLS) o con el reproductor de otro sitio (YouTube, Byse…).
 */
@UnstableApi
class ReproductorActivity : ComponentActivity() {
    private lateinit var api: Api
    private lateinit var progreso: Progreso
    private var jugador: ExoPlayer? = null
    private var latidos: Job? = null
    private var guardado: Job? = null
    private var pidioPantalla = false
    private val idPelicula by lazy { intent.getStringExtra("id").orEmpty() }

    private sealed interface Etapa {
        data object Preparando : Etapa
        data class Limite(val permiso: Permiso.Limite) : Etapa
        data class Anuncio(val campana: Campana) : Etapa
        data object Pelicula : Etapa
    }

    override fun onCreate(guardadoEstado: Bundle?) {
        super.onCreate(guardadoEstado)
        api = Api(this)
        progreso = Progreso(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val titulo = intent.getStringExtra("titulo").orEmpty()

        setContent {
            TemaCinetream {
                var etapa by remember { mutableStateOf<Etapa>(Etapa.Preparando) }
                val alcance = rememberCoroutineScope()

                suspend fun despuesDelPermiso() {
                    val anuncio = if (intent.getBooleanExtra("anuncios", true) && tocaAnuncio()) runCatching { api.anuncioPrevio() }.getOrNull() else null
                    etapa = if (anuncio != null) Etapa.Anuncio(anuncio) else Etapa.Pelicula
                }

                LaunchedEffect(Unit) {
                    when (val p = api.pedirPantalla(titulo)) {
                        Permiso.Ok -> { pidioPantalla = true; despuesDelPermiso() }
                        is Permiso.Limite -> etapa = Etapa.Limite(p)
                    }
                }

                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    when (val e = etapa) {
                        Etapa.Preparando -> Text("Cargando…", color = Colores.suave, modifier = Modifier.align(Alignment.Center))
                        is Etapa.Limite -> Limite(e.permiso,
                            alCortar = { otro ->
                                alcance.launch {
                                    api.cortarPantalla(otro)
                                    when (val p = api.pedirPantalla(titulo)) {
                                        Permiso.Ok -> { pidioPantalla = true; despuesDelPermiso() }
                                        is Permiso.Limite -> etapa = Etapa.Limite(p)
                                    }
                                }
                            },
                            alCancelar = { finish() })
                        is Etapa.Anuncio -> Anuncio(e.campana) { etapa = Etapa.Pelicula }
                        Etapa.Pelicula -> {
                            LaunchedEffect(Unit) { empezarPelicula() }
                            val embed = intent.getStringExtra("embed")
                            if (embed != null && intent.getStringExtra("video") == null) Externo(embed) else Video(titulo)
                        }
                    }
                }
            }
        }
    }

    // Como en la web: como mucho un aviso cada 15 minutos
    private fun tocaAnuncio(): Boolean {
        val prefs = getSharedPreferences("cinetream", MODE_PRIVATE)
        return System.currentTimeMillis() - prefs.getLong("ultimoAnuncio", 0) > 15 * 60_000
    }
    private fun anuncioVisto() = getSharedPreferences("cinetream", MODE_PRIVATE).edit().putLong("ultimoAnuncio", System.currentTimeMillis()).apply()

    private fun empezarPelicula() {
        lifecycleScope.launch { api.vista(idPelicula) }
        // Cada 30 segundos se avisa que se sigue mirando; si otro equipo cortó esta pantalla, se cierra
        latidos = lifecycleScope.launch {
            while (isActive) {
                delay(30_000)
                if (!api.latido()) {
                    Toast.makeText(this@ReproductorActivity, "Se empezó a ver en otro equipo con tu cuenta", Toast.LENGTH_LONG).show()
                    finish()
                    break
                }
            }
        }
    }

    // ---------- Película con ExoPlayer ----------
    @Composable
    private fun Video(titulo: String) {
        val url = intent.getStringExtra("video").orEmpty()
        val desde = intent.getLongExtra("desde", 0L)
        var controles by remember { mutableStateOf(true) }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                // La cookie de la sesión va en cada pedido: el servidor la usa para los títulos Plus y los videos de R2
                val http = DefaultHttpDataSource.Factory()
                    .setUserAgent("CinetreamTV/${BuildConfig.VERSION_NAME}")
                    .setAllowCrossProtocolRedirects(true)
                    .setDefaultRequestProperties(api.cookie?.let { mapOf("Cookie" to it) } ?: emptyMap())
                val exo = ExoPlayer.Builder(ctx).setMediaSourceFactory(DefaultMediaSourceFactory(ctx).setDataSourceFactory(http))
                    .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build()
                exo.setMediaItem(MediaItem.fromUri(url))
                exo.prepare()
                if (desde > 0) exo.seekTo(desde * 1000)
                exo.playWhenReady = true
                exo.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(estado: Int) {
                        if (estado == Player.STATE_ENDED) { guardar(); finish() }
                    }
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        Toast.makeText(ctx, "No se pudo reproducir la película. Probá de nuevo en un rato.", Toast.LENGTH_LONG).show()
                    }
                })
                jugador = exo
                guardado = lifecycleScope.launch { while (isActive) { delay(5000); guardar() } }
                PlayerView(ctx).apply {
                    player = exo
                    useController = true
                    controllerShowTimeoutMs = 4000
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v -> controles = v == android.view.View.VISIBLE })
                    keepScreenOn = true
                    requestFocus()
                }
            },
        )
        if (controles) {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))).padding(horizontal = 48.dp, vertical = 28.dp)) {
                Column {
                    Logo(18)
                    Text(titulo, color = Colores.texto, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }

    private fun guardar() {
        val j = jugador ?: return
        val d = j.duration
        if (d > 0) progreso.guardar(idPelicula, j.currentPosition / 1000, d / 1000)
    }

    // ---------- Película con el reproductor de otro sitio (YouTube, Vimeo, Byse…) ----------
    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    private fun Externo(embed: String) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                // La publicidad de algunos reproductores abre ventanas o cambia de página: en la tele no se deja.
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportMultipleWindows(true) // así window.open no reemplaza al reproductor (y no se crea ninguna)
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                        request.isForMainFrame // la página propia ya está cargada: cualquier salto es publicidad
                }
                // El reproductor de Byse avisa por dónde va: así la película queda en «Seguir viendo»
                addJavascriptInterface(object {
                    @JavascriptInterface fun progreso(segundos: Double, duracion: Double) {
                        if (duracion > 0) this@ReproductorActivity.progreso.guardar(idPelicula, segundos.toLong(), duracion.toLong())
                    }
                }, "Cinetream")
                val sandbox = if (intent.getBooleanExtra("bloquearVentanas", false)) " sandbox=\"allow-same-origin allow-scripts allow-presentation\"" else ""
                // Se carga dentro de una página propia (con la dirección del servidor) para que el sitio sepa desde dónde se ve
                val html = """
                    <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                    <style>html,body,iframe{margin:0;width:100%;height:100%;border:0;background:#000;overflow:hidden}</style></head>
                    <body><iframe id="r" src="${embed.replace("\"", "&quot;")}" allow="autoplay; fullscreen; encrypted-media" allowfullscreen referrerpolicy="strict-origin-when-cross-origin"$sandbox></iframe>
                    <script>
                      const marco = document.getElementById('r');
                      addEventListener('message', (e) => {
                        if (e.source !== marco.contentWindow || !e.data || e.data.type !== 'byse-progress') return;
                        Cinetream.progreso(Number(e.data.timestamp) || 0, Number(e.data.duration) || 0);
                      });
                      marco.focus();
                    </script></body></html>
                """.trimIndent()
                loadDataWithBaseURL("${api.servidor}/", html, "text/html", "utf-8", null)
                requestFocus()
            }
        })
    }

    // ---------- Límite de pantallas ----------
    @Composable
    private fun Limite(permiso: Permiso.Limite, alCortar: (String) -> Unit, alCancelar: () -> Unit) {
        val foco = remember { FocusRequester() }
        Column(Modifier.fillMaxSize().background(Colores.fondo).padding(64.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("📺", fontSize = 48.sp)
            Text(if (permiso.limite == 1) "YA SE ESTÁ VIENDO EN OTRA PANTALLA" else "YA SE ESTÁ VIENDO EN ${permiso.limite} PANTALLAS",
                color = Colores.texto, fontSize = 34.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 12.dp))
            Text("Tu plan permite ver en ${permiso.limite} ${if (permiso.limite == 1) "pantalla" else "pantallas"} a la vez. Para ver acá, cortá en otro equipo:",
                color = Colores.suave, modifier = Modifier.padding(vertical = 18.dp))
            permiso.otras.forEachIndexed { i, o ->
                Row(Modifier.width(640.dp).padding(vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(Colores.superficie)
                    .border(1.dp, Colores.linea, RoundedCornerShape(14.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(o.equipo, color = Colores.texto, fontWeight = FontWeight.Bold)
                        Text(o.titulo.ifBlank { "Viendo una película" }, color = Colores.suave, fontSize = 14.sp)
                    }
                    Button(onClick = { alCortar(o.dispositivo) }, modifier = if (i == 0) Modifier.focusRequester(foco) else Modifier) { Text("Cortar ahí y ver acá") }
                }
            }
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = alCancelar) { Text("Ahora no") }
        }
        LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }
    }

    // ---------- Aviso antes de la película (plan Gratis) ----------
    @Composable
    private fun Anuncio(c: Campana, alTerminar: () -> Unit) {
        var restante by remember { mutableIntStateOf(c.duracion) }
        var saltar by remember { mutableIntStateOf(c.saltarTras) }
        val foco = remember { FocusRequester() }
        val esVideo = c.piezaTipo == "video" && c.pieza != null
        var duracionVideo by remember { mutableIntStateOf(0) }
        fun terminar(completo: Boolean) {
            lifecycleScope.launch { if (completo) api.eventoAnuncio(c.id, "completo") }
            anuncioVisto()
            alTerminar()
        }
        LaunchedEffect(Unit) {
            api.eventoAnuncio(c.id, "impresion")
            while (saltar > 0 || (!esVideo && restante > 0)) {
                delay(1000)
                if (saltar > 0) saltar--
                if (!esVideo && restante > 0) restante--
            }
            if (!esVideo) terminar(true)
        }
        Box(Modifier.fillMaxSize()) {
            when {
                esVideo -> AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                    val exo = ExoPlayer.Builder(ctx).build()
                    exo.setMediaItem(MediaItem.fromUri(api.absoluta(c.pieza)!!))
                    exo.prepare(); exo.playWhenReady = true
                    exo.addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(estado: Int) {
                            if (estado == Player.STATE_READY) duracionVideo = (exo.duration / 1000).toInt()
                            if (estado == Player.STATE_ENDED) { exo.release(); terminar(true) }
                        }
                    })
                    PlayerView(ctx).apply { player = exo; useController = false }
                })
                c.piezaTipo == "imagen" && c.pieza != null -> AsyncImage(model = api.absoluta(c.pieza), contentDescription = c.titulo, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                else -> Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(c.colores.second).copy(alpha = 0.4f), Color(c.colores.first))))) {
                    Column(Modifier.align(Alignment.CenterStart).padding(80.dp)) {
                        Text(c.anunciante.uppercase(), color = Colores.texto.copy(alpha = 0.75f), fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                        Text(c.titulo, color = Color(c.colores.second), fontSize = 52.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(vertical = 10.dp))
                        Text(c.texto, color = Colores.texto, fontSize = 22.sp)
                    }
                }
            }
            Text("PUBLICIDAD", color = Colores.texto, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(28.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x99000000)).padding(horizontal = 10.dp, vertical = 4.dp))
            Row(Modifier.align(Alignment.BottomEnd).padding(36.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!esVideo) Text("Termina en $restante s", color = Colores.texto, modifier = Modifier.padding(end = 16.dp))
                Button(onClick = { if (saltar == 0) terminar(false) }, enabled = saltar == 0, modifier = Modifier.focusRequester(foco)) {
                    Text(if (saltar > 0) "Podés saltar en $saltar" else "Saltar anuncio ›")
                }
            }
        }
        LaunchedEffect(saltar == 0) { if (saltar == 0) runCatching { foco.requestFocus() } }
    }

    // El botón «atrás» del control cierra la película (y guarda por dónde iba)
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && e.action == KeyEvent.ACTION_DOWN) {
            jugador?.let { it.playWhenReady = !it.playWhenReady; return true }
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onPause() {
        super.onPause()
        guardar()
        jugador?.pause()
    }

    override fun onDestroy() {
        guardar()
        latidos?.cancel()
        guardado?.cancel()
        jugador?.release()
        jugador = null
        // Se libera el lugar en el límite de pantallas aunque la actividad ya se haya cerrado
        if (pidioPantalla) CoroutineScope(Dispatchers.IO).launch { api.terminarPantalla() }
        super.onDestroy()
    }
}
