package com.equipo4.nearhouse.api.josue

import com.equipo4.nearhouse.api.auth.JwtService
import com.equipo4.nearhouse.api.auth.Roles
import com.equipo4.nearhouse.api.common.CuerpoInvalidoException
import com.equipo4.nearhouse.api.common.LimiteAnunciosException
import com.equipo4.nearhouse.api.common.NoEncontradoException
import com.equipo4.nearhouse.api.common.PlanRequeridoException
import com.equipo4.nearhouse.api.common.ProhibidoException
import com.equipo4.nearhouse.api.common.ValidacionException
import com.equipo4.nearhouse.api.common.usuarioId
import com.equipo4.nearhouse.api.publicaciones.FotoNueva
import com.equipo4.nearhouse.api.publicaciones.MAX_FOTOS_ANUNCIO
import com.equipo4.nearhouse.api.publicaciones.PublicacionCreadaResponse
import com.equipo4.nearhouse.api.publicaciones.PublicacionNueva
import com.equipo4.nearhouse.api.publicaciones.PublicacionRepository
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.application.ApplicationCall
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Endpoints de Josué: publicar CUARTOS en renta.
 *
 * Reutiliza el repositorio de publicaciones que ya funciona (guardar, validar plan, colonia, fotos).
 * No modifica ninguna ruta existente: la única línea fuera de esta carpeta es el registro en Routing.kt.
 *
 * Contrato (multipart/form-data):
 *   - "datos": JSON con [CuartoRequest]
 *   - "fotos": de 1 a 20 archivos JPEG, PNG o WebP (máx. 2 MB c/u); la primera es la portada
 */
const val TIPO_CUARTO = "CUARTO"

@Serializable
data class CuartoRequest(
    val titulo: String,
    val descripcion: String,
    val reglas: String? = null,
    val precio: Long,
    val modalidad: String = "Renta",
    val calle: String,
    val numero: String,
    val colonia: String,
    val codigoPostal: String? = null,
    val latitud: Double,
    val longitud: Double,
    /** Un cuarto no pide superficie en la app. Si no llega, la base exige > 0 y se guarda 1. */
    val superficie: Int? = null,
    val mascotas: Boolean = false,
    val elevador: Boolean = false
)

private val jsonCuartos = Json { ignoreUnknownKeys = true }

private const val MAX_TITULO = 60
private const val MIN_DESCRIPCION = 30
private const val MAX_DESCRIPCION = 1000
private const val MAX_REGLAS = 300
private const val MAX_PRECIO = 999_999_999L
private const val MAX_CALLE = 120
private const val MAX_NUMERO = 20
private const val COLONIA_PERMITIDA = "Santiago"
private const val MAX_FOTO_BYTES = 2 * 1024 * 1024
private val REGEX_CODIGO_POSTAL = Regex("^[0-9]{5}$")
private val FIRMA_PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
private val FIRMA_RIFF = "RIFF".toByteArray()
private val FIRMA_WEBP = "WEBP".toByteArray()
private val ROLES_ADMIN = setOf(Roles.ADMINISTRADOR, Roles.SUPER_ADMINISTRADOR)

fun Route.josuePublicacionRoutes(repositorio: PublicacionRepository) {
    authenticate(JwtService.AUTH_NAME) {
        // POST /api/v1/josue/publicaciones -> crea un cuarto en renta (queda EN_REVISION)
        post("/josue/publicaciones") {
            val usuarioId = call.usuarioId()
            val (datos, fotos) = call.recibirCuarto()
            call.respond(HttpStatusCode.Created, crearCuarto(repositorio, usuarioId, datos, fotos))
        }
    }
}

private suspend fun crearCuarto(
    repositorio: PublicacionRepository,
    usuarioId: Int,
    datosJson: String?,
    fotos: List<ByteArray>
): PublicacionCreadaResponse {
    // Mismas reglas de cuenta, plan y cupo que la publicación normal
    val estado = repositorio.estadoPublicador(usuarioId)
        ?: throw NoEncontradoException("Usuario no encontrado")
    if (!estado.cuentaActiva) throw ProhibidoException("Tu cuenta no está activa")
    if (estado.rol !in ROLES_ADMIN && (estado.rol != Roles.VENDEDOR || !estado.planVigente)) {
        throw PlanRequeridoException()
    }
    val limite = estado.limite
    if (estado.rol !in ROLES_ADMIN && limite != null && estado.activas >= limite) {
        throw LimiteAnunciosException(
            "Tu plan permite $limite ${if (limite == 1) "anuncio activo" else "anuncios activos"}. " +
                "Pausa o elimina uno, o cambia a un plan con más anuncios."
        )
    }

    val req = leerCuarto(datosJson)
    val errores = mutableListOf<String>()
    val publicacion = validarCuarto(req, errores)
    val fotosValidas = validarFotos(fotos, errores)
    if (errores.isNotEmpty()) throw ValidacionException(errores)

    val creada = repositorio.crear(usuarioId, publicacion, fotosValidas)
    // Sin verificación de administrador: el cuarto pasa directo a PUBLICADA y aparece en el home.
    repositorio.revisar(creada.id, usuarioId, "PUBLICADA", null)
    return creada.copy(estado = "PUBLICADA")
}

