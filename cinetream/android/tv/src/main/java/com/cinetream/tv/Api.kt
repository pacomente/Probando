package com.cinetream.tv

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Una película del catálogo de Cinetream (lo que devuelve /api/catalogo). */
data class Pelicula(
    val id: String,
    val titulo: String,
    val anio: Int,
    val duracionMin: Int,
    val clasificacion: String,
    val generos: List<String>,
    val direccion: String,
    val sinopsis: String,
    val video: String?,
    val embed: String?,
    val portada: String?,
    val colores: Pair<Long, Long>,
    val destacada: Boolean,
    val plus: Boolean,
    val bloqueada: Boolean,
    val alta: Long,
    val sinVentanas: Boolean = false, // reproductor de Byse: sin ventanas ni redirecciones de publicidad
) {
    val sePuedeVer get() = !bloqueada && (video != null || embed != null)
}

data class Cuenta(val email: String, val nombre: String, val planNombre: String, val plus: Boolean, val anuncios: Boolean, val pantallas: Int, val vence: Long?)

data class Campana(
    val id: String, val tipo: String, val anunciante: String, val titulo: String, val texto: String,
    val pieza: String?, val piezaTipo: String?, val duracion: Int, val saltarTras: Int, val colores: Pair<Long, Long>,
)

data class OtraPantalla(val dispositivo: String, val equipo: String, val titulo: String, val desde: Long)
sealed interface Permiso {
    data object Ok : Permiso
    data class Limite(val limite: Int, val otras: List<OtraPantalla>) : Permiso
}

class ErrorApi(mensaje: String, val codigo: Int = 0) : IOException(mensaje)

/**
 * Habla con el servidor de Cinetream. La sesión es la misma cookie que usa la web («cinetream_sesion»):
 * se guarda en la tele y se manda en cada pedido (también al pedir los videos, para los títulos Plus).
 */
class Api(contexto: Context) {
    private val prefs: SharedPreferences = contexto.getSharedPreferences("cinetream", Context.MODE_PRIVATE)

    val servidor: String get() = (prefs.getString("servidor", null) ?: BuildConfig.SERVIDOR).trimEnd('/')
    fun cambiarServidor(direccion: String) = prefs.edit().putString("servidor", direccion.trim().trimEnd('/')).apply()

    /** Identificador de este equipo para el límite de pantallas. */
    val dispositivo: String by lazy {
        prefs.getString("dispositivo", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("dispositivo", it).apply() }
    }

    val cookie: String? get() = prefs.getString("sesion", null)?.let { "cinetream_sesion=$it" }
    fun salirLocal() = prefs.edit().remove("sesion").apply()

    /** Dirección absoluta para portadas y videos que vienen relativos («portadas/x.jpg», «videos/x.mp4», «r2/id»). */
    fun absoluta(ruta: String?): String? = when {
        ruta.isNullOrBlank() -> null
        ruta.startsWith("http://") || ruta.startsWith("https://") -> ruta
        else -> "$servidor/${ruta.trimStart('/')}"
    }

    private suspend fun pedir(metodo: String, ruta: String, cuerpo: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val c = URL("$servidor$ruta").openConnection() as HttpURLConnection
        try {
            c.requestMethod = metodo
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "CinetreamTV/${BuildConfig.VERSION_NAME} (Android TV)")
            cookie?.let { c.setRequestProperty("Cookie", it) }
            if (cuerpo != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(cuerpo.toString().toByteArray()) }
            }
            val codigo = c.responseCode
            // La sesión llega en una cookie: se guarda para los próximos pedidos
            c.headerFields["Set-Cookie"]?.forEach { linea ->
                Regex("cinetream_sesion=([^;]*)").find(linea)?.let { m ->
                    val valor = m.groupValues[1]
                    if (valor.isEmpty() || linea.contains("Max-Age=0")) prefs.edit().remove("sesion").apply()
                    else prefs.edit().putString("sesion", valor).apply()
                }
            }
            val texto = (if (codigo in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            val json = if (texto.isBlank()) JSONObject() else runCatching { JSONObject(texto) }.getOrElse { JSONObject() }
            if (codigo !in 200..299) throw ErrorApi(json.optString("error").ifBlank { "El servidor respondió $codigo" }, codigo)
            json
        } catch (e: ErrorApi) {
            throw e
        } catch (e: IOException) {
            throw ErrorApi("No se pudo conectar con Cinetream. Revisá internet.")
        } finally {
            c.disconnect()
        }
    }

    // ---------- Catálogo ----------
    suspend fun catalogo(): List<Pelicula> {
        val lista = pedir("GET", "/api/catalogo").optJSONArray("peliculas") ?: JSONArray()
        return (0 until lista.length()).map { pelicula(lista.getJSONObject(it)) }
    }

