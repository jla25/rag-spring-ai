# Notas de arquitectura

Registro de decisiones que afectan a más de una fase. Cada entrada dice cuándo se cerró y por qué.

## 0.2 — Directorio de trabajo

El documento de requisitos situaba la PoC en `C:\proyectos\cowork-rag-poc`. El repositorio vive en `C:\Users\Usuario\Desktop\BSG\clavei-rag-springai`, que es el workspace abierto en Cursor. No se mueve el árbol.

## 0.2 — Identidad (S8)

- Artifact Maven: `cowork-rag-poc`
- `groupId`: `es.clavei`
- Paquete Java: `es.clavei.coworkrag`

El nombre de la carpeta no cambia.

## 0.2 — Corpus de Nubetec (S1)

Se sigue usando el corpus, los prompts y las preguntas de `nubetec-rag-qa` en `8b391b17fdb29b08c8a7b267c899d9777bd0df8d`, incluidos los identificadores mexicanos de los casos de privacidad. El texto no se reescribe.

Los conjuntos cambian de ruta y de nombre de archivo, no de contenido:

| Origen en `8b391b1` | Destino en esta PoC | Preguntas |
|---|---|---|
| `eval/questions.json` | `eval/datasets/main.json` | 15 |
| `eval/questions_lexical.json` | `eval/datasets/lexical.json` | 9 |
| `eval/questions_conditions.json` | `eval/datasets/conditions.json` | 8 |

Los 13 informes de `eval/results/` se copian a `eval/baseline-python/` con el mismo nombre. La línea de aceptación de la sección 14.3 del plan son `faithfulness-vector-v3.json`, `lexical-faithfulness-vector-v3.json` y `conditions-faithfulness-vector-v3.json`.

## 0.2 — Versiones fijadas

Spring Boot **4.1.2** y Spring AI **2.0.2**. Están en Maven Central y son las que ya usa `cowork-ia`. El 19 nov 2026 Central también publica Spring Boot 4.2.0 y Spring AI 2.0.3 / 2.1.0. Esta PoC no sube de versión hasta leer las notas de actualización y anotarlo aquí.

## 0.3 — springdoc 3.2.0

`springdoc-openapi-starter-webmvc-ui` queda en **3.2.0**. Esa versión declara Spring Boot 4.1.2. La 3.2.1 (21 nov 2026) declara Spring Boot 4.2.0, así que no entra.

## 0.3 — Starters de proveedor, más adelante

El esqueleto importa el BOM de Spring AI 2.0.2 y no declara `spring-ai-starter-model-openai`, `anthropic`, `google-genai` ni `ollama`. Sin un perfil, esos starters se autoconfiguran y la aplicación no arranca si falta la clave. Entran en la fase 0.5, con `spring.ai.model.*=none` para los que no estén activos. PDFBox, el cliente Java de pgvector y Testcontainers siguen fuera hasta la fase que los usa.

## 0.4 — ArchUnit con JUnit 6

La dependencia de test es `com.tngtech.archunit:archunit-junit6` **1.5.1**. El plan nombraba `archunit-junit5`. Spring Boot 4.1.2 trae JUnit Jupiter 6.0.3, y ArchUnit 1.5.1 usa `archunit-junit6` para ese motor.

Las reglas de `application`, `evaluation` y `api` llaman a `allowEmptyShould(true)`. ArchUnit 1.5 falla un `should()` que no encuentra clases, y esos paquetes todavía no existen. Los tests no entran en el análisis (`ImportOption.DoNotIncludeTests`): `ChunkTest` está en el paquete `domain` y usa JUnit.

## 0.5 — Propiedades de Spring AI 2.0.2 (S2)

Los nombres salen de `spring-configuration-metadata.json` de los jars 2.0.2, no del ejemplo anidado `options` de la sección 9.3. `spring.ai.chat.observations.log-prompt` y `log-completion` existen y quedan en `false`.

| Uso | Propiedad |
|---|---|
| Activar el chat | `spring.ai.model.chat` |
| Embeddings de Google | `spring.ai.model.embedding.text` = `google-genai` |
| Embeddings de OpenAI y de Ollama | `spring.ai.model.embedding` (el starter no mira `.text`) |
| Google | `spring.ai.google.genai.api-key`, `chat.model`, `chat.temperature`, `embedding.text.model`, `embedding.text.dimensions` |
| Anthropic | `spring.ai.anthropic.api-key`, `chat.model`. No se escribe temperatura: la propiedad existe y el starter la ignora |
| OpenAI, embeddings | `spring.ai.openai.embedding.model`, `spring.ai.openai.embedding.dimensions` |
| Ollama | `spring.ai.ollama.base-url`, `chat.model`, `embedding.model` |

`spring.ai.openai.embedding.options.*` y `spring.ai.ollama.embedding.options.model` también están en los metadatos. No se usan. El archivo común pone `spring.ai.model.embedding` y `spring.ai.model.embedding.text` en `none`; si la segunda queda sola, OpenAI y Ollama se autoconfiguran igual (`matchIfMissing = true`).

