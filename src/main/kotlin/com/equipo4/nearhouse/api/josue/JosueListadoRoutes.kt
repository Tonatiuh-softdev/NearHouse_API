package com.equipo4.nearhouse.api.josue

import com.equipo4.nearhouse.api.auth.JwtService
import com.equipo4.nearhouse.api.common.usuarioId
import com.equipo4.nearhouse.api.common.usuarioIdOrNull
import com.equipo4.nearhouse.api.publicaciones.PublicacionRepository
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

/**
 * Listados de Josué: solo cuartos.
 * GET /api/v1/josue/publicaciones        -> cuartos publicados (home de la app)
 * GET /api/v1/josue/publicaciones/mias   -> cuartos del usuario con sesión
 */
fun Route.josueListadoRoutes(repositorio: PublicacionRepository) {
    authenticate(JwtService.AUTH_NAME, optional = true) {
        get("/josue/publicaciones") {
            val logueado = call.usuarioIdOrNull()
            call.respond(
                repositorio.listar(
                    soloPublicadas = true,
                    estado = null,
                    usuarioVendedorId = null,
                    usuarioLogueadoId = logueado,
                    excluirCuartos = false,
                    soloCuartos = true
                )
            )
        }
    }

    authenticate(JwtService.AUTH_NAME) {
        get("/josue/publicaciones/mias") {
            val id = call.usuarioId()
            call.respond(
                repositorio.listar(
                    soloPublicadas = false,
                    estado = null,
                    usuarioVendedorId = id,
                    usuarioLogueadoId = id,
                    excluirCuartos = false,
                    soloCuartos = true
                )
            )
        }
    }
}
