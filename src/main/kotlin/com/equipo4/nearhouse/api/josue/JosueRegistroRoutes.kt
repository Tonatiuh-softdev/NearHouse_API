package com.equipo4.nearhouse.api.josue

import com.equipo4.nearhouse.api.auth.JwtService
import com.equipo4.nearhouse.api.common.ValidacionException
import com.equipo4.nearhouse.api.usuarios.AuthResponse
import com.equipo4.nearhouse.api.usuarios.RegistroRequest
import com.equipo4.nearhouse.api.usuarios.UsuarioService
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import javax.sql.DataSource

/**
 * Registro de Josué: crea la cuenta solo con verificación por correo (sin SMS).
 *
 * Flujo: la app pide el código al correo (endpoint que ya existe), lo confirma y recibe
 * el comprobante. Con ese comprobante manda este registro. El teléfono se guarda, pero
 * queda marcado como NO verificado.
 */
@Serializable
data class JosueRegistroRequest(
    val correo: String,
    val contrasena: String,
    val nombre: String,
    val primerApellido: String,
    val segundoApellido: String? = null,
    /** Con código de país, por ejemplo "+523141234567". Se guarda sin verificar. */
    val telefono: String,
    /** Comprobante que entrega la API al confirmar el código del correo. */
    val comprobanteCorreo: String
)

private val REGEX_TELEFONO_JOSUE = Regex("^\\+?[0-9]{10,15}$")

fun Route.josueRegistroRoutes(
    usuarioService: UsuarioService,
    jwtService: JwtService,
    dataSource: DataSource
) {
    // POST /api/v1/josue/registro -> crea la cuenta y devuelve token + usuario (201)
    post("/josue/registro") {
        val req = call.receive<JosueRegistroRequest>()

        // 1. El correo debe estar confirmado con el código que llegó a la bandeja
        val correoFirmado = jwtService.obtenerCorreoDeComprobante(req.comprobanteCorreo)
            ?: throw ValidacionException(listOf("El comprobante de correo no es válido o ha expirado"))
        val correo = req.correo.trim().lowercase()
        if (correoFirmado != correo) {
            throw ValidacionException(listOf("El comprobante de correo no corresponde al correo ingresado"))
        }

        // 2. Teléfono: solo dígitos y +, con formato válido. No se verifica por SMS.
        val telefono = req.telefono.filter { it.isDigit() || it == '+' }
        if (!REGEX_TELEFONO_JOSUE.matches(telefono)) {
            throw ValidacionException(listOf("El teléfono no tiene un formato válido"))
        }

        // 3. Misma creación y validaciones que el registro normal (contraseña, duplicados, etc.).
        //    verificado = true marca el correo como confirmado.
        val respuesta: AuthResponse = usuarioService.registrar(
            RegistroRequest(
                correo = correo,
                contrasena = req.contrasena,
                nombre = req.nombre.trim(),
                primerApellido = req.primerApellido.trim(),
                segundoApellido = req.segundoApellido?.trim()?.takeIf { it.isNotEmpty() },
                telefono = telefono
            ),
            verificado = true
        )

        // 4. El servicio marca también el teléfono como verificado; aquí lo corregimos,
        //    porque no pasó por SMS.
        withContext(Dispatchers.IO) {
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "UPDATE usuario SET b_telefono_verificado_usuario = FALSE WHERE pke_id_usuario = ?"
                ).use { ps ->
                    ps.setInt(1, respuesta.usuario.id)
                    ps.executeUpdate()
                }
            }
        }

        call.respond(HttpStatusCode.Created, respuesta)
    }
}
