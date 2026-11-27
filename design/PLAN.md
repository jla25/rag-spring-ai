# PoC Cowork IA — RAG + Evaluación con Spring AI

**Plan y especificación de requisitos para empezar el desarrollo**

| | |
|---|---|
| Proyecto | `cowork-rag-poc` |
| Directorio | `C:\Users\Usuario\Desktop\BSG\clavei-rag-springai` |
| Artifact / paquete | `cowork-rag-poc` · `es.clavei.coworkrag` (S8, cerrado en la fase 0.2) |
| Base funcional | `jla25/nubetec-rag-qa` (Python/FastAPI), commit `8b391b1` |
| Empresa de ejemplo | Nubetec (corpus de 13 documentos: 10 Markdown y 3 PDF) |
| Stack de destino | Java 21 · Spring Boot 4.1.2 · Spring AI 2.0.2 · PostgreSQL 17 + pgvector |
| Entrega | Imagen Docker que se puede instalar en un servidor, con API REST documentada (OpenAPI + Swagger UI) |
| Casos de uso | **CU1 — RAG** (ingesta y pregunta con citas) · **CU2 — Evaluación** (ejecuciones, juez de fidelidad, calibración y comparación) |
| Estado | Fases 0.1 y 0.2 preparadas. Sin código de aplicación. El desarrollo sigue por fases. |

---

## 0. Cómo usar este documento

- Las secciones 1–3 fijan **qué** se construye y **por qué**.
- Las secciones 4–15 fijan **cómo**: arquitectura, versiones, configuración, datos, API, Docker y pruebas.
- La sección 16 es el **plan por fases**. Cada fase tendrá después su propia spec en `design/fases/` con archivos, comandos y salida esperada, como en `nubetec-rag-qa`.
- La sección 18 recoge los **supuestos y los puntos que hay que verificar**. Los que se cierran quedan anotados en su fila. El resto se cierra en la fase que se indica.

**Convenciones** (las mismas que el proyecto Python):
- Código, identificadores y mensajes de commit en inglés. Documentación en español.
- **Cada fase es una rama de Git** que empieza con un commit de plan y termina con un commit de resumen (§16.1).
- Los commits los hace la persona tras revisar el diff. Cursor nunca hace `commit`, `push` ni cambia de rama.
- Todo se ejecuta dentro de Docker. No hace falta Java ni Maven en la máquina.
- Las decisiones se toman midiendo. Una mejora que no se mide no pasa a ser la opción por defecto.

---

## 1. Objetivo y alcance

### 1.1 Objetivo

Demostrar que **Spring AI puede ser la capa de orquestación de Cowork IA** con un caso real ya medido en Python. Se considera demostrado cuando se cumplen estas cuatro condiciones:

1. El RAG de Nubetec se porta a Java **sin perder calidad**: mismas métricas que la línea base Python con el mismo proveedor (§14).
2. El **modelo es intercambiable** por configuración, usando los clientes oficiales de cada proveedor (OpenAI, Anthropic, Google GenAI) y uno con API compatible con OpenAI para modelos locales (vLLM u Ollama).
3. La **evaluación** es un servicio de la API y no un script: cualquier cambio de modelo, prompt o parámetro se puede medir y comparar con una llamada.
4. Se entrega como **imagen Docker** que se instala en un servidor con `docker compose`.

### 1.2 Dentro del alcance

- CU1: ingesta idempotente del corpus, pregunta con citas, privacidad, documentos vigentes u obsoletos y endpoints de inspección.
- CU2: conjuntos de evaluación, ejecuciones asíncronas, métricas de recuperación y de respuesta, juez de fidelidad, calibración del umbral por perfil de embeddings y comparación entre ejecuciones.
- Perfiles de proveedor: `gemini`, `openai`, `anthropic` (el chat de Anthropic con los embeddings de otro proveedor), `local` (compatible con OpenAI) y `fake` (para pruebas).
- API documentada con OpenAPI 3.1 y Swagger UI.
- Imagen Docker y `docker compose` para desarrollo y para servidor.

### 1.3 Fuera del alcance (en esta PoC)

- Interfaz gráfica, multi-tenant, autenticación de usuarios finales (solo una API key técnica opcional), streaming, caché, cola de ingesta, re-ranking y NER.
- MCP, herramientas y coworks agénticos (vendrán después sobre la misma base).
- Un juez de un **proveedor distinto** al del chat: en la PoC el juez usa el mismo proveedor con otro modelo (§4, decisión D7).

---

## 2. Casos de uso

### CU1 — RAG sobre la documentación interna

**Actor**: una persona empleada (en la PoC, un cliente HTTP) y quien administra el sistema.

| ID | Requisito funcional | Origen en Python |
|---|---|---|
| RF-1.1 | `POST /api/v1/ingest` indexa la carpeta del corpus (`.md` y `.pdf`). Reingestar sin cambios no escribe nada (SHA-256). `force=true` reprocesa todo. | `IngestionService`, `/ingest` |
| RF-1.2 | Un documento modificado se reemplaza en una transacción. Uno que ya no está en la carpeta se borra con sus fragmentos. Uno ilegible se salta, se informa en `failed` y conserva su versión anterior. | `IngestionService` |
| RF-1.3 | La **cabecera** de cada documento (código, versión, vigencia, "reemplaza a", responsable, última actualización) es metadato y no contenido. | `loaders/header.py` |
| RF-1.4 | El **estado** vigente/obsoleto se calcula entre todos los documentos: es obsoleto si su vigencia terminó, si la cabecera dice "Reemplazada" o si hay otro documento con el mismo código y mayor versión. | `IngestionService` |
| RF-1.5 | **Troceado por secciones**: nunca parte una tabla ni un elemento de lista. Cada fragmento lleva una línea de contexto y la ruta de títulos. Si una sección supera el máximo, se divide con solapamiento; una tabla grande se divide por filas repitiendo la cabecera. | `SectionChunker` |
| RF-1.6 | `POST /api/v1/ask` responde **solo** con los documentos vigentes, **cita** documento y fragmento, y **dice que no lo sabe** cuando la información no está. | `QueryService`, `/ask` |
| RF-1.7 | Los datos personales de la pregunta (correo, CURP, RFC, CLABE, tarjeta con Luhn, NSS, teléfono) se **enmascaran antes** del embedding, del LLM y de los logs. La respuesta dice qué tipos se enmascararon, nunca los valores. | `RegexPrivacyGuard` |
| RF-1.8 | **Umbral determinista**: si ningún fragmento llega a `similarity-threshold` (coseno), la respuesta es "no encontrado" sin llamar al LLM. | `relevance.py` |
| RF-1.9 | **Validación de citas en código**: se descarta toda cita que no esté entre los fragmentos recuperados. Sin ninguna cita válida, `found=false`. | `validate_citations` |
| RF-1.10 | Recuperación **vectorial** por defecto e **híbrida** (vectorial + texto completo en español con RRF, k=60) por configuración. | `VectorRetriever`, `HybridRetriever` |
| RF-1.11 | Endpoints de inspección, que sustituyen a la CLI: `POST /api/v1/debug/retrieve` (fragmentos, puntuaciones y decisión del umbral) y `POST /api/v1/debug/generate` (además, la salida cruda del LLM marcando las citas no recuperadas). | `cli.py retrieve/generate` |
| RF-1.12 | `GET /api/v1/documents` lista el registro de documentos con su estado y metadatos. | Nuevo |

**Errores**: pregunta vacía, en blanco o de más de 1000 caracteres → **422**. Proveedor o base de datos no disponibles tras los reintentos → **503**. El LLM devuelve dos veces una salida que no cumple el esquema → **502**. Nunca se inventa una respuesta para tapar un error.

### CU2 — Evaluación del sistema

**Actor**: quien desarrolla o administra el sistema y quiere decidir con datos (cambiar de modelo, de prompt o de parámetro).

