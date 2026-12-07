# Preparar OSRM para Argentina

El servicio de distancias usa OSRM con datos de OpenStreetMap. El primer armado descarga el extracto de Argentina y genera los datos de ruteo; requiere varios GB de espacio, memoria disponible y tiempo de procesamiento. Los archivos quedan en `osrm-data/`, excluidos de Git. Es necesario tener Docker y Compose funcionando para el usuario de la terminal.

Desde Bash, en la raiz del repositorio:

```bash
mkdir -p osrm-data
curl --fail --location https://download.geofabrik.de/south-america/argentina-latest.osm.pbf \
  -o osrm-data/argentina-latest.osm.pbf
docker run --rm -t -v "$PWD/osrm-data:/data" ghcr.io/project-osrm/osrm-backend:latest \
  osrm-extract -t 1 -p /opt/car.lua /data/argentina-latest.osm.pbf
docker run --rm -t -v "$PWD/osrm-data:/data" ghcr.io/project-osrm/osrm-backend:latest \
  osrm-contract -t 1 /data/argentina-latest.osrm
```

Desde PowerShell, en la raiz del repositorio:

```powershell
New-Item -ItemType Directory -Force osrm-data
Invoke-WebRequest https://download.geofabrik.de/south-america/argentina-latest.osm.pbf -OutFile osrm-data/argentina-latest.osm.pbf
docker run --rm -t -v "${PWD}/osrm-data:/data" ghcr.io/project-osrm/osrm-backend:latest osrm-extract -t 1 -p /opt/car.lua /data/argentina-latest.osm.pbf
docker run --rm -t -v "${PWD}/osrm-data:/data" ghcr.io/project-osrm/osrm-backend:latest osrm-contract -t 1 /data/argentina-latest.osrm
```

Ejecuta los pasos en orden y continua solo si cada comando termina correctamente. `-t 1` limita el procesamiento a un hilo, pero no garantiza que alcance la memoria. Si `osrm-contract` informa archivos `.osrm.ebg` o `.osrm.ebg_nodes` faltantes, revisa el error anterior de `osrm-extract` y repite la extraccion antes de volver a ejecutar `osrm-contract`. La mera existencia de algunos archivos en `osrm-data/` no confirma que el procesamiento termino.

Cuando termine el procesamiento, `docker compose --profile distance up --build` inicia OSRM en `localhost:5000`; `debate-service` lo consume internamente en `http://osrm:5000`. El servicio se puede consultar directamente:

```text
http://localhost:5000/route/v1/driving/-64.18105,-31.4135;-64.183300,-31.416700?overview=false
```

OSRM recibe cada punto como `longitud,latitud`; `distance` se expresa en metros y `duration` en segundos. El endpoint del backend sigue siendo `GET /api/v1/distance` con los cuatro parametros de latitud y longitud. Google Places solo se conserva para autorizar lugares externos; no participa del calculo de rutas.

En equipos Apple Silicon, puede ser necesario agregar `--platform=linux/arm64` a los comandos `docker run`. Actualiza el extracto de Geofabrik y vuelve a ejecutar `osrm-extract` y `osrm-contract` para refrescar los datos.
