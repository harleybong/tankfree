package app.tankfree

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Leitura defensiva do estado guardado por versões anteriores.
 *
 * SharedPreferences.getString e afins lançam ClassCastException
 * quando a chave existe com outro tipo. Ler pelo mapa e conferir
 * o tipo transforma estado antigo ou danificado em padrão seguro,
 * em vez de queda na abertura.
 */
internal fun SharedPreferences.safeString(
    key: String,
    default: String?,
): String? = try {
    (all[key] as? String) ?: default
} catch (_: Throwable) {
    default
}

internal fun SharedPreferences.safeBoolean(
    key: String,
    default: Boolean,
): Boolean = try {
    (all[key] as? Boolean) ?: default
} catch (_: Throwable) {
    default
}

internal fun SharedPreferences.safeLong(
    key: String,
    default: Long,
): Long = try {
    (all[key] as? Number)?.toLong() ?: default
} catch (_: Throwable) {
    default
}

/**
 * Só objetos utilizáveis sobrevivem à leitura da biblioteca e dos
 * backups. Item de outro tipo, sem o campo essencial ou em lista
 * gigante de versão antiga é descartado na fronteira, nunca no
 * desenho da tela nem no meio de uma gravação.
 */
internal fun JSONArray.sanitizedObjects(
    maxItems: Int,
    requiredArrayField: String? = null,
    requiredStringField: String? = null,
): JSONArray {
    val out = JSONArray()
    val limit = minOf(length(), maxItems.coerceAtLeast(0))
    for (i in 0 until limit) {
        val item = opt(i) as? JSONObject ?: continue
        if (requiredArrayField != null &&
            item.optJSONArray(requiredArrayField) == null
        ) {
            continue
        }
        if (requiredStringField != null &&
            item.optString(requiredStringField, "").isBlank()
        ) {
            continue
        }
        out.put(item)
    }
    return out
}