| ID | Requisito funcional | Origen en Python |
|---|---|---|
| RF-2.1 | `GET /api/v1/eval/datasets` lista los conjuntos disponibles: `main` (15 preguntas), `lexical` (9) y `conditions` (8), en el mismo formato JSON que hoy. | `eval/*.json` |
| RF-2.2 | `POST /api/v1/eval/runs` lanza una ejecución **asíncrona** (respuesta 202 con `runId`). Parámetros: conjunto, etiqueta, repeticiones (0 = solo recuperación), juez sí/no, pausa entre llamadas y *overrides* de configuración para esa ejecución: versión de prompt, modo de recuperación, `top-k` y umbral. | `cli.py eval` |
| RF-2.3 | La recuperación se mide **una vez** por pregunta (es determinista): rango del primer fragmento esperado, hit rate@k, MRR y latencia. | `EvaluationRunner` |
| RF-2.4 | El flujo completo se repite **N veces** (3 por defecto) porque el LLM no es determinista. Una ejecución pasa solo si pasan todas sus comprobaciones: `found`, contenido (subcadenas planas con alternativas, **nunca** expresiones regulares), contenido prohibido, fuentes, documentos prohibidos y enmascarados. Una pregunta es estable si todas sus ejecuciones coinciden. | `metrics.py` |
| RF-2.5 | **Juez de fidelidad** propio: divide la respuesta en afirmaciones atómicas y marca cada una como respaldada o no por los fragmentos citados. La puntuación se calcula en código (respaldadas / total). Una relación causal que las fuentes no establecen cuenta como no respaldada. La fidelidad se informa aparte y no cambia qué cuenta como "correcta". | `LLMJudge`, `judge_v1.md` |
| RF-2.6 | Una llamada que falla (timeout, cuota, salida inválida) se registra como error en esa ejecución y la evaluación sigue. El resumen cuenta los errores. | `EvaluationRunner` |
| RF-2.7 | `GET /api/v1/eval/runs/{id}` devuelve el estado (`queued`, `running`, `done`, `failed`), el progreso y, al terminar, el informe con la misma estructura que los JSON de `eval/results/`. `GET /api/v1/eval/runs` las lista. | Nuevo |
| RF-2.8 | Cada informe guarda una **foto de la configuración**: proveedor y modelo de chat, proveedor, modelo y dimensión de embeddings, modelo del juez, versión de prompt, modo de recuperación, `top-k`, umbral, versión de la aplicación y fecha. | Ampliado |
| RF-2.9 | `GET /api/v1/eval/runs/compare?a={id}&b={id}` devuelve la diferencia por métrica y por pregunta entre dos ejecuciones. | Nuevo |
| RF-2.10 | `POST /api/v1/eval/calibration` mide, sin llamar al LLM, la distribución del coseno del mejor fragmento por grupo (ajenas, del dominio sin respuesta, con respuesta) y propone un umbral para el **perfil de embeddings activo**. No cambia la configuración: la propuesta se revisa y se aplica a mano. | Fase 2.1 de Python, ahora automática |
| RF-2.11 | Solo puede haber **una ejecución en marcha** a la vez (cuotas del proveedor). Una segunda petición recibe 409. | Nuevo |
| RF-2.12 | Los informes se pueden **exportar** a JSON (`GET /api/v1/eval/runs/{id}/report.json`) para versionarlos en `eval/results/`. | Nuevo |

---

## 3. Inventario del proyecto Python y destino en Java

He revisado todos los módulos de `src/rag_service`. Para cada uno se decide si **se porta tal cual** (la lógica está medida y es propia del dominio), se **sustituye por Spring AI** (Spring AI ya lo resuelve) o se **optimiza** para el nuevo stack.

| Módulo Python | Qué hace | Destino en Java | Decisión |
|---|---|---|---|
| `domain/models.py` | Modelos inmutables Pydantic | `record` de Java en `domain.model` | Portar |
| `domain/ports.py` | Puertos con `Protocol` | Interfaces en `domain.port` | Portar. `Embedder` y `LLM` desaparecen como puertos propios: se usan `EmbeddingModel` y `ChatClient` de Spring AI. |
| `domain/errors.py` | Errores del dominio | Excepciones en `domain.error` + `@RestControllerAdvice` con `ProblemDetail` (RFC 9457) | Portar y mejorar |
| `config/settings.py` | Único lector de `.env`, validación | `@ConfigurationProperties("rag")` con `@Validated` + perfiles de Spring | Sustituir |
| `config/factory.py`, `registry.py` | Elige adaptadores | Configuración de Spring (`@Configuration` + `@ConditionalOnProperty`) y autoconfiguración de Spring AI | Sustituir |
| `adapters/loaders/markdown.py` | Lee Markdown | `MarkdownLoader` propio | Portar (normalización propia; el lector Markdown de Spring AI no conserva cabecera ni tablas como se necesita) |
| `adapters/loaders/pdf.py` | PyMuPDF: títulos por tamaño de letra, reconstrucción de tablas, unión de líneas | `PdfLoader` con **Apache PDFBox 3** (`PDFTextStripper` + `TextPosition` para tamaño y posición) | **Portar con prueba de paridad** (riesgo principal, §17) |
| `adapters/loaders/header.py` | Cabecera → metadatos | `HeaderParser` | Portar |
| `adapters/chunking/section.py` | Troceado por secciones; tokens ≈ palabras × 1,3 | `SectionChunker` | Portar igual, incluida la estimación de tokens (independiente del tokenizador y necesaria para la paridad) |
| `adapters/embeddings/gemini.py` | Embeddings, tareas documento/pregunta, normalización L2 | `EmbeddingModel` de Spring AI envuelto en `ProfileEmbedder` (documento/pregunta + L2) | Sustituir y envolver |
| `adapters/embeddings/fake.py` | Bolsa de palabras para tests | `FakeEmbeddingModel` (implementa `EmbeddingModel`) | Portar |
| `adapters/llm/gemini.py` | `generateContent` + JSON validado + reintentos | `ChatClient` + salida estructurada + `StructuredOutputValidationAdvisor` + `spring.ai.retry` | Sustituir |
| `adapters/llm/fake.py` | LLM de pruebas | `FakeChatModel` (implementa `ChatModel`) | Portar |
| `adapters/vectorstore/pgvector.py` + `schema.sql` | Registro, fragmentos, vector y `tsvector` | `JdbcChunkStore` con `JdbcClient` + Flyway | Portar y **optimizar**: embeddings en una tabla aparte por perfil (§8) |
| `adapters/retrieval/vector.py`, `hybrid.py` | Vectorial y RRF | `VectorDocumentRetriever`, `HybridDocumentRetriever` (implementan `DocumentRetriever` de Spring AI) | Portar |
| `adapters/prompts/file_repository.py` | `prompts/<nombre>_<versión>.md` | `FilePromptRepository` → `PromptTemplate` de Spring AI | Portar. Los **archivos de prompt se copian sin cambios** (`answer_v1..v3`, `judge_v1`). |
| `adapters/privacy/regex_guard.py` | Expresiones regulares + Luhn | `RegexPrivacyGuard` | Portar con los **mismos casos de prueba** |
| `services/query.py` | Flujo de consulta por pasos | **Cadena de advisors** de Spring AI (§5.3) | Sustituir la orquestación; portar las reglas |
| `services/ingestion.py` | Flujo de ingesta | `IngestionService` | Portar |
| `services/relevance.py`, `prompting.py` | Umbral y construcción del prompt | `RelevanceGateAdvisor`, `ContextAugmentationAdvisor` | Portar como advisors |
| `services/faithfulness.py` | Juez | `FaithfulnessJudge` (implementa `Evaluator` de Spring AI) | Portar |
| `evaluation/*` | Conjuntos, métricas y ejecutor | Paquete `evaluation` + `EvalRunService` asíncrono + persistencia | Portar y ampliar (CU2) |
| `observability.py` | Una línea JSON por paso | Logging estructurado de Spring Boot + MDC `request_id` + observaciones Micrometer de Spring AI | Sustituir |
| `api/*` | FastAPI | Spring MVC + springdoc-openapi | Sustituir |
| `cli.py` | `retrieve`, `generate`, `ask`, `eval` | Endpoints `debug/*` y `eval/*` | Sustituir |
| `tests/` (259 tests) | Unitarios con dobles + integración con Postgres | JUnit + Testcontainers + ArchUnit + pruebas de paridad | Portar los casos, no el código |

**Qué se conserva sin tocar**: el corpus `docs/`, los prompts `prompts/*.md`, los conjuntos `eval/datasets/` y los informes de referencia `eval/baseline-python/`, que son la línea base de paridad. En Python los conjuntos estaban en `eval/questions.json`, `eval/questions_lexical.json` y `eval/questions_conditions.json`; aquí se copian con otro nombre y el mismo JSON (anexo A).

---

## 4. Decisiones de arquitectura

