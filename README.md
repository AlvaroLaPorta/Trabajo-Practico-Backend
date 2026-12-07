# Plataforma de debates

Backend grupal desarrollado para la materia Backend de Ingeniería en Sistemas de Información (UTN FRC). Permite organizar debates presenciales y virtuales, gestionar participantes y mediadores, abrir votaciones y consultar resultados.

**Stack:** Java 17 · Spring Boot · Spring Cloud Gateway · PostgreSQL · Redis · Keycloak · Quartz · Docker Compose.

## Arquitectura

| Componente | Responsabilidad |
| --- | --- |
| API Gateway | Entrada a la API REST, validación de acceso y límite de solicitudes. |
| User Service | Perfiles, estados de cuenta, reputación y sanciones. |
| Debate Service | Creación y programación, inscripción, mediadores y ciclo de vida. |
| Voting Service | Sesiones, votos, resultados y calificaciones. |

Cada servicio de negocio tiene su propio esquema en PostgreSQL. Keycloak emite tokens y administra roles; Redis se usa para limitar solicitudes y consultar estados de cuenta. Quartz programa cambios de estado. Los servicios se comunican por HTTP y usan eventos persistidos con reintentos en flujos como resultados y sanciones.

## Demo local

Requisitos: Docker con Docker Compose y puertos 8080 y 8180 libres. Desde la raíz:

```bash
cp -n .env.example .env
docker compose up -d --build
docker compose ps
```

Esperá a que los servicios estén saludables. La primera compilación puede tardar varios minutos. En un volumen nuevo, Compose inicializa PostgreSQL y el realm local de Keycloak.

```bash
curl -i http://localhost:8080/actuator/health
curl -i http://localhost:8080/api/v1/categories
```

- [Swagger UI local](http://localhost:8080/swagger-ui.html) permite explorar las API de User, Debate y Voting.
- Importá la [colección](postman/collections/debate-platform.postman_collection.json) y el [entorno](postman/environments/local.postman_environment.json) de Postman. El [recorrido guiado](postman/README.md) cubre autenticación, creación del debate, inscripción, asignación de mediador y votación.
- La programación y el recuento dependen del reloj de la demo; el recorrido indica las esperas. Para una primera revisión rápida, basta con consultar categorías y mostrar un pedido autenticado en Postman.

**Solo desarrollo:** el entorno y el realm incluyen cuentas ficticias y contraseñas conocidas para la demo local. Los puertos publicados escuchan solo en la máquina local. No expongas esta configuración a internet ni reutilices sus credenciales. Nunca subas un `.env` real, volcados de bases o un entorno de Postman con tokens guardados.

## Pruebas

Con JDK 17 y Maven instalados:

```bash
mvn test
mvn -f api-gateway/pom.xml test
mvn verify
```

El Gateway tiene su propio POM. La integración completa usa PostgreSQL embebido y necesita Docker para levantar un Redis temporal. Para detener la demo: `docker compose down` (conserva el volumen).

## Más documentación

- [Diseño, estados y estructura del código](docs/README.md)
- [Inicialización y migraciones de PostgreSQL](database/README.md)
- [OSRM local](docs/osrm-local.md), opcional. Google Places también es opcional y requiere una clave propia en `.env`.

Esta es una copia para portfolio de un trabajo de equipo. No incluye la consigna ni la rúbrica de la materia.