`spring.ai.google.genai.embedding.text.task-type` está en los metadatos y no se configura. S3 sigue abierto para la fase 1.6, igual que la sonda de dimensión contra `embedding_profiles`. Un `judge-model` vacío no marca autoevaluación: eso es el informe de la fase 3.

## 0.5 — El chequeo no entra por el fichero `.imports`

La interfaz que Spring Boot 4.1.2 invoca es `org.springframework.boot.EnvironmentPostProcessor`, no `org.springframework.boot.env.EnvironmentPostProcessor`. El `spring-boot-maven-plugin` deja `META-INF/spring/*.imports` en la raíz del jar ejecutable, fuera de `BOOT-INF/classes`, y el lanzador no lo lee. `CoworkRagApplication` registra `RagEnvironmentCheck` como `ApplicationListener`. El fallo ocurre en `prepareEnvironment`, antes de Flyway y antes de la línea que anuncia el perfil activo.

## 1.2 — El estado cruzado vive en el dominio

`DocumentStatuses` está en `domain.model`. `fromHeader` es el estado de una cabecera. `resolveAcross` marca obsoleto todo documento cuyo código tiene otra versión más alta en el lote. La ingesta de la fase 1.6 vive en `application` y no puede depender de `adapters`, así que estas dos funciones no se quedan en el loader.

`HeaderParser`, `DocumentAssembly` y `MarkdownLoader` están en `adapters.loaders`. `DocumentAssembly.build` es el que usará `PdfLoader` en la fase 1.3. El loader solo aplica el estado de la cabecera. El cruce entre documentos es un paso posterior, cuando el lote ya está cargado.

## 1.3 — PDFBox extrae; la heurística es la de Python

`PdfLineExtractor` es un `PDFTextStripper` de Apache PDFBox **3.0.5** (propiedad `pdfbox.version` del `pom.xml`). Abre el archivo con `Loader.loadPDF`. Da a cada línea texto, tamaño en puntos (`TextPosition.getFontSizeInPt`), x/y (`getXDirAdj`, `getYDirAdj`, `getWidthDirAdj`), negrita (peso ≥ 700 o el nombre de la fuente contiene `Bold`) y un índice de bloque (`writeParagraphSeparator`). `PdfNormalizer` no importa PDFBox: es `_normalize_page` de `pdf.py` (títulos 20/15 pt, viñeta `•`, tablas por columnas, unión de líneas del mismo bloque).

`PagePdfDocumentReader` y Tika no entran: pierden tamaño y posición (D8).

Paridad del `content` de los tres PDF del corpus: exacta. El sha256 es el de los bytes crudos y no depende del extractor.

## 1.4 — Tokens ≈ palabras × 1,3

`SectionChunker.estimateTokens` replica `estimate_tokens` de Python: `ceil(palabras × 1,3)`, con el `split` que parte por cualquier blanco. No se usa el tokenizador del modelo ni un `TokenCountEstimator` de Spring AI: la paridad con `chunks.json` depende de esta cifra.

`maxTokens` y `overlapTokens` entran por constructor. El bean y `RagProperties.chunking` se cablean en la fase 1.6.

## 1.5 — Embeddings por perfil; JDBC propio

`JdbcChunkStore` usa `JdbcClient` y Flyway `V1`, no `PgVectorStore` de Spring AI (D5). Los vectores viven en `chunk_embeddings` por `profile_id`. La columna es `vector` sin dimensión; el tamaño lo comprueba el código contra `embedding_profiles`. La búsqueda es coseno exacto, como en Python.

Cliente Java: `com.pgvector:pgvector` 0.1.6. Testcontainers 2: artefacto `testcontainers-postgresql`, imagen `pgvector/pgvector:pg17`.

El servicio `test` de Compose monta el socket de Docker y, en Docker Desktop, no puede abrir el puerto publicado de Ryuk en `172.17.0.1`. Por eso lleva `TESTCONTAINERS_RYUK_DISABLED=true` y `TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal`.

## 1.6 — Ingesta, perfil de embeddings y S3

`IngestionService` vive en `application` y solo habla con puertos. `ProfileEmbedder` envuelve el `EmbeddingModel` de Spring AI: lotes de 100 y L2. El `profile_id` es `{proveedor}:{modelo}:{dimensión}`.

S3: `EmbeddingOptions` 2.0.2 no lleva tipo de tarea. Las propiedades YAML de Google sí (`task-type`, `dimensions`), pero `GoogleGenAiTextEmbeddingModel` / `GoogleGenAiTextEmbeddingOptions` no están en `spring-ai-google-genai` 2.0.2. Esta fase no añade el SDK oficial. La ingesta verificada es la del perfil `fake`.

Un documento con el mismo SHA-256 no se vuelve a trocear; si el perfil activo no tiene vectores, solo se calculan esos (`chunksMissingEmbeddings` + `saveEmbeddings`).