private fun leerCuarto(datosJson: String?): CuartoRequest {
    if (datosJson.isNullOrBlank()) throw CuerpoInvalidoException()
    return try {
        jsonCuartos.decodeFromString<CuartoRequest>(datosJson)
    } catch (e: IllegalArgumentException) {
        throw CuerpoInvalidoException()
    }
}

private fun validarCuarto(req: CuartoRequest, errores: MutableList<String>): PublicacionNueva {
    val titulo = req.titulo.trim()
    if (titulo.isEmpty() || titulo.length > MAX_TITULO) {
        errores += "El título debe tener entre 1 y $MAX_TITULO caracteres"
    }

    val descripcion = req.descripcion.trim()
    if (descripcion.length !in MIN_DESCRIPCION..MAX_DESCRIPCION) {
        errores += "La descripción debe tener entre $MIN_DESCRIPCION y $MAX_DESCRIPCION caracteres"
    }

    val reglas = req.reglas?.trim()?.takeIf { it.isNotEmpty() }
    if (reglas != null && reglas.length > MAX_REGLAS) {
        errores += "Las reglas no pueden pasar de $MAX_REGLAS caracteres"
    }

    if (req.precio !in 1L..MAX_PRECIO) {
        errores += "El precio debe ser mayor que 0 y menor a 1,000,000,000"
    }

    val modalidad = when (req.modalidad.trim().lowercase()) {
        "renta" -> "Renta"
        else -> {
            errores += "Los cuartos solo se pueden publicar en Renta"
            "Renta"
        }
    }

    val calle = req.calle.trim()
    if (calle.isEmpty() || calle.length > MAX_CALLE) errores += "La calle es obligatoria (máximo $MAX_CALLE caracteres)"

    val numero = req.numero.trim()
    if (numero.isEmpty() || numero.length > MAX_NUMERO) errores += "El número es obligatorio (máximo $MAX_NUMERO caracteres)"

    val colonia = req.colonia.trim()
    if (!colonia.equals(COLONIA_PERMITIDA, ignoreCase = true)) {
        errores += "Solo se pueden publicar cuartos en la colonia $COLONIA_PERMITIDA"
    }

    val codigoPostal = req.codigoPostal?.trim()?.takeIf { it.isNotEmpty() }
    if (codigoPostal != null && !REGEX_CODIGO_POSTAL.matches(codigoPostal)) {
        errores += "El código postal debe tener 5 dígitos"
    }

    if (req.latitud !in -90.0..90.0 || req.longitud !in -180.0..180.0) {
        errores += "La ubicación no es válida"
    }

    val superficie = req.superficie ?: 1
    if (superficie !in 1..9_999_999) errores += "La superficie debe ser mayor que 0"

    return PublicacionNueva(
        modalidad = modalidad,
        tipo = TIPO_CUARTO,
        titulo = titulo,
        descripcion = descripcion,
        reglas = reglas,
        precio = req.precio,
        calle = calle,
        numero = numero,
        colonia = COLONIA_PERMITIDA,
        codigoPostal = codigoPostal,
        latitud = req.latitud,
        longitud = req.longitud,
        superficie = superficie,
        inmueble = null,   // un cuarto no tiene recámaras, baños ni cajones
        usoSuelo = null
    )
}

private fun validarFotos(fotos: List<ByteArray>, errores: MutableList<String>): List<FotoNueva> {
    if (fotos.isEmpty()) {
        errores += "Agrega al menos 1 foto"
        return emptyList()
    }
    if (fotos.size > MAX_FOTOS_ANUNCIO) {
        errores += "Máximo $MAX_FOTOS_ANUNCIO fotos por anuncio"
        return emptyList()
    }
    return fotos.mapIndexedNotNull { i, bytes ->
        val n = i + 1
        when {
            bytes.isEmpty() -> {
                errores += "La foto $n está vacía"
                null
            }
            bytes.size > MAX_FOTO_BYTES -> {
                errores += "La foto $n pesa más de 2 MB"
                null
            }
            else -> {
                val tipo = detectarTipoImagen(bytes)
                if (tipo == null) {
                    errores += "La foto $n debe ser JPEG, PNG o WebP"
                    null
                } else {
                    FotoNueva(bytes, tipo)
                }
            }
        }
    }
}

private fun detectarTipoImagen(b: ByteArray): String? = when {
    b.size >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte() -> "image/jpeg"
    b.size >= 8 && coincide(b, 0, FIRMA_PNG) -> "image/png"
    b.size >= 12 && coincide(b, 0, FIRMA_RIFF) && coincide(b, 8, FIRMA_WEBP) -> "image/webp"
    else -> null
}

private fun coincide(b: ByteArray, desde: Int, firma: ByteArray): Boolean =
    firma.indices.all { b[desde + it] == firma[it] }

private suspend fun ApplicationCall.recibirCuarto(): Pair<String?, List<ByteArray>> {
    var datos: String? = null
    val fotos = mutableListOf<ByteArray>()
    receiveMultipart().forEachPart { part ->
        when (part) {
            is PartData.FormItem -> if (part.name == "datos") datos = part.value
            is PartData.FileItem ->
                if (part.name == "fotos" && fotos.size <= MAX_FOTOS_ANUNCIO) {
                    fotos += part.provider().readRemaining().readByteArray()
                }
            else -> Unit
        }
        part.dispose()
    }
    return datos to fotos
}