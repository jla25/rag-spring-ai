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