| ID | Decisión | Elegida | Descartadas y por qué |
|---|---|---|---|
| D1 | Orquestación | **Cadena de advisors de Spring AI** sobre `ChatClient`, con un advisor por paso del flujo (privacidad → recuperación → umbral → contexto → LLM → validación de citas). | `RetrievalAugmentationAdvisor` de serie: filtra documento a documento y no permite la semántica del umbral actual ("si el mejor no llega, no se llama al LLM; si llega, pasan los `top-k`") ni validar citas. Se usa su interfaz `DocumentRetriever` para que el recuperador siga siendo intercambiable. Orquestación manual en un servicio: funciona, pero entonces Spring AI no orquesta, que es lo que la PoC quiere demostrar. |
| D2 | Estilo | **Puertos y adaptadores** con paquetes por capa; reglas de dependencia comprobadas con **ArchUnit** (equivalente a las *fitness functions* de Python). | Capas clásicas controller-service-repository sin reglas: se pierde la garantía de que el dominio no depende de Spring AI ni de JDBC. |
| D3 | Proveedores | **Starters oficiales de Spring AI**: OpenAI, Anthropic y Google GenAI usan los SDK oficiales de cada proveedor. Modelos locales con el starter de OpenAI apuntando a una URL compatible (vLLM u Ollama). Chat y embeddings se eligen **por separado** (`spring.ai.model.chat` y `spring.ai.model.embedding`). Un perfil de Spring por proveedor. | Un único cliente compatible con OpenAI para todo: más simple, pero se pierden opciones propias de cada proveedor (tareas de embedding de Gemini, caché de prompts de Anthropic) y no es "según la API oficial". |
| D4 | Embeddings intercambiables | **Perfil de embeddings** = proveedor + modelo + dimensión. Cada perfil tiene su propio **umbral calibrado** (RF-2.10). Los vectores se guardan **por perfil** en una tabla aparte, así que cambiar de perfil no borra los anteriores y se pueden comparar en la evaluación. | Una sola columna `vector(768)`: cambiar de modelo obliga a borrar y reindexar todo, y no se pueden comparar dos perfiles. |
| D5 | Almacén | **Adaptador JDBC propio** (`JdbcClient`) sobre pgvector + texto completo `spanish` + registro de documentos, con esquema gestionado por **Flyway**. | `PgVectorStore` de Spring AI: tabla propia con metadatos en JSON, sin registro relacional, sin `tsvector` para la búsqueda híbrida y sin vectores por perfil. Puede reconsiderarse cuando haga falta HNSW gestionado. |
| D6 | Salida estructurada | Salida estructurada de `ChatClient` hacia `LlmAnswer` + `StructuredOutputValidationAdvisor` con **un reintento**. Si vuelve a fallar → 502. | Parseo manual del JSON. |
| D7 | Juez | El **mismo proveedor** que el chat, con **otro modelo** más capaz (`rag.eval.judge-model`, aplicado con `ChatOptions` en cada llamada). Implementa la interfaz `Evaluator` de Spring AI. | `FactCheckingEvaluator` de serie: da un sí/no global y no afirmación por afirmación, que es lo que permitió encontrar los errores de las preguntas 1 y 4. Un juez de otro proveedor: requiere un segundo `ChatModel` construido a mano; queda para después de la PoC. |
| D8 | Lector de PDF | **Apache PDFBox 3** con un `PDFTextStripper` propio que da texto, tamaño de letra y posición de cada línea, y la **misma heurística** de Python (títulos por tamaño de letra dominante, tablas por columnas, unión de líneas). | `PagePdfDocumentReader` de Spring AI: pierde tamaños y posiciones. Apache Tika: texto plano, mismo problema. OCR: los PDF son digitales. |
| D9 | Concurrencia | **Hilos virtuales** (`spring.threads.virtual.enabled=true`) para la API y para el ejecutor de evaluaciones. | WebFlux: no hace falta streaming en la PoC y complica el código y las pruebas. |
| D10 | Documentación de la API | **springdoc-openapi** (OpenAPI 3.1): Swagger UI en `/swagger-ui.html` y la especificación en `/v3/api-docs`. Es el equivalente a `/docs` de FastAPI. | Escribir la especificación a mano. |
| D11 | Evaluación asíncrona | Ejecución en segundo plano con estado en Postgres y **una ejecución a la vez** (semáforo). | Síncrona: una evaluación con juez tarda minutos y supera cualquier timeout HTTP razonable. Una cola externa: no hace falta en la PoC. |
| D12 | Prompts | Archivos versionados copiados del proyecto Python; se cargan y validan **al arrancar** (un prompt que falta impide el arranque). | Prompts en el código: no se pueden revisar ni atribuir a una respuesta. |

---

## 5. Arquitectura

### 5.1 Componentes

```mermaid
flowchart TB
  subgraph API["api (Spring MVC + springdoc)"]
    A1["/api/v1/ingest · /documents"]
    A2["/api/v1/ask · /debug/*"]
    A3["/api/v1/eval/*"]
  end
  subgraph APP["application"]
    IS[IngestionService]
    QS["RagQueryService<br/>(construye el ChatClient con los advisors)"]
    ES[EvalRunService]
  end
  subgraph ADV["rag.advisor (Spring AI)"]
    PA[PrivacyAdvisor] --> RA[RetrievalAdvisor] --> GA[RelevanceGateAdvisor] --> CA[ContextAugmentationAdvisor] --> SV[StructuredOutputValidationAdvisor] --> CV[CitationValidationAdvisor]
  end
  subgraph DOM["domain"]
    P["Puertos: DocumentLoader · Chunker · ChunkStore · PromptRepository · PrivacyGuard"]
    M["Modelos: Document · Chunk · RetrievedChunk · Answer · Source · EvalReport …"]
  end
  subgraph ADP["adapters"]
    L["loader: MarkdownLoader · PdfLoader (PDFBox) · HeaderParser"]
    C["chunking: SectionChunker"]
    S["store: JdbcChunkStore (pgvector + tsvector)"]
    R["retrieval: VectorDocumentRetriever · HybridDocumentRetriever"]
    PR["prompts: FilePromptRepository"]
    PG["privacy: RegexPrivacyGuard"]
    E["embedding: ProfileEmbedder (envuelve EmbeddingModel)"]
  end
  subgraph SAI["Spring AI 2.0 (autoconfiguración por perfil)"]
    CM["ChatModel: OpenAI · Anthropic · Google GenAI · OpenAI-compatible · Fake"]
    EM["EmbeddingModel: Google GenAI · OpenAI · Ollama/compatible · Fake"]
  end
  DB[("PostgreSQL 17 + pgvector")]
  A1 --> IS
  A2 --> QS
  A3 --> ES --> QS
  QS --> ADV
  ADV --> R & PG & PR
  SV --> CM
  IS --> L & C & S & E
  R --> S & E
  E --> EM
  S --> DB
  ES --> DB
  ADP -. implementa .-> P
```

### 5.2 Flujo de ingesta (CU1)

```mermaid
flowchart LR
  A[POST /api/v1/ingest] --> B[IngestionService]
  B --> C{Por cada archivo de rag.docs-path}
  C --> D["DocumentLoader<br/>MD / PDF"]
  D --> E["HeaderParser<br/>código, versión, vigencia"]
  E --> S["Estado vigente u obsoleto<br/>entre todos los documentos"]
  S --> F{SHA-256 frente al registro}
  F -- sin cambios --> G["solo actualiza el estado<br/>y rellena embeddings que falten del perfil activo"]
  F -- nuevo o modificado --> H[SectionChunker]
  H --> I["ProfileEmbedder<br/>tarea documento + L2"]
  I --> J[("documents · chunks · chunk_embeddings")]
  C -- ya no está --> K[borrar en cascada]
  D -- ilegible --> L["failed; se conserva la versión anterior"]
```

Detalle nuevo frente a Python: si se cambia de perfil de embeddings, `POST /ingest` (sin `force`) **solo calcula los embeddings que faltan** para el perfil activo y no vuelve a leer ni a trocear nada.

### 5.3 Flujo de consulta (CU1) como cadena de advisors

| Orden | Advisor | Entrada → salida | Corta la cadena si… | Dato que deja en el contexto del advisor |
|---|---|---|---|---|
| 1 | `PrivacyAdvisor` | Pregunta → pregunta enmascarada | — | `redactions` |
| 2 | `RetrievalAdvisor` | Pregunta enmascarada → `top-k` fragmentos (vía `DocumentRetriever`) | — | `retrieved` con puntuaciones |
| 3 | `RelevanceGateAdvisor` | Mejor coseno frente al umbral del perfil | No llega al umbral → devuelve "no encontrado" **sin llamar al modelo** | `gate` (mejor coseno, umbral, decisión) |
| 4 | `ContextAugmentationAdvisor` | Aplica `answer_<versión>.md` con los fragmentos y la pregunta | — | `promptVersion` |
| 5 | `StructuredOutputValidationAdvisor` (Spring AI) | Valida `LlmAnswer {found, answer, citedChunkIds}` y reintenta una vez | Dos salidas inválidas → `InvalidLlmOutputException` (502) | — |
| 6 | `CitationValidationAdvisor` | Descarta citas no recuperadas; sin citas válidas → `found=false` | — | `validCitations`, `discardedCitations` |

`RagQueryService` monta el `Answer` final con `request_id`, `found`, `answer`, `sources` (con `snippet` de 240 caracteres sin las líneas de contexto) y `redactions`. El mismo servicio expone `askTraced()` (respuesta + fragmentos recuperados) para la evaluación y los endpoints `debug/*`.

**Log por paso**: cada advisor escribe una línea JSON con `request_id` (MDC), `step`, `duration_ms` y sus datos, igual que en Python. La pregunta solo se registra **ya enmascarada**; con la privacidad desactivada, solo su longitud.

**Overrides por petición** (los usa CU2): la configuración efectiva de una consulta es un objeto inmutable `RagRuntimeSettings` (versión de prompt, modo de recuperación, `top-k`, umbral) que se pasa por el contexto del advisor. Nunca se modifica la configuración global.

### 5.4 Flujo de evaluación (CU2)

```mermaid
flowchart LR
  A["POST /api/v1/eval/runs"] --> B{"¿hay otra en marcha?"}
  B -- sí --> X[409]
  B -- no --> C["eval_runs: queued<br/>+ foto de configuración"] --> D["202 + runId"]
  C --> E["EvalRunService (hilo virtual)"]
  E --> F["por pregunta: recuperación 1 vez<br/>rango, hit, latencia"]
  F --> G["N repeticiones de askTraced()"]
  G --> H["comprobaciones: found, contenido,<br/>prohibidos, fuentes, enmascarados"]
  H --> J{"¿juez y found?"}
  J -- sí --> K["FaithfulnessJudge<br/>afirmaciones atómicas"]
  J -- no --> L
  K --> L["progreso en eval_runs"]
  L --> M["resumen + informe JSON<br/>eval_runs: done"]
```

