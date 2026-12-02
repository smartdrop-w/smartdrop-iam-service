# smartdrop-iam-service

[![CI](https://github.com/smartdrop-w/smartdrop-iam-service/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/smartdrop-w/smartdrop-iam-service/actions/workflows/ci.yml)

> **SmartDrop - IoT Liquid Monitoring & Quality Management**  
> *UPC - Fundamentos de Arquitectura de Software (1ASI0657, 2026-20)*  
> *Autor Responsable:* **Eslander Celis Berrospi**

---

## Descripción General

Microservicio de identidad, acceso y perfiles de SmartDrop. Gestiona registro, inicio de sesión con soporte 2FA, emisión y rotación de tokens JWT, lista de revocación, protección contra fuerza bruta, roles y perfiles de usuario.

## Resumen Técnico

| Dato | Valor |
| --- | --- |
| Puerto | `8081` |
| Base de datos | `drop_iam_db` (TiDB Cloud Serverless / MySQL 8; perfil `dev` usa H2 en memoria) |
| Stack | Java 21, Spring Boot, Arquitectura Hexagonal / DDD |
| Patrones aplicados | Repository Adapter (`UserRepositoryAdapter`, `RoleRepositoryAdapter`, `ProfileRepositoryAdapter`), `JwtTokenService` (HS256), `TokenBlacklistService`, `LoginProtectionService`, `IamDataInitializer` |
| Health Probe | `GET /api/v1/health` |
| Swagger UI / OpenAPI | `/swagger-ui/index.html` y `/v3/api-docs` |

## Endpoints Principales

- `POST /api/iam/auth/register`, `login`, `refresh`, `logout`, `forgot-password`, `reset-password`, `validate-token`
- `POST /api/iam/auth/2fa/enable`, `verify`, `resend`, `disable` y `GET /api/iam/auth/2fa/status/{email}`
- `GET /api/iam/auth/users`, `POST /api/iam/auth/assign-role`, `revoke-role`, `PUT /api/iam/auth/change-password`, `change-name`
- `GET /api/iam/auth/security-events` y `GET /api/iam/auth/security-events/user/{userId}`
- `/api/v1/iam/roles` (gestión de roles) y `/api/v1/profiles` (perfiles y preferencias)

## Variables de Entorno

- `SPRING_PROFILES_ACTIVE`: `dev` (H2 en memoria, por defecto) o `mysql` (TiDB Cloud / MySQL 8).
- `SERVER_PORT` / `PORT`: puerto HTTP del servicio (por defecto `8081`).
- `DATABASE_HOST`, `DATABASE_PORT`, `DATABASE_USER`, `DATABASE_PASSWORD`, `DATABASE_USE_SSL`, `JPA_DDL_AUTO`: conexión a MySQL / TiDB Cloud.
- `JWT_SECRET`: clave HMAC-SHA256 para firmar tokens JWT (respaldo en `authorization.jwt.secret`).
- `SMARTDROP_AUTH_SANDBOX_RESET`: booleano (`false` en producción) que controla si `/forgot-password` expone el `resetToken` para pruebas sandbox.

## Ejecución Local, Docker y Pruebas

```powershell
# 1. Arranque local con perfil dev (H2 en memoria)
./mvnw spring-boot:run

# 2. Pruebas unitarias y de integración
./mvnw -B test

# 3. Construcción de imagen Docker
docker build -t smartdrop-iam-service:v1.2.0 .
```

## Decisiones Arquitectónicas y Desviaciones (v1.2)

- Firma JWT explícita con algoritmo `HS256` (`Keys.hmacShaKeyFor`) alimentada por variable de entorno `JWT_SECRET`.
- `LoginProtectionService` aplica ventana de bloqueo de 5 minutos ante intentos fallidos repetidos y `TokenBlacklistService` mantiene tokens revocados en memoria (extensible a Redis sin bloquear la VM si Redis no está levantado).
- `resetToken` con expiración de 10 minutos y flag `smartdrop.auth.sandbox-reset=false` por defecto en producción para no filtrar credenciales en `/forgot-password`.
- `IamDataInitializer` idempotente para asegurar cuentas y roles base sin duplicados al reiniciar el contenedor en TiDB Cloud.