`@WebMvcTest` vive en `spring-boot-starter-webmvc-test`. En Boot 4.1.2 ya no entra con `spring-boot-starter-test` (módulo partido, igual que ArchUnit en 0.4). Scope `test`.

## 2.1 — Recuperación, RRF y DocumentRetriever

`spring-ai-rag` 2.0.2 entra por `DocumentRetriever` y `Query`. No se usa `VectorStoreDocumentRetriever` (habla con `VectorStore`; el almacén es `JdbcChunkStore`) ni `RetrievalAugmentationAdvisor` (fase 2.2).

El puerto de dominio es `ChunkRetriever` (`RetrievedChunk` con puntuaciones). Los adaptadores implementan también `DocumentRetriever` para los advisors. RRF es el de Python: `1/(k+rank)`, empate por `chunk_id`. Paridad: `rrf-cases.json`.

La verificación Gemini ±0,01 de la fila 2.1 no corre en `docker compose run --rm test`: la ingesta automatizada sigue en `fake` (S3). El pipeline usa `FakeEmbeddingModel`.

## 2.2 — Prompts, advisors y POST /ask

La consulta la orquesta `ChatClient` con advisors propios (`es.clavei.coworkrag.rag.advisor`). No se usa `RetrievalAugmentationAdvisor`: el umbral tiene que cortar la cadena sin llamar al modelo, y `BaseAdvisor` de Spring AI 2.0.2 siempre llama a `nextCall`. `RelevanceGateAdvisor` implementa `CallAdvisor` y, si no pasa, no sigue.

`StructuredOutputValidationAdvisor` valida un JSON Schema en snake_case (`cited_chunk_ids`, el de `prompts/answer_v*.md`). `maxRepeatAttempts(1)` son dos intentos; si siguen inválidos el advisor no lanza, y `RagQueryService` lo convierte en `InvalidLlmOutputException` (502). El `LlmAnswer` del dominio no lleva Jackson.

`FilePromptRepository` lee `prompts/<nombre>_<versión>.md`. Los placeholders son `{{context}}` / `{{question}}` (los ficheros no se reescriben). En 2.2 el `PrivacyGuard` es `NoopPrivacyGuard`; el regex va en 2.3.

Las preguntas 4, 13 y 15 con Gemini no corren en `docker compose run --rm test` (perfil `fake`).

## 2.3 — RegexPrivacyGuard

Mismos patrones, orden y Luhn que `nubetec-rag-qa` `regex_guard.py`. En Java, CURP/RFC llevan `CASE_INSENSITIVE | UNICODE_CASE` y el número, CURP y RFC llevan `UNICODE_CHARACTER_CLASS` para que `\w` y `\b` coincidan con Python 3.

`PrivacyGuards.create(rag.privacy.enabled)` elige Regex o Noop. `PrivacyAdvisor` registra la pregunta solo si el filtro está activo, y ya enmascarada. `RetrievalService` también enmascara antes de embeber (`POST /debug/retrieve`). El corpus no se enmascara.

## 3.1 — Métricas y EvalRunner

`evaluation` carga `eval/datasets/*.json` (sin reescribirlos) y puntúa como `metrics.py` / `runner.py`: prefijos de documento, subcadenas planas, recuperación una vez con la pregunta ya enmascarada, N repeticiones de `askTraced`. Un `RagException` no detiene el conjunto. `summarize` usa los mismos denominadores que Python (un miss de recuperación entra en el MRR como 0; un error cuenta en el total y no en los aciertos de `found`/`content`). El juez y la API quedan para 3.2 y 3.3.

## 3.2 — Juez de fidelidad

`FaithfulnessJudge` está en `evaluation` e implementa `Evaluator`. El `ChatClient` del juez no lleva los advisors de la consulta. La puntuación es `respaldadas / total` en código (`EvalRunner.round`). En Spring AI 2.0.2, `ChatClientRequestSpec.options` recibe el `ChatOptions.Builder` (`ChatOptions.builder().model(...)`), no el objeto ya construido. Solo se pone si `rag.eval.judge-model` no está en blanco; si lo está, se usa el modelo de chat y `selfEvaluation()` es verdadero. El texto «autoevaluación» del informe es de la fase 3.3. No se usa `FactCheckingEvaluator`. La pregunta 4 con Gemini y `answer_v2` no corre en `docker compose run --rm test` (perfil `fake`).

## 3.3 — API de evaluación

`EvalRunService` vive en `application` y persiste en `JdbcEvalRunStore` (`V2__eval.sql`). El semáforo del proceso y el índice único `eval_runs_one_active` impiden dos ejecuciones `queued` o `running`. Al arrancar, las dos pasan a `failed` con `interrumpida por reinicio` (el plan solo nombraba `running`; `queued` también bloquearía el índice). La foto la construye `config` (`EvalSnapshots`): claves de Python más `embeddings_provider`, `embeddings_dimension` y `application_version`. Juez pedido con `judge-model` en blanco → `config.self_evaluation` = `autoevaluación`. Comparar y calibrar quedan en 3.5. Los informes no se escriben en `eval/results/` hasta 3.4.