---

## 6. Estructura del repositorio

Un solo módulo Maven, con paquetes por capa. Las reglas de dependencia las comprueba ArchUnit. El árbol lógico se llama `cowork-rag-poc/`; en disco el directorio es `C:\Users\Usuario\Desktop\BSG\clavei-rag-springai`.

```
cowork-rag-poc/
├─ AGENTS.md                    reglas para Cursor (Java), adaptadas de nubetec-rag-qa
├─ .cursor/rules/               00-arquitectura.mdc · java.mdc · tests.mdc · prompts.mdc
├─ .cursor/commands/            siguiente-fase.md · revisar.md
├─ design/
│  ├─ PLAN.md                   este documento
│  ├─ architecture-notes.md     registro de decisiones medidas, fase a fase
│  └─ fases/                    una spec por fase
├─ docs/                        corpus de Nubetec (copiado sin cambios)
├─ prompts/                     answer_v1..v3.md · judge_v1.md (copiados sin cambios)
├─ eval/
│  ├─ datasets/                 main.json · lexical.json · conditions.json
│  ├─ baseline-python/          informes de referencia de nubetec-rag-qa
│  └─ results/                  informes exportados de esta PoC
├─ src/main/java/es/clavei/coworkrag/
│  ├─ CoworkRagApplication.java
│  ├─ domain/       model · port · error           (sin Spring, sin Spring AI, sin JDBC)
│  ├─ application/  IngestionService · RagQueryService · EvalRunService
│  ├─ rag/advisor/  los seis advisors de §5.3
│  ├─ evaluation/   Dataset · Metrics · EvalRunner · FaithfulnessJudge · Calibration
│  ├─ adapters/     loader · chunking · store · retrieval · embedding · prompts · privacy · fake
│  ├─ config/       RagProperties · ProviderConfig · OpenApiConfig · AsyncConfig
│  └─ api/          controllers · DTOs · ApiExceptionHandler
├─ src/main/resources/
│  ├─ application.yml · application-{fake,gemini,openai,anthropic,local}.yml
│  └─ db/migration/             V1__schema.sql · V2__eval.sql
├─ src/test/java/…              unit · integration (Testcontainers) · parity · architecture
├─ src/test/resources/parity/   salidas de referencia exportadas del proyecto Python
├─ Dockerfile · compose.yaml · compose.server.yaml · .env.example
└─ pom.xml · mvnw
```

**Reglas de ArchUnit** (equivalentes a `test_architecture.py`):
- `domain` solo depende de `java.*` (ni Spring, ni Spring AI, ni JDBC).
- `application` y `evaluation` no dependen de `adapters`, `config` ni `api`.
- `api` no depende de `adapters`.
- Solo `config` lee propiedades: ningún otro paquete usa `@Value` ni `Environment`.

---

## 7. Stack y versiones

| Componente | Versión | Nota |
|---|---|---|
| Java | **21** (Eclipse Temurin) | LTS; hilos virtuales |
| Spring Boot | **4.1.2** | Spring Framework 7. Spring AI 2.0.x es compatible con Boot 4.0.x y 4.1.x |
| Spring AI | **2.0.2** (`spring-ai-bom`) | Clientes oficiales de OpenAI, Anthropic y Google; Jackson 3 |
| springdoc-openapi | **3.x** (`springdoc-openapi-starter-webmvc-ui`, última 3.x) | La rama 3.x es la de Spring Boot 4 |
| PostgreSQL + pgvector | **17** · imagen `pgvector/pgvector:pg17` | La misma que el proyecto Python |
| Flyway | Gestionada por Boot | Más `flyway-database-postgresql` |
| Apache PDFBox | **3.0.x** | Lector de PDF (D8) |
| Testcontainers | Gestionada por Boot | Módulo PostgreSQL con la imagen pgvector |
| ArchUnit | **1.x** (última) | Reglas de dependencia |
| Maven | 3.9 + wrapper (`mvnw`) | La compilación ocurre dentro de Docker |
| Docker | Engine 24+ con Compose v2 | Docker Desktop en desarrollo |

**Versiones fijadas en la fase 0.2.** Spring Boot 4.1.2 y Spring AI 2.0.2 están en Maven Central (comprobadas también en el `pom.xml` de `cowork-ia`). El 19 nov 2026 Central publica además Spring Boot 4.2.0 y Spring AI 2.0.3 / 2.1.0. Esta PoC no sube de versión hasta leer las notas de actualización (riesgo de la sección 17). El detalle queda en `design/architecture-notes.md`.

**Dependencias Maven** (todas con versión gestionada por los BOM salvo las marcadas):
- `spring-boot-starter-web`, `spring-boot-starter-validation`, `spring-boot-starter-actuator`, `spring-boot-starter-jdbc`
- `spring-ai-starter-model-openai`, `spring-ai-starter-model-anthropic`, `spring-ai-starter-model-google-genai`, `spring-ai-starter-model-ollama`
- `spring-ai-rag` (interfaces `DocumentRetriever`, `Query`)
- `flyway-core`, `flyway-database-postgresql`, `org.postgresql:postgresql`, `com.pgvector:pgvector` *(versión explícita)*
- `org.apache.pdfbox:pdfbox` *(versión explícita 3.0.x)*
- `springdoc-openapi-starter-webmvc-ui` *(versión explícita 3.x)*
- Test: `spring-boot-starter-test`, `spring-boot-testcontainers`, `testcontainers-postgresql`, `com.tngtech.archunit:archunit-junit5` *(versión explícita)*

> Todos los starters de proveedor van en la imagen. El perfil activo decide cuál se autoconfigura; los demás quedan desactivados con `none`. Así una sola imagen sirve para cualquier proveedor.

---

## 8. Modelo de datos (Flyway)

`V1__schema.sql` (ingesta y consulta):

```sql
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE documents (
    doc_id      text PRIMARY KEY,
    path        text NOT NULL,
    title       text NOT NULL,
    sha256      text NOT NULL,
    code        text,
    version     text,
    valid_from  date,
    valid_to    date,
    replaces    text,
    owner       text,
    updated_on  date,
    superseded  boolean NOT NULL DEFAULT false,
    status      text NOT NULL CHECK (status IN ('current', 'obsolete')),
    ingested_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE chunks (
    chunk_id     text PRIMARY KEY,
    doc_id       text NOT NULL REFERENCES documents (doc_id) ON DELETE CASCADE,
    chunk_index  integer NOT NULL,
    section_path text NOT NULL,
    page         integer,
    text         text NOT NULL,
    tsv          tsvector GENERATED ALWAYS AS (to_tsvector('spanish', text)) STORED
);
CREATE INDEX chunks_doc_id_idx ON chunks (doc_id);
CREATE INDEX chunks_tsv_idx ON chunks USING gin (tsv);

-- Un perfil = proveedor + modelo + dimensión de embeddings.
CREATE TABLE embedding_profiles (
    profile_id  text PRIMARY KEY,           -- p. ej. 'google-genai:gemini-embedding-001:768'
    provider    text NOT NULL,
    model       text NOT NULL,
    dimension   integer NOT NULL CHECK (dimension BETWEEN 8 AND 4096),
    created_at  timestamptz NOT NULL DEFAULT now()
);

-- Vectores por perfil: cambiar de modelo no borra los anteriores.
CREATE TABLE chunk_embeddings (
    chunk_id    text NOT NULL REFERENCES chunks (chunk_id) ON DELETE CASCADE,
    profile_id  text NOT NULL REFERENCES embedding_profiles (profile_id),
    embedding   vector NOT NULL,
    PRIMARY KEY (chunk_id, profile_id)
);
```

Notas:
- La columna `embedding` es `vector` sin dimensión fija; la dimensión la garantiza el código contra `embedding_profiles` (y un test de integración). Con 67 fragmentos la búsqueda es **coseno exacto sin índice**, igual que en Python. Al escalar, se crea un índice HNSW **parcial por perfil** sobre la expresión `(embedding::vector(N)) WHERE profile_id = '…'`.
- La búsqueda vectorial filtra por `profile_id` del perfil activo y por `status = 'current'` (salvo `include-obsolete`).
- Los fragmentos sin embedding del perfil activo se ignoran en la búsqueda, y `/ingest` los rellena.

`V2__eval.sql` (evaluación):

```sql
CREATE TABLE eval_runs (
    run_id       uuid PRIMARY KEY,
    label        text NOT NULL,
    dataset      text NOT NULL,
    status       text NOT NULL CHECK (status IN ('queued', 'running', 'done', 'failed')),
    params       jsonb NOT NULL,       -- repeticiones, juez, pausa, overrides
    config       jsonb NOT NULL,       -- foto de la configuración efectiva (RF-2.8)
    progress     jsonb NOT NULL DEFAULT '{"done":0,"total":0}',
    summary      jsonb,
    report       jsonb,                -- misma forma que eval/results/*.json
    error        text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    started_at   timestamptz,
    finished_at  timestamptz
);
CREATE INDEX eval_runs_created_idx ON eval_runs (created_at DESC);
-- Una sola ejecución activa a la vez (RF-2.11), garantizado también en base de datos.
CREATE UNIQUE INDEX eval_runs_one_active ON eval_runs ((true)) WHERE status IN ('queued', 'running');
```

