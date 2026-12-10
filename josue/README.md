# Josué: endpoints de cuartos

Carpeta con lo que se agregó a la API para publicar **cuartos en renta**.
Todo lo demás de la API queda igual; reutiliza el repositorio de publicaciones que ya funciona.

## Archivos
- `src/main/kotlin/.../api/josue/JosuePublicacionRoutes.kt`: endpoint nuevo.
- `josue/19_cuartos_tipo.sql`: migración de base de datos (ejecutar una vez).
- `src/main/kotlin/.../api/plugins/Routing.kt`: única línea agregada fuera de `josue`, para registrar la ruta.

## Pasos
1. Ejecutar `josue/19_cuartos_tipo.sql` en la base de datos de Railway.
2. Compilar y desplegar la API.

## Endpoint
`POST /api/v1/josue/publicaciones` (con token JWT)

Multipart/form-data:
- `datos`: JSON con `titulo`, `descripcion`, `reglas` (opcional), `precio`, `modalidad` ("Renta"), `calle`, `numero`, `colonia`, `codigoPostal` (opcional), `latitud`, `longitud`, `superficie` (opcional), `mascotas`, `elevador`.
- `fotos`: 1 a 20 archivos JPEG, PNG o WebP (máx. 2 MB c/u).

Responde `201` con `{ id, titulo, estado, fotos }`. El anuncio queda `EN_REVISION`.

## Errores
- `400`: datos o fotos no válidos (lista de errores en `detalles`).
- `403`: cuenta inactiva, sin plan vigente (`PLAN_REQUERIDO`) o sin cupo (`LIMITE_ANUNCIOS`).
- `401`: token inválido.

## Pendientes
- La app todavía envía a `POST /api/v1/publicaciones` en JSON. Hay que cambiarla para que envíe este endpoint en multipart (`datos` + `fotos`).
- Las pantallas que leen publicaciones (`GET`) deben reconocer `tipo = CUARTO`.
