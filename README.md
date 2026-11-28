# cowork-rag-poc

PoC de RAG y evaluación sobre la documentación interna de Nubetec, orquestada con Spring AI. El contrato está en [`design/PLAN.md`](design/PLAN.md). La arquitectura medida está en [`ARCHITECTURE.md`](ARCHITECTURE.md).

Artifact Maven: `cowork-rag-poc`. Paquete Java: `es.clavei.coworkrag`. Versión de la imagen: `0.1.0-SNAPSHOT`.

## Resultados medidos

Cifras leídas de `eval/results/`. No se han vuelto a evaluar en esta fase.

Perfil **Gemini** (`gemini-3.5-flash-lite`, embeddings `gemini-embedding-001` 768, umbral 0.58, `answer_v3`, juez `gemini-3.8-flash`, 3 repeticiones):

| Conjunto | Hit@5 | MRR | Respuestas | Fidelidad | Informe |
|---|---|---|---|---|---|
| `main` | 13/13 | 1.0 | 45/45 | **0.963** | [`faithfulness-vector-v3.json`](eval/results/faithfulness-vector-v3.json) |
| `lexical` | 9/9 | 1.0 | 27/27 | **0.944** | [`lexical-faithfulness-vector-v3.json`](eval/results/lexical-faithfulness-vector-v3.json) |
| `conditions` | 8/8 | 1.0 | 24/24 | **0.861** | [`conditions-faithfulness-vector-v3.json`](eval/results/conditions-faithfulness-vector-v3.json) |

En `main` además: abstención 6/6, versión vigente 9/9, privacidad 3/3, errores 0 ([informe](eval/results/faithfulness-vector-v3.json)).

Línea base Python (`eval/baseline-python/`, no es un informe de esta PoC): fidelidad 0.967 · 0.975 · 0.934. Java iguala recuperación y respuestas; lexical y conditions no llegan a ≥ 0.95 / ≥ 0.90 (FALLO 3.4.4, juez).

Umbral calibrado con Gemini: **0.586** (margen 0.107) en [`calibration-gemini.json`](eval/results/calibration-gemini.json). El valor configurado sigue en 0.58.

Chat **Anthropic** (`claude-haiku-5-5`, juez `claude-sonnet-5-5`) sobre los embeddings de Gemini, `repeats=1`:

| Conjunto | Hit@5 | MRR | Respuestas | Fidelidad | Informe |
|---|---|---|---|---|---|
| `main` | 13/13 | 1.0 | 15/15 | **0.969** | [`anthropic-main.json`](eval/results/anthropic-main.json) |
| `lexical` | 9/9 | 1.0 | 9/9 | **1.0** | [`anthropic-lexical.json`](eval/results/anthropic-lexical.json) |
| `conditions` | 8/8 | 1.0 | 8/8 | **0.844** | [`anthropic-conditions.json`](eval/results/anthropic-conditions.json) |

OpenAI y Ollama no tienen informe.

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