Al arrancar, una ejecución que quedó en `running` (por ejemplo, tras reiniciar el contenedor) pasa a `failed` con el error "interrumpida por reinicio".

---

## 9. Configuración

### 9.1 Principios

- **Un solo punto de lectura**: `RagProperties` (`@ConfigurationProperties("rag")`, validado al arrancar). Una configuración incoherente **impide el arranque** con un mensaje claro (equivalente a `_check_consistency`).
- **Un perfil de Spring por proveedor**: `SPRING_PROFILES_ACTIVE=gemini` (o `openai`, `anthropic`, `local`, `fake`).
- **Secretos solo en `.env`**, nunca en la imagen ni en el repositorio.
- Cambiar de proveedor = cambiar el perfil y las variables. **El código no se toca.**

### 9.2 `application.yml` (común)

```yaml
spring:
  application:
    name: cowork-rag-poc
  threads:
    virtual:
      enabled: true
  datasource:
    url: ${DATABASE_URL:jdbc:postgresql://db:5432/rag}
    username: ${DATABASE_USER:rag}
    password: ${DATABASE_PASSWORD:rag}
  flyway:
    enabled: true
  ai:
    model:                         # cada perfil activa su chat y su embedding; el resto, none
      image: none
      audio:
        speech: none
        transcription: none
      moderation: none
    retry:
      max-attempts: ${LLM_MAX_RETRIES:3}     # 1 intento + 2 reintentos, como en Python
    chat:
      observations:
        log-prompt: false          # privacidad: nunca el prompt completo en logs
        log-completion: false

rag:
  docs-path: ${DOCS_PATH:/app/docs}
  prompts-path: ${PROMPTS_PATH:/app/prompts}
  datasets-path: ${DATASETS_PATH:/app/eval/datasets}
  chunking:
    max-tokens: ${CHUNK_MAX_TOKENS:500}
    overlap-tokens: ${CHUNK_OVERLAP:50}
  retrieval:
    mode: ${RETRIEVAL_MODE:vector}           # vector | hybrid
    top-k: ${TOP_K:5}
    rrf-k: ${RRF_K:60}
    include-obsolete: ${INCLUDE_OBSOLETE:false}
  embedding:
    dimension: ${EMBEDDINGS_DIM:768}
    similarity-threshold: ${SIMILARITY_THRESHOLD:}   # obligatorio salvo en el perfil fake
  generation:
    prompt-version: ${PROMPT_VERSION:v3}
    timeout: ${LLM_TIMEOUT:20s}
  privacy:
    enabled: ${PRIVACY_GUARD_ENABLED:true}
  eval:
    judge-model: ${JUDGE_MODEL:}
    judge-prompt-version: ${JUDGE_PROMPT_VERSION:v1}
    default-repeats: 3
    delay-between-calls: ${EVAL_DELAY:0s}
  api:
    key: ${API_KEY:}                         # vacío = sin protección (solo desarrollo)
    max-question-chars: 1000

server:
  port: 8080
  shutdown: graceful

management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus

logging:
  structured:
    format:
      console: ecs                 # una línea JSON por evento

springdoc:
  swagger-ui:
    path: /swagger-ui.html
  api-docs:
    path: /v3/api-docs
```

### 9.3 Perfiles de proveedor

| Perfil | Chat | Embeddings | Umbral inicial | Juez |
|---|---|---|---|---|
| `fake` | `FakeChatModel` | `FakeEmbeddingModel` (bolsa de palabras) | Fijo para tests | Fake |
| `gemini` | Google GenAI · `gemini-3.5-flash-lite` | Google GenAI · `gemini-embedding-001` · 768 | **0.58** (medido en Python) | `gemini-3.8-flash` |
| `openai` | OpenAI · modelo por variable | OpenAI · `text-embedding-3-small` con `dimensions` configurable | Por calibrar (RF-2.10) | Modelo superior del mismo proveedor |
| `anthropic` | Anthropic · modelo por variable | De **otro proveedor** (Anthropic no ofrece embeddings): `gemini` u `openai` por variable | El del perfil de embeddings elegido | Modelo superior de Anthropic |
| `local` | OpenAI-compatible (`base-url` a vLLM u Ollama) · Qwen | Ollama o servidor compatible | Por calibrar | Modelo local mayor, o se desactiva |

Ejemplo de `application-gemini.yml`:

```yaml
spring:
  ai:
    model:
      chat: google-genai
      embedding: google-genai
    google:
      genai:
        api-key: ${GEMINI_API_KEY}
        chat:
          options:
            model: ${LLM_MODEL:gemini-3.5-flash-lite}
            temperature: 0.0
        embedding:
          options:
            model: ${EMBEDDINGS_MODEL:gemini-embedding-001}
            dimensions: ${EMBEDDINGS_DIM:768}
rag:
  embedding:
    similarity-threshold: ${SIMILARITY_THRESHOLD:0.58}
  eval:
    judge-model: ${JUDGE_MODEL:gemini-3.8-flash}
```

Ejemplo de `application-local.yml`:

```yaml
spring:
  ai:
    model:
      chat: openai
      embedding: ollama
    openai:
      api-key: ${LLM_API_KEY:local}
      base-url: ${LLM_BASE_URL:http://host.docker.internal:8000/v1}
      chat:
        model: ${LLM_MODEL}
    ollama:
      base-url: ${OLLAMA_BASE_URL:http://host.docker.internal:11434}
      embedding:
        options:
          model: ${EMBEDDINGS_MODEL}
```

> Los nombres de las propiedades de OpenAI (`spring.ai.openai.api-key`, `base-url`, `chat.model`) están comprobados en la documentación de la 2.0. Los de Google GenAI, Anthropic y Ollama **se verifican en la fase 2** contra la referencia de Spring AI 2.0.2. El diseño no depende del nombre exacto.

### 9.4 Reglas de coherencia (fallan al arrancar)

- `overlap-tokens < max-tokens`.
- Fuera del perfil `fake`: `similarity-threshold` es obligatorio, igual que el modelo de chat y el de embeddings.
- La dimensión configurada debe coincidir con la que devuelve el modelo de embeddings (se comprueba con una llamada de prueba al arrancar, solo si el perfil es nuevo en `embedding_profiles`).
- Todos los prompts de `answer_<prompt-version>` y `judge_<judge-prompt-version>` existen.
- Si se pide evaluación con juez y `judge-model` está vacío, el juez usa el modelo de chat **y el informe lo marca como "autoevaluación"**.

### 9.5 `.env.example`

```dotenv
SPRING_PROFILES_ACTIVE=gemini

# Gemini
GEMINI_API_KEY=
# OpenAI
OPENAI_API_KEY=
# Anthropic
ANTHROPIC_API_KEY=
# Local (OpenAI-compatible)
LLM_BASE_URL=http://host.docker.internal:8000/v1
LLM_API_KEY=local

LLM_MODEL=
EMBEDDINGS_MODEL=
EMBEDDINGS_DIM=768
SIMILARITY_THRESHOLD=
JUDGE_MODEL=

RETRIEVAL_MODE=vector
TOP_K=5
PROMPT_VERSION=v3
INCLUDE_OBSOLETE=false
PRIVACY_GUARD_ENABLED=true

DATABASE_URL=jdbc:postgresql://db:5432/rag
DATABASE_USER=rag
DATABASE_PASSWORD=rag
API_KEY=
```

---

## 10. API REST

Base: `/api/v1`. JSON en UTF-8. Los errores siguen `ProblemDetail` (RFC 9457) con `type`, `title`, `status`, `detail` y `requestId`. La API key técnica, si está configurada, va en la cabecera `X-API-Key` y protege `/api/**` (no `/actuator/health` ni la documentación).

### 10.1 CU1

| Método y ruta | Cuerpo / parámetros | Respuesta | Errores |
|---|---|---|---|
| `POST /ingest` | `?force=false` | `IngestionReport {new, updated, unchanged, deleted, failed[{path,error}], chunksWritten, embeddingsWritten, durationMs}` | 503 |
| `GET /documents` | `?status=current\|obsolete` | Lista de documentos con metadatos y estado | — |
| `POST /ask` | `{"question": "…"}` | `Answer` (ver abajo) | 422, 502, 503 |
| `POST /debug/retrieve` | `{"question": "…", "topK"?, "mode"?}` | Fragmentos con `vectorScore`, `textRank` y `fusedScore` + `{bestSimilarity, threshold, passed}` + `redactions` | 422, 503 |
| `POST /debug/generate` | `{"question": "…", "promptVersion"?}` | Lo anterior + salida cruda del LLM `{found, answer, citedChunkIds}` con las citas no recuperadas marcadas | 422, 502, 503 |

Contrato de `POST /ask`, **idéntico al de Python** en estructura y nombres (en `snake_case`, para que los clientes y los informes sean comparables):

```json
{
  "request_id": "606536ff29fb445c890f94781283d727",
  "found": true,
  "answer": "La nómina se paga de forma quincenal…",
  "sources": [{
    "doc_id": "07-faq-nomina-y-prestaciones.md",
    "title": "…", "section": "…", "page": null,
    "chunk_id": "07-faq-nomina-y-prestaciones.md#0",
    "snippet": "…", "status": "current"
  }],
  "redactions": ["RFC"]
}
```

