# cowork-rag-poc

PoC de RAG y evaluación sobre la documentación interna de Nubetec, orquestada con Spring AI. El contrato está en [`design/PLAN.md`](design/PLAN.md).

Artifact Maven: `cowork-rag-poc`. Paquete Java: `es.clavei.coworkrag`. Versión de la imagen: `0.1.0-SNAPSHOT`.

## Requisitos

- Windows 11 con Docker Desktop.
- 4 GB de RAM libres para la API y Postgres.
- Un archivo `.env` (no se versiona) a partir de `.env.example`.

## Desarrollo

```powershell
Set-Location 'C:\Users\Usuario\Desktop\BSG\clavei-rag-springai'
Copy-Item .env.example .env
docker compose up -d --wait api
```

`API_KEY` vacía deja `/api/**` sin protección. Tests: `docker compose run --rm test`. Parar: `docker compose down`. El volumen `pgdata` es el de desarrollo; no lo borres con `down -v` si quieres conservar los vectores.

## Instalación en servidor

S6: no hay registro remoto. Se etiqueta la imagen en la máquina y Compose la usa **sin construir**. S7: basta una API key técnica en la cabecera `X-API-Key`.

### 1. Configurar `.env`

```powershell
Copy-Item .env.example .env
```

Obligatorio en servidor: `API_KEY` con un valor no vacío. Para comprobar la instalación sin un proveedor real:

```
SPRING_PROFILES_ACTIVE=fake
API_KEY=cambia-esta-clave
```

Para Gemini, `SPRING_PROFILES_ACTIVE=gemini`, `SIMILARITY_THRESHOLD=0.58` y `GEMINI_API_KEY`. OpenAI y Ollama quedan fuera de esta PoC (véase `design/architecture-notes.md`).

### 2. Construir y etiquetar la imagen

```powershell
docker build -t cowork-rag-poc:0.1.0-SNAPSHOT -t cowork-rag-poc:latest .
```

### 3. Arrancar

Si el compose de desarrollo tiene el puerto 8080, párarlo antes: `docker compose stop api`. Postgres **no** se publica; solo la API.

```powershell
docker compose -f compose.server.yaml up -d --wait api
```

Compose exige `API_KEY`. El volumen es `pgdata_server` (distinto de `pgdata`).

### 4. Salud

```powershell
curl.exe -s http://localhost:8080/actuator/health
```

Debe responder 200 sin `X-API-Key`. Swagger: `http://localhost:8080/swagger-ui.html`.

### 5. Primera ingesta y una pregunta

```powershell
curl.exe -s -f -X POST -H "X-API-Key: cambia-esta-clave" "http://localhost:8080/api/v1/ingest?force=false"
curl.exe -s -X POST -H "Content-Type: application/json" -H "X-API-Key: cambia-esta-clave" --data-binary "@ask.json" http://localhost:8080/api/v1/ask
```

Sin cabecera, `POST /api/v1/ask` responde 401.

### 6. Actualizar la versión

Construir de nuevo con la etiqueta nueva (o la misma `0.1.0-SNAPSHOT`), sustituir `image:` en `compose.server.yaml` si cambia, y:

```powershell
docker compose -f compose.server.yaml up -d --wait api
```

Los datos siguen en `pgdata_server`.

### 7. Copia de seguridad del volumen

El nombre completo depende del proyecto de Compose (por defecto, el de la carpeta). Ejemplo:

```powershell
docker run --rm -v clavei-rag-springai_pgdata_server:/data -v ${PWD}:/backup busybox tar czf /backup/pgdata-server.tgz -C /data .
```

Restaurar: extraer el tar sobre el mismo volumen con el stack parado.