    private fun pelicula(o: JSONObject) = Pelicula(
        id = o.getString("id"),
        titulo = o.optString("titulo"),
        anio = o.optInt("anio"),
        duracionMin = o.optInt("duracionMin"),
        clasificacion = o.optString("clasificacion"),
        generos = o.optJSONArray("generos")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
        direccion = o.optString("direccion"),
        sinopsis = o.optString("sinopsis"),
        video = o.optString("video").takeIf { !o.isNull("video") && it.isNotBlank() },
        embed = o.optString("embed").takeIf { !o.isNull("embed") && it.isNotBlank() },
        portada = o.optString("portada").takeIf { !o.isNull("portada") && it.isNotBlank() },
        colores = colores(o.optJSONArray("colores")),
        destacada = o.optBoolean("destacada"),
        plus = o.optBoolean("plus"),
        bloqueada = o.optBoolean("bloqueada"),
        alta = o.optLong("alta"),
        sinVentanas = o.optBoolean("sinVentanas"),
    )

    private fun colores(a: JSONArray?): Pair<Long, Long> {
        fun hex(i: Int, defecto: Long) = a?.optString(i)?.removePrefix("#")?.toLongOrNull(16)?.let { 0xFF000000 or it } ?: defecto
        return hex(0, 0xFF1C2030) to hex(1, 0xFFFFB547)
    }

    // ---------- Cuenta ----------
    suspend fun yo(): Cuenta? = pedir("GET", "/api/cuenta/yo").optJSONObject("cuenta")?.let {
        Cuenta(
            email = it.optString("email"), nombre = it.optString("nombre"), planNombre = it.optString("planNombre"),
            plus = it.optBoolean("plus"), anuncios = it.optBoolean("anuncios"), pantallas = it.optInt("pantallas", 1),
            vence = if (it.isNull("vence")) null else it.optLong("vence"),
        )
    }

    /** Código de 6 letras que se escribe en el celular (activar.html) para entrar en la tele. */
    suspend fun codigoTV(): Pair<String, String> = pedir("GET", "/api/cuenta/tv/codigo").let { it.getString("codigo") to it.optString("url") }

    /** «esperando», «listo» (ya entró: queda la sesión guardada) o «vencido». */
    suspend fun estadoTV(codigo: String): String = pedir("GET", "/api/cuenta/tv/estado?codigo=$codigo").optString("estado")

    suspend fun salir() { runCatching { pedir("POST", "/api/cuenta/salir", JSONObject()) }; salirLocal() }

    // ---------- Publicidad (plan Gratis) ----------
    suspend fun anuncioPrevio(): Campana? {
        val lista = pedir("GET", "/api/anuncios").optJSONArray("campanas") ?: return null
        val previos = (0 until lista.length()).map { lista.getJSONObject(it) }.filter { it.optString("tipo") == "previo" }
        if (previos.isEmpty()) return null
        // Igual que en la web: al azar, según el peso de cada campaña
        val total = previos.sumOf { it.optInt("peso", 1).coerceAtLeast(1) }
        var tiro = (0 until total).random()
        val o = previos.first { tiro -= it.optInt("peso", 1).coerceAtLeast(1); tiro < 0 }
        return Campana(
            id = o.getString("id"), tipo = "previo", anunciante = o.optString("anunciante"), titulo = o.optString("titulo"),
            texto = o.optString("texto"), pieza = o.optString("pieza").takeIf { !o.isNull("pieza") && it.isNotBlank() },
            piezaTipo = o.optString("piezaTipo").takeIf { !o.isNull("piezaTipo") }, duracion = o.optInt("duracion", 6),
            saltarTras = o.optInt("saltarTras", 5), colores = colores(o.optJSONArray("colores")),
        )
    }

    suspend fun eventoAnuncio(id: String, tipo: String) {
        runCatching { pedir("POST", "/api/anuncios/evento", JSONObject().put("id", id).put("tipo", tipo)) }
    }

    // ---------- Reproducciones y límite de pantallas ----------
    suspend fun vista(id: String) { runCatching { pedir("POST", "/api/vista", JSONObject().put("id", id)) } }

    suspend fun pedirPantalla(titulo: String): Permiso {
        val r = runCatching {
            pedir("POST", "/api/pantallas/empezar", JSONObject().put("dispositivo", dispositivo).put("equipo", "Tele").put("titulo", titulo))
        }.getOrNull() ?: return Permiso.Ok // sin respuesta no se impide ver
        if (r.optBoolean("ok", true)) return Permiso.Ok
        val otras = r.optJSONArray("otras") ?: JSONArray()
        return Permiso.Limite(r.optInt("limite", 1), (0 until otras.length()).map {
            val o = otras.getJSONObject(it)
            OtraPantalla(o.optString("dispositivo"), o.optString("equipo"), o.optString("titulo"), o.optLong("desde"))
        })
    }

    suspend fun cortarPantalla(otro: String) { runCatching { pedir("POST", "/api/pantallas/cortar", JSONObject().put("dispositivo", otro)) } }

    /** false si otro equipo cortó esta pantalla o ya no hay lugar. */
    suspend fun latido(): Boolean = runCatching {
        pedir("POST", "/api/pantallas/latido", JSONObject().put("dispositivo", dispositivo)).optBoolean("seguir", true)
    }.getOrDefault(true)

    suspend fun terminarPantalla() { runCatching { pedir("POST", "/api/pantallas/terminar", JSONObject().put("dispositivo", dispositivo)) } }
}