Si no se encuentra: `found=false`, el mensaje fijo "No he encontrado esta información en la documentación interna." y `sources=[]`.

### 10.2 CU2

| Método y ruta | Cuerpo / parámetros | Respuesta | Errores |
|---|---|---|---|
| `GET /eval/datasets` | — | `[{name, description, questions}]` | — |
| `POST /eval/runs` | `{"dataset":"main","label":"gemini-v3","repeats":3,"judge":true,"delay":"0s","overrides":{"promptVersion":"v3","retrievalMode":"vector","topK":5,"similarityThreshold":0.58}}` | **202** `{runId, status:"queued"}` + cabecera `Location` | 404 (conjunto), 409 (hay otra en marcha), 422 |
| `GET /eval/runs` | `?limit=20` | Lista resumida (etiqueta, conjunto, estado, resumen, fechas) | — |
| `GET /eval/runs/{id}` | — | Estado, progreso, `config`, `summary` y `report` al terminar | 404 |
| `GET /eval/runs/{id}/report.json` | — | Informe descargable con la forma de `eval/results/*.json` | 404, 409 si no ha terminado |
| `GET /eval/runs/compare` | `?a={id}&b={id}` | Diferencias por métrica (recuperación, respuestas, abstención, versión vigente, privacidad, fidelidad) y por pregunta (pass rate, estabilidad, rango) | 404, 409 |
| `POST /eval/calibration` | `{"datasets":["main","lexical","conditions"], "offTopic":["…"]}` | Coseno del mejor fragmento por pregunta y por grupo, máximo de ajenas, mínimo de respondibles y **umbral propuesto** con su margen | 503 |

Para calibrar, las preguntas ajenas al corpus (el mundial, la paella, el tiempo en Madrid, la relatividad) forman un **cuarto conjunto** `offtopic.json`, versionado, de modo que la calibración sea reproducible.

**Regla del umbral propuesto** (se fija antes de medir): punto medio entre el máximo de las ajenas y el mínimo de las respondibles, y se avisa si el margen es menor que 0,03. Como en Python, las preguntas del dominio sin respuesta no deciden el umbral: de ellas se encargan el LLM y la validación de citas.

### 10.3 Documentación

- Swagger UI en `/swagger-ui.html` y OpenAPI 3.1 en `/v3/api-docs`.
- Cada endpoint lleva `@Operation` con descripción en español, ejemplos de petición y de respuesta (incluidos "no encontrado" y uno con `redactions`), y las respuestas de error declaradas.
- Un test de integración descarga `/v3/api-docs` y comprueba que están los 12 endpoints y que todos declaran sus errores.

---

## 11. Calidad de las respuestas y privacidad

### 11.1 Defensa en capas contra respuestas inventadas (se mantienen las seis)

| # | Capa | Dónde vive en Java |
|---|---|---|
| 1 | Umbral determinista antes del LLM | `RelevanceGateAdvisor` (umbral por perfil) |
| 2 | Prompt restrictivo y versionado (`answer_v3`) | `prompts/` + `ContextAugmentationAdvisor` |
| 3 | Salida estructurada validada | `ChatClient` hacia `LlmAnswer` + `StructuredOutputValidationAdvisor` |
| 4 | Validación de citas en código | `CitationValidationAdvisor` |
| 5 | Solo documentos vigentes | Filtro `status='current'` en `JdbcChunkStore` |
| 6 | Medición de la fidelidad | CU2: `FaithfulnessJudge` |

### 11.2 Privacidad

- `RegexPrivacyGuard` con el **mismo orden** de detección que Python: correo, CURP (antes que el RFC), RFC, CLABE, tarjeta (13–19 dígitos con Luhn), NSS y teléfono (10 dígitos, o 12 empezando por 52). Admite espacios, guiones, puntos y paréntesis. No toca fechas, importes ni códigos postales.
- Se aplica **antes** del embedding, del prompt y de los logs. `redactions` devuelve los tipos, nunca los valores.
- Las observaciones de Spring AI se configuran para **no registrar el prompt ni la respuesta** (`log-prompt: false`, `log-completion: false`).
- Todos los casos de `tests/unit/test_privacy.py` pasan a un fichero de casos compartido (`parity/privacy-cases.json`) que ejecutan las pruebas Java.
- Límites conocidos (iguales que en Python): no detecta nombres ni direcciones. El enrutado por privacidad (si hay datos personales, usar el modelo local) queda anotado como siguiente paso en Cowork IA.

---

## 12. Observabilidad y resiliencia

- **Logs**: logging estructurado de Spring Boot en formato JSON; `request_id` en el MDC desde un filtro HTTP y en la respuesta (`X-Request-Id`). Una línea por paso del flujo (§5.3).
- **Métricas**: Actuator + Micrometer. Spring AI publica observaciones de chat y embeddings (latencia y tokens por modelo). Métricas propias: `rag.ask` (con las etiquetas `found` y `gate`), `rag.ingest.documents` y `rag.eval.runs`. Exposición Prometheus en `/actuator/prometheus`.
- **Salud**: `/actuator/health` con la base de datos; `readiness` espera a Flyway y a la carga de prompts.
- **Timeouts y reintentos**: timeout de chat y embeddings por configuración (20 s); reintentos con espera exponencial de `spring.ai.retry`. Un `ProviderUnavailableException` del dominio se traduce a 503.
- **Apagado ordenado**: `server.shutdown=graceful`; una evaluación en curso se marca como `failed` (interrumpida) al arrancar de nuevo.

---

## 13. Docker e instalación en servidor

### 13.1 Imagen

- `Dockerfile` **multietapa**:
  1. `maven:3.9-eclipse-temurin-21`: `dependency:go-offline` (capa en caché) y `package -DskipTests`.
  2. `eclipse-temurin:21-jre`: usuario no root (uid 1001), `EXPOSE 8080`, `-XX:MaxRAMPercentage=75` y `HEALTHCHECK` contra `/actuator/health` (con `wget` o una comprobación en Java, sin añadir curl).
- El corpus, los prompts y los conjuntos se **copian en la imagen** como valores por defecto. En el servidor se pueden **montar como volúmenes** para cambiarlos sin reconstruir.
- Etiquetas: `cowork-rag-poc:<versión>` y `:latest`. La versión de la aplicación (`info.app.version`) va en la foto de configuración de cada evaluación.

### 13.2 `compose.yaml` (desarrollo, Docker Desktop)

Servicios:
- `db`: `pgvector/pgvector:pg17`, volumen `pgdata`, `healthcheck` con `pg_isready`, puerto 5433 → 5432.
- `api`: `build: .`, `env_file: .env`, `depends_on: db (service_healthy)`, puerto 8080, `extra_hosts: host.docker.internal:host-gateway` (para llegar a un modelo local en el PC), `healthcheck`.
- `test` (perfil `tools`): ejecuta `./mvnw verify` dentro del contenedor y monta el socket de Docker para Testcontainers.
- `ollama` (perfil `local`, opcional): para probar el perfil `local` sin instalar nada.

### 13.3 `compose.server.yaml` (servidor)

- Usa la imagen publicada (`image: registro/cowork-rag-poc:<versión>`), sin `build`.
- `restart: unless-stopped`, límites de memoria y CPU, logs con rotación (`json-file`, `max-size`, `max-file`).
- La base de datos **no expone puertos** al exterior; solo la API, idealmente detrás del proxy inverso de la casa (TLS fuera de la PoC).
- `API_KEY` obligatoria.
- Un `README` de instalación: requisitos, `.env`, `docker compose -f compose.server.yaml up -d`, primera ingesta, comprobación de salud, actualización de versión y copia de seguridad del volumen.

---

## 14. Estrategia de pruebas y criterios de aceptación

### 14.1 Niveles de prueba

| Nivel | Qué cubre | Herramienta |
|---|---|---|
| Unitarias | Cabecera, estado vigente u obsoleto, troceado, RRF, umbral, validación de citas, snippet, privacidad, métricas, resumen de la evaluación y regla de calibración | JUnit 5 + AssertJ, sin Spring |
| Advisors | Cada advisor aislado y la cadena completa con `FakeChatModel` y `FakeEmbeddingModel`: corte en el umbral **sin llamar al modelo**, reintento de salida inválida → 502, citas descartadas | JUnit + Spring AI con fakes |
| Integración | `JdbcChunkStore` (vector, texto, híbrida, perfiles, cascada, transacción), ingesta completa del corpus, Flyway | Testcontainers con `pgvector/pgvector:pg17` |
| API | Contratos, 422/502/503/409, `snake_case`, OpenAPI completo | `MockMvc` / `RestTestClient` |
| Arquitectura | Reglas de dependencia de §6 | ArchUnit |
| **Paridad** | Java produce lo mismo que Python con las mismas entradas (§14.2) | Fixtures de `src/test/resources/parity/` |
| Evaluación real | CU2 contra el proveedor real (no forma parte de `verify`) | `POST /eval/runs` |

Los tests **nunca llaman a un proveedor real**: usan los perfiles `fake` y `test`.

### 14.2 Pruebas de paridad con Python

