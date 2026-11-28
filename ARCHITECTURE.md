# Arquitectura — cowork-rag-poc

PoC de RAG sobre el corpus de Nubetec (13 documentos, 67 fragmentos). Stack: Java 21, Spring Boot 4.1.2, Spring AI 2.0.2, PostgreSQL 17 + pgvector. Decisiones fase a fase: [`design/architecture-notes.md`](design/architecture-notes.md). Contrato: [`design/PLAN.md`](design/PLAN.md).

## Puertos y adaptadores

Paquete raíz `es.clavei.coworkrag`.

| Capa | Depende de | Rol |
|---|---|---|
| `domain` | `java.*` | Modelos, puertos, errores. Sin Spring, Spring AI ni JDBC |
| `application` | dominio + Spring AI (`ChatClient`) | Ingesta, consulta, evaluación asíncrona |
| `evaluation` | dominio + application | Métricas, `EvalRunner`, juez, calibración |
| `adapters` | puertos | Loaders, troceado, JDBC, retrievers, embeddings, prompts, privacidad, fakes |
| `api` | application | Controladores, `X-Request-Id`, `X-API-Key`, Prometheus |
| `config` | todo lo anterior | Único sitio que lee propiedades |

ArchUnit comprueba las cuatro reglas. Un adaptador no importa otro adaptador.

## Consulta

`POST /api/v1/ask` orquesta `ChatClient` con advisors propios (`getOrder` menor = más externo). No se usa `RetrievalAugmentationAdvisor`: el umbral tiene que cortar sin llamar al modelo.

1. `PrivacyAdvisor` — enmascara RFC, CURP, correo, etc.
2. `RetrievalAdvisor` — vector (por defecto) o híbrido + RRF
3. `RelevanceGateAdvisor` — si el mejor coseno no llega al umbral, `found=false` sin LLM
4. `CitationValidationAdvisor` — descarta citas no recuperadas
5. `ContextAugmentationAdvisor` — `prompts/answer_v3.md`
6. `StructuredOutputValidationAdvisor` + `JsonFenceAdvisor` — JSON snake_case; el fence Markdown de Gemini se quita antes del validador

Seis líneas de log por pregunta que pasa el umbral (`privacy`, `retrieve`, `gate`, `json`, `llm`, `validate`), mismo `request_id`.

## Embeddings y proveedores

El `profile_id` es `{proveedor}:{modelo}:{dimensión}`. La ingesta con `force=false` solo escribe vectores que faltan.

Gemini no usa `EmbeddingModel` de Spring AI 2.0.2 (S3): `GoogleGenAiDocumentEmbedder` llama al SDK (`RETRIEVAL_DOCUMENT` / `RETRIEVAL_QUERY`, 768, L2). OpenAI y Ollama sí usan `ProfileEmbedder`; en esta PoC no se midieron (harían falta 67 vectores nuevos y calibrar).

Chat y embeddings son independientes. Anthropic (S5) chatea con `claude-haiku-5-5` sobre los vectores de Gemini, umbral 0.58, sin re-vectorizar.

## Comparativa medida

| | Gemini | Anthropic | Python (referencia) |
|---|---|---|---|
| Chat | `gemini-3.5-flash-lite` | `claude-haiku-5-5` | Gemini |
| Embeddings | `gemini-embedding-001` 768 | los de Gemini | los de Gemini |
| `main` hit / MRR / respuestas | 13/13 · 1.0 · 45/45 | 13/13 · 1.0 · 15/15 (`repeats=1`) | 13/13 · 1.0 · 45/45 |
| Fidelidad `main` | **0.963** | **0.969** | 0.967 |
| Fidelidad `lexical` | **0.944** | — | 0.975 |
| Fidelidad `conditions` | **0.861** | — | 0.934 |
| Umbral propuesto | **0.586** | (el de Gemini, 0.58) | 0.58 |

Informes: [`faithfulness-vector-v3.json`](eval/results/faithfulness-vector-v3.json), [`lexical-faithfulness-vector-v3.json`](eval/results/lexical-faithfulness-vector-v3.json), [`conditions-faithfulness-vector-v3.json`](eval/results/conditions-faithfulness-vector-v3.json), [`calibration-gemini.json`](eval/results/calibration-gemini.json), [`anthropic-main.json`](eval/results/anthropic-main.json). Python vive en `eval/baseline-python/`, no en `eval/results/`.

## Servidor

Sin registro remoto (S6): `cowork-rag-poc:0.1.0-SNAPSHOT` en local. `compose.server.yaml` no construye. `API_KEY` obligatoria; `X-API-Key` cubre `/api/**`; health y Swagger no (S7). Volumen `pgdata_server`.

## Pendientes

- OpenAI y Ollama: YAML listo, sin informe.
- Fidelidad lexical 0.944 y conditions 0.861 por debajo de ≥ 0.95 / ≥ 0.90; el juez no se reabrió.
- MCP, UI, multi-tenant y streaming quedan fuera de esta PoC.
