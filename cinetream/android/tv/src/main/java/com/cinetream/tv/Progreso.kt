package com.cinetream.tv

import android.content.Context
import org.json.JSONObject

/** Por dónde iba cada película (se guarda en la tele, como en la web). */
class Progreso(contexto: Context) {
    private val prefs = contexto.getSharedPreferences("progreso", Context.MODE_PRIVATE)

    data class Punto(val segundos: Long, val duracion: Long, val fecha: Long) {
        val fraccion get() = if (duracion > 0) segundos.toFloat() / duracion else 0f
        /** Empezada y sin terminar: va a «Seguir viendo». */
        val enCurso get() = segundos > 30 && duracion > 0 && segundos < duracion - 60
    }

    fun de(id: String): Punto? = prefs.getString(id, null)?.let {
        val o = JSONObject(it)
        Punto(o.optLong("t"), o.optLong("d"), o.optLong("f"))
    }

    fun guardar(id: String, segundos: Long, duracion: Long) {
        if (duracion <= 0) return
        prefs.edit().putString(id, JSONObject().put("t", segundos).put("d", duracion).put("f", System.currentTimeMillis()).toString()).apply()
    }

    /** Ids de las películas empezadas, de la más reciente a la más vieja. */
    fun enCurso(): List<String> = prefs.all.keys.mapNotNull { id -> de(id)?.takeIf { it.enCurso }?.let { id to it.fecha } }
        .sortedByDescending { it.second }.map { it.first }

    fun borrarTodo() = prefs.edit().clear().apply()
}