Antes de portar cada pieza, se exporta su salida desde el proyecto Python (un script de una sola vez en `nubetec-rag-qa`, fuera de este repo) a JSON:

| Fixture | Contenido | Comparación en Java |
|---|---|---|
| `documents.json` | Los 13 documentos normalizados (contenido, título, metadatos, estado) | Igualdad exacta del texto normalizado y de los metadatos |
| `chunks.json` | Los 67 fragmentos (id, sección, página, texto) | Mismo número, ids, secciones y texto. **Se permite revisar a mano** una diferencia en los PDF si se justifica en `architecture-notes.md` |
| `privacy-cases.json` | Entradas y salidas esperadas de `test_privacy.py` | Igualdad exacta |
| `header-cases.json` | Líneas de cabecera y metadatos esperados | Igualdad exacta |
| `rrf-cases.json` | Listas de entrada y orden fusionado | Igualdad exacta |

### 14.3 Criterios de aceptación de la PoC

Con el perfil `gemini` y la misma configuración que la línea base (`vector`, `top-k` 5, umbral 0.58, `answer_v3`):

| Métrica | Línea base Python | Criterio en Java |
|---|---|---|
| Hit rate@5 (principal · léxico · apartado) | 13/13 · 9/9 · 8/8 | Igual |
| MRR | 1.0 en los tres | Igual |
| Respuestas correctas (3 repeticiones) | 45/45 · 27/27 · 24/24 | Igual (se admite un fallo **solo** en la pregunta 1, conocida como inestable con `flash-lite`) |
| Abstención (13, 14) · versión vigente · privacidad | 6/6 · 9/9 · 3/3 | Igual |
| Fidelidad media (juez) | 0.967 · 0.975 · 0.934 | ≥ 0.95 · ≥ 0.95 · ≥ 0.90 |
| Errores | 0 | 0 |

Los informes de esa línea base, copiados en la fase 0.2, son `eval/baseline-python/faithfulness-vector-v3.json`, `lexical-faithfulness-vector-v3.json` y `conditions-faithfulness-vector-v3.json`.

Además:
- **Intercambiabilidad**: el mismo `docker compose up` arranca y responde con los perfiles `openai`, `anthropic` y `local` cambiando solo `.env`. Para cada uno hay un informe de calibración y otro de evaluación en `eval/results/` (sin criterio de aprobado: son la comparación).
- **Instalación**: la imagen arranca en un servidor limpio con `compose.server.yaml` siguiendo solo el `README`.
- **Documentación**: Swagger UI muestra los 12 endpoints con ejemplos.
- `./mvnw verify` en verde dentro de Docker.

---

## 15. Rendimiento y escalado (fuera de la PoC, previsto en el diseño)

- **Estado**: la API no tiene estado (salvo la evaluación, que vive en Postgres); escala con réplicas detrás de un balanceador.
- **Recuperación**: índice HNSW parcial por perfil cuando el número de fragmentos lo justifique; filtros por metadatos antes de la búsqueda.
- **Ingesta**: pasar a una cola con workers y embeddings por lotes cuando el corpus crezca (Cowork IA tendrá un corpus por empresa).
- **Multiempresa**: añadir `tenant_id` a `documents`, `chunks` y `eval_runs`, y filtrar en el `ChunkStore`. El diseño de puertos lo permite sin tocar los advisors.

---

## 16. Plan por fases

Directorio de trabajo (cerrado en la fase 0.2): `C:\Users\Usuario\Desktop\BSG\clavei-rag-springai`. No es `C:\proyectos\cowork-rag-poc`.

Cada fase es **una rama**. Su spec (`design/fases/`) fija los archivos que se tocan, los comandos exactos (PowerShell 5.1, sin `&&`), la salida esperada y un test de humo. Una fase no empieza hasta que la anterior está fusionada en `main`.

### 16.1 Flujo de Git por fase

```mermaid
gitGraph
  commit id: "main"
  branch fase/1.3-pdf
  checkout fase/1.3-pdf
  commit id: "docs: plan de la fase"
  commit id: "feat: implementación"
  commit id: "test: verificación"
  commit id: "docs: resumen de la fase"
  checkout main
  merge fase/1.3-pdf id: "merge --no-ff"
```

| Paso | Qué se hace | Commit |
|---|---|---|
| 1. Crear la rama | Desde `main` actualizado: `git switch -c fase/<id>-<nombre>` (p. ej. `fase/1.3-pdf`) | — |
| 2. **Primer commit: el plan** | Solo la spec de la fase en `design/fases/<id>-<nombre>.md`: objetivo, archivos, pasos, comandos, salida esperada, test de humo y qué **no** hacer. Sin código. | `docs(phase-<id>): add phase plan` |
| 3. Desarrollo | Los pasos de la spec, en orden. Uno o varios commits pequeños con sentido propio. Si una medida obliga a corregir algo, la corrección va en su propio commit con el motivo. | `feat(…)`, `test(…)`, `fix(…)` |
| 4. **Último commit: el resumen** | Sección **"Resumen"** al final de la spec de la fase: qué se hizo, salida real del test de humo, desviaciones respecto al plan y su motivo, cifras medidas y pendientes para fases siguientes. Además, las decisiones que afecten a otras fases se copian a `design/architecture-notes.md`. | `docs(phase-<id>): add phase summary` |
| 5. Fusionar | Revisión del diff completo de la rama y `git merge --no-ff` en `main`, para que la fase quede como un bloque en el historial (plan → trabajo → resumen). Sin *squash*: se perderían el plan y el resumen como commits propios. | Commit de merge `Merge phase <id>: <nombre>` |

**Reglas**:
- La rama nunca mezcla dos fases. Si aparece trabajo de otra fase, se anota como pendiente en el resumen.
- Una sub-fase de corrección (p. ej. `1.3.1`) es **su propia rama**, con su plan y su resumen, como las fases `x.y.1` de `nubetec-rag-qa`.
- El resumen se escribe **después** de pasar el test de humo, con la salida real copiada, no la esperada.
- La plantilla de la spec (`design/fases/_plantilla.md`) lleva ya las dos secciones fijas: "Plan" arriba y "Resumen" vacía abajo.
- El comando de Cursor `/siguiente-fase` lee la spec de la rama actual y se detiene si la rama no se llama `fase/<id>-…` o si falta el commit de plan.

| Fase | Contenido | Verificación (test de humo) |
|---|---|---|
| **0.1** Entorno | Docker Desktop, Git, carpeta `C:\Users\Usuario\Desktop\BSG\clavei-rag-springai`, `git init` con un commit inicial en `main` (solo `README.md` mínimo) para poder ramificar; comprobar que `pgvector/pgvector:pg17` y `maven:3.9-eclipse-temurin-21` se descargan. Es la única fase cuyo plan y resumen van directamente en `main`, porque la rama aún no puede existir. | `docker run --rm maven:3.9-eclipse-temurin-21 mvn -v` muestra Java 21; `git log` muestra el commit inicial |
| **0.2** Paquete Cursor | `AGENTS.md` (Java, con el flujo de ramas de §16.1), reglas `.mdc`, comandos, plantilla de spec con "Plan" y "Resumen", este plan en `design/PLAN.md`, `.gitignore` (bloquea `.env`), copia de `docs/`, `prompts/`, `eval/datasets/` y `eval/baseline-python/` | `git status` limpio; 13 documentos y 4 prompts versionados; la rama tiene el commit de plan y el de resumen |
| **0.3** Esqueleto | `pom.xml` con BOM y versiones de §7, aplicación vacía, Actuator, springdoc, `Dockerfile`, `compose.yaml` (db + api + test) | `docker compose up -d --wait api`; `/actuator/health` = UP; `/swagger-ui.html` carga |
| **0.4** Dominio y puertos | `record`s del dominio, puertos, excepciones; ArchUnit con las cuatro reglas | `docker compose run --rm test` verde; ArchUnit falla si se viola una regla (probado a propósito) |
| **0.5** Configuración | `RagProperties` validado, perfiles `fake`/`gemini`/`openai`/`anthropic`/`local`, fakes de `ChatModel` y `EmbeddingModel`, reglas de coherencia | La aplicación arranca con `fake`; con un umbral vacío en `gemini` **no arranca** y el mensaje lo dice |
| **1.1** Fixtures de paridad | Script de exportación en el repo Python (fuera de este repo) y JSON en `src/test/resources/parity/` | Los 5 fixtures existen y están versionados |
| **1.2** Cabecera y Markdown | `HeaderParser`, `MarkdownLoader`, cálculo de estado | Paridad de cabeceras y de los 10 Markdown; `04` queda obsoleto frente a `03` |
| **1.3** PDF | `PdfLoader` con PDFBox: líneas con tamaño y posición, títulos por tamaño, tablas, unión de líneas | Paridad de los 3 PDF (o diferencias justificadas en `architecture-notes.md`) |
| **1.4** Troceado | `SectionChunker` con la estimación de tokens | Paridad: 67 fragmentos, mismos ids y secciones |
| **1.5** Almacén | Flyway `V1`, `JdbcChunkStore` (registro, fragmentos, embeddings por perfil, búsquedas vectorial y de texto) | Integración con Testcontainers verde |
| **1.6** Ingesta | `IngestionService`, `ProfileEmbedder` (tareas documento/pregunta + L2), `POST /ingest`, `GET /documents` | Con `gemini`: 13 documentos → 67 fragmentos; segunda ingesta = todo `unchanged` |
| **2.1** Recuperación | `VectorDocumentRetriever`, `HybridDocumentRetriever` (RRF), `POST /debug/retrieve` | Paridad RRF; con Gemini, los cosenos de las preguntas de la fase 2.1 de Python dentro de ±0,01 |
| **2.2** Prompts y advisors | `FilePromptRepository`, los seis advisors, `RagQueryService`, `POST /ask`, `POST /debug/generate`, `ApiExceptionHandler` | Pruebas de la cadena con fakes; con Gemini, las preguntas 4, 13 y 15 de la evaluación responden como en Python |
| **2.3** Privacidad | `RegexPrivacyGuard` y `PrivacyAdvisor`; logs sin datos personales | Paridad de privacidad; el log muestra `Mi RFC es [RFC]…` |
| **3.1** Métricas y ejecutor | Conjuntos, `Metrics`, `EvalRunner` (recuperación 1 vez + N repeticiones) | Unitarias con fakes; resumen idéntico a `summarize()` de Python con el mismo informe de entrada |
| **3.2** Juez | `FaithfulnessJudge` (`Evaluator`), `judge_v1.md`, modelo por `ChatOptions` | Unitarias con fakes; con Gemini, el juez marca la causa inventada de la pregunta 4 con `answer_v2` |
| **3.3** API de evaluación | Flyway `V2`, `EvalRunService` asíncrono, semáforo, endpoints `eval/*`, exportación | Lanzar una ejecución con `repeats=0`; 409 si se lanza otra; informe exportado |
| **3.4** Línea base Gemini | Evaluación completa de los tres conjuntos con juez | Se cumplen los criterios de §14.3; informes en `eval/results/` |
| **3.5** Calibración y comparación | `offtopic.json`, `POST /eval/calibration`, `GET /eval/runs/compare` | Con Gemini, el umbral propuesto queda entre 0.552 y 0.641 |
| **3.6** Otros proveedores | Perfiles `openai`, `anthropic` y `local`: ingesta (solo embeddings nuevos), calibración y evaluación | Un informe de calibración y otro de evaluación por perfil; comparativa en `architecture-notes.md` |
| **4.1** Observabilidad | Logs por paso, métricas propias, `X-Request-Id`, Prometheus | Una pregunta produce 6 líneas de log con el mismo `request_id` |
| **4.2** Servidor | `compose.server.yaml`, API key, `README` de instalación, imagen etiquetada | Instalación desde cero siguiendo solo el `README` |
| **4.3** Documentación final | `README.md` y `ARCHITECTURE.md` con resultados medidos y comparativa de proveedores | Revisión: toda cifra apunta a un informe de `eval/results/` |

