# Demostracion de rutas OSRM en Cordoba

Guia para mostrar que `debate-service` calcula una ruta vial dentro de Cordoba usando OSRM local y datos de OpenStreetMap. La prueba compara la respuesta directa de OSRM con la respuesta del backend a traves del API Gateway.

## Que vas a mostrar

1. OSRM recibe dos coordenadas de Cordoba y devuelve distancia en metros y duracion en segundos.
2. El backend consulta ese mismo OSRM y devuelve kilometros y duracion legible en `/api/v1/distance`.
3. Como ejemplo del lugar del debate, la plaza cargada para la demo es Plaza San Martin, en el centro de Cordoba.

La creacion del debate guarda el lugar seleccionado; el calculo de ruta se demuestra con el endpoint de distancia. Son operaciones separadas.

## Requisitos

- Docker y Docker Compose iniciados y accesibles desde la terminal.
- Postman, si vas a mostrar la llamada desde la interfaz.
- Varios GB de espacio, memoria disponible y conexion a Internet para preparar el mapa de Argentina la primera vez.

## 1. Preparar los datos de OSRM una sola vez

Segui la [preparacion de OSRM](osrm-local.md), con instrucciones para Bash y PowerShell. Descarga, extraccion y procesamiento deben terminar correctamente; la existencia de archivos parciales no confirma que los datos esten listos. OSRM conserva los archivos generados en `osrm-data/`, que no se suben a Git.

## 2. Configurar y levantar el backend

Si todavia no tenes `.env`, crea uno desde la plantilla. En Bash:

```bash
if [ ! -f .env ]; then cp env.example .env; fi
```

En PowerShell:

```powershell
Copy-Item env.example .env
```

Si ya tenes `.env`, conservalo y verifica que sus secretos de servicios coincidan con los valores del realm local en `docker/keycloak/realm-cordoba-debates.json`.

Levanta los contenedores:

```powershell
docker compose up -d --build
docker compose ps
```

OSRM se publica localmente en el puerto 5000 y `debate-service` lo consulta dentro de Docker como `http://osrm:5000`. Para mirar su inicio:

```powershell
docker compose logs --tail 40 osrm
```

## 3. Probar OSRM directamente

El punto de origen es una coordenada del centro de Cordoba y el destino es la plaza de la demo. En el protocolo de OSRM cada coordenada va como `longitud,latitud`. En Bash:

```bash
curl --fail 'http://localhost:5000/route/v1/driving/-64.18105,-31.4135;-64.183300,-31.416700?overview=false'
```

En PowerShell:

```powershell
$osrmUrl = 'http://localhost:5000/route/v1/driving/-64.18105,-31.4135;-64.183300,-31.416700?overview=false'
$osrm = Invoke-RestMethod -Uri $osrmUrl
$osrm.code
$osrm.routes[0].distance
$osrm.routes[0].duration
```

La respuesta esperada tiene `code` igual a `Ok`, una `distance` en metros y una `duration` en segundos. Los numeros exactos dependen de los datos viales descargados.

## 4. Probar la integracion desde el backend

El endpoint acepta latitud y longitud como parametros separados. En Bash:

```bash
curl --fail 'http://localhost:8080/api/v1/distance?originLatitude=-31.4135&originLongitude=-64.18105&destinationLatitude=-31.416700&destinationLongitude=-64.183300'
```

En PowerShell:

```powershell
$apiUrl = 'http://localhost:8080/api/v1/distance?originLatitude=-31.4135&originLongitude=-64.18105&destinationLatitude=-31.416700&destinationLongitude=-64.183300'
Invoke-RestMethod -Uri $apiUrl | ConvertTo-Json -Depth 5
```

Debe responder un JSON que incluya los campos `origen`, `destino`, `kilometros` y `duracionTexto`.

El valor `kilometros` del ejemplo es ilustrativo; la API debe devolver el valor calculado. Para explicar la conversion, compara `kilometros` con `distance / 1000` de OSRM y `duracionTexto` con la duracion de OSRM convertida de segundos a minutos u horas.

## 5. Mostrarlo en Postman

Importa:

- `postman/collections/debate-platform.postman_collection.json`
- `postman/environments/local.postman_environment.json`

Selecciona el entorno **Debate Platform - Local** y ejecuta **Ruta con OSRM**, en la carpeta **3. Preparación**. Esa solicitud ya usa el origen del centro y Plaza San Martin como destino. Es un `GET` publico, asi que no necesita token.

Para la presentacion, muestra primero la respuesta directa en el paso 3 y luego la respuesta de Postman en este paso. Asi se ve que el backend consume OSRM y transforma su respuesta.

## 6. Opcional: mostrar el debate en la plaza

La base local trae Plaza San Martin con el ID `00000000-0000-0000-0000-000000000001` y la categoria local con ID `1`. En la coleccion Postman, ejecuta los tokens y provisiona los perfiles, habilita al mediador como administrador y configura su disponibilidad; luego ejecuta **Crear debate presencial casual**. El request usa esa plaza y programa el debate con mas de una hora de anticipacion. Finalmente, **Consultar asignación del mediador** muestra el detalle y el lugar asociado. Consulta el [recorrido de Postman](../postman/README.md) para continuar.

Este paso demuestra la seleccion de una plaza local para el debate. La llamada `/api/v1/distance` es la que demuestra el calculo de ruta.

## Si algo falla

- **OSRM reinicia o no responde en el puerto 5000:** revisa que la extraccion y el procesamiento hayan terminado sin errores; mira `docker compose logs --tail 100 osrm`. Si faltan archivos `.osrm.ebg` o `.osrm.ebg_nodes`, consulta la [guia de preparacion](osrm-local.md).
- **El backend devuelve 503:** comprueba que `osrm` este en estado `Up` con `docker compose ps`, y revisa `docker compose logs --tail 100 debate-service osrm`.
- **La ruta devuelve `NoRoute`:** confirma que el mapa de Argentina se proceso correctamente y que las coordenadas esten dentro de la zona cubierta.
- **Keycloak o las llamadas internas no arrancan:** revisa los valores de `.env` contra `docker/keycloak/realm-cordoba-debates.json`; la plantilla `env.example` corresponde al realm versionado.

Al terminar, puedes parar los servicios sin borrar la base local con `docker compose down`.