**Hitos de demostración**:
- **H1** (tras 2.3): CU1 completo con Gemini y paridad con Python.
- **H2** (tras 3.5): CU2 completo, línea base y calibración.
- **H3** (tras 4.2): intercambio de proveedor en directo e instalación en servidor.

---

## 17. Riesgos y mitigaciones

| Riesgo | Impacto | Mitigación |
|---|---|---|
| El lector de PDF de PDFBox no reproduce la heurística de PyMuPDF (tamaños, orden, tablas) | Fragmentos distintos → peor recuperación | Paridad exacta como objetivo (fase 1.3); fase propia con margen; diferencias revisadas a mano y anotadas; la evaluación de 3.4 decide |
| Una opción de un proveedor (tareas de embedding de Gemini, `dimensions`) no está expuesta en el starter 2.0.2 | Cosenos distintos y umbral inválido | Comprobar en 0.5 y 1.6; si falta, `ProfileEmbedder` usa el SDK oficial del proveedor solo para ese caso, detrás del mismo puerto |
| El advisor de umbral no puede cortar la cadena como se espera | El LLM se llama siempre | Test específico en 2.2 que cuenta las llamadas al `FakeChatModel`; plan B: el umbral en `RagQueryService` antes de invocar el `ChatClient`, sin cambiar el resto |
| Salida estructurada distinta entre proveedores (Anthropic, modelos locales) | 502 frecuentes | `StructuredOutputValidationAdvisor` con un reintento; métrica de errores en CU2; anotar por perfil |
| Los modelos locales con poca VRAM son lentos para una evaluación con 3 repeticiones | Evaluaciones de horas | `repeats` y `delay` configurables; evaluar primero con `repeats=1` |
| El juez del mismo proveedor sesga la fidelidad | Fidelidad inflada | Juez siempre con un modelo superior; el informe marca la "autoevaluación" (§9.4) |
| Cambios entre versiones de Spring AI 2.0.x | Roturas al actualizar | Versiones fijadas en el `pom.xml`; leer las notas de actualización antes de subir |
| Cuotas del proveedor durante la evaluación | Errores 429 | Una ejecución a la vez, `delay` entre llamadas y reintentos con espera |

---

## 18. Supuestos y puntos a verificar

| # | Supuesto o punto abierto | Se cierra en |
|---|---|---|
| S1 | La PoC sigue usando el corpus y las preguntas de Nubetec tal cual (incluidos los identificadores mexicanos de privacidad). **Cerrado en la fase 0.2:** se copian `docs/`, `prompts/answer_v1.md`…`judge_v1.md` y los tres conjuntos desde `nubetec-rag-qa` en `8b391b1`, con el mismo SHA-256. El JSON de los conjuntos no se edita; solo cambia el nombre de archivo (anexo A). | Fase 0.2 |
| S2 | Nombres exactos de las propiedades de Google GenAI, Anthropic y Ollama en Spring AI 2.0.2 | Fase 0.5 |
| S3 | El starter de Google GenAI expone el tipo de tarea del embedding (documento/pregunta) y `dimensions` | Fase 1.6 |
| S4 | El modelo local y su servidor (vLLM u Ollama) y la GPU para el perfil `local` | Fase 3.6 |
| S5 | Proveedor y modelo de embeddings para el perfil `anthropic` (Gemini u OpenAI) | Fase 3.6 |
| S6 | Registro de imágenes de destino para el servidor (Docker Hub privado, GitLab, Harbor…) | Fase 4.2 |
| S7 | Si la API key técnica basta en el servidor de pruebas o hace falta algo más | Fase 4.2 |
| S8 | Nombre definitivo del repositorio y del paquete Java. **Cerrado en la fase 0.2:** el directorio es `C:\Users\Usuario\Desktop\BSG\clavei-rag-springai` (no se renombra). Artifact Maven `cowork-rag-poc`. Paquete `es.clavei.coworkrag`. | Fase 0.2 |

Versiones (anotado en la fase 0.2, no es un supuesto abierto): Spring Boot se queda en 4.1.2 y Spring AI en 2.0.2. Hay publicaciones posteriores en Maven Central (Boot 4.2.0, Spring AI 2.0.3 y 2.1.0, 19 nov 2026) que esta PoC no adopta.

---

## Anexo A — Formato de los conjuntos de evaluación

Se conserva el formato de `nubetec-rag-qa`. Copia de la fase 0.2, contenido idéntico al commit `8b391b1`:

| Origen | Destino | Preguntas |
|---|---|---|
| `eval/questions.json` | `eval/datasets/main.json` | 15 |
| `eval/questions_lexical.json` | `eval/datasets/lexical.json` | 9 |
| `eval/questions_conditions.json` | `eval/datasets/conditions.json` | 8 |

```json
{
  "description": "…",
  "questions": [
    {"id": 1, "category": "nominal | limite | trampa",
     "question": "¿Cuántos días de vacaciones tengo en mi primer año?",
     "expected_docs": ["02"],
     "expected_found": true,
     "expected_content": [["12 días", "12 dias"], ["hasta 5", "5 días"]],
     "forbidden_content": [],
     "forbidden_docs": [],
     "current_version": false,
     "expected_redactions": []}
  ]
}
```

- `expected_docs` son prefijos del `doc_id` (`"02"` encaja con `02-politica-vacaciones.md`).
- `expected_content`: cada grupo debe tener al menos una alternativa contenida en la respuesta (sin distinguir mayúsculas). **Subcadenas planas, nunca expresiones regulares.**
- Los informes de `eval/results/` del proyecto Python se copian a `eval/baseline-python/` con el mismo nombre de archivo. `eval/results/` de esta PoC queda vacío hasta que una ejecución se exporte.

## Anexo B — Glosario

| Término | Significado |
|---|---|
| Advisor | Pieza de Spring AI que intercepta la petición y la respuesta de un `ChatClient`; encadenados forman el flujo |
| Perfil de embeddings | Proveedor + modelo + dimensión; cada uno con sus vectores y su umbral |
| Umbral (gate) | Coseno mínimo del mejor fragmento para llamar al LLM |
| Hit rate@k / MRR | Proporción de preguntas con un fragmento esperado entre los `k` primeros / media de 1/rango |
| Fidelidad | Proporción de afirmaciones de la respuesta respaldadas por las fuentes citadas |
| Paridad | Que Java produzca lo mismo que Python con las mismas entradas |
| RRF | Reciprocal Rank Fusion: fusiona listas ordenadas usando solo los rangos |
