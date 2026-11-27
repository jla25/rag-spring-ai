# AGENTS.md — cowork-rag-poc

PoC de RAG y evaluación sobre la documentación interna de Nubetec, orquestada con Spring AI. Especificación completa: `design/PLAN.md`.

## Cómo se trabaja en este repositorio
- El trabajo avanza por **fases**. Cada fase tiene su spec en `design/fases/X.Y-*.md`.
- Implementa **solo** la fase indicada, siguiendo sus pasos en orden. No adelantes trabajo de fases siguientes.
- Si un paso falla, **DETENTE** y reporta `FALLO X.Y.N: <descripción>`. No improvises arreglos.
- **Nunca** hagas `git commit`, `git push` ni cambies de rama. Los commits los hace la persona tras revisar el diff.
- No modifiques archivos de fases anteriores salvo que la spec de la fase lo indique.
- Cada fase, desde la 0.2, es una rama `fase/<id>-<nombre>`. Empieza con un commit de plan (`docs(phase-<id>): add phase plan`) y termina con un commit de resumen (`docs(phase-<id>): add phase summary`). La fase 0.1 es la excepción: plan y resumen van en `main`.
- `/siguiente-fase` se detiene si la rama no se llama `fase/<id>-…` o si falta el commit de plan.

## Entorno
- Windows 11 · PowerShell 5.1 · ruta raíz `C:\Users\Usuario\Desktop\BSG\clavei-rag-springai`.
- PowerShell 5.1 **no** admite `&&`: encadena con `;` y comprueba `$LASTEXITCODE`.
- **Todo se ejecuta dentro de Docker** (Java 21 y Maven en la imagen). No hace falta Java ni Maven en la máquina. El `compose` de la aplicación llega en la fase 0.3.
- Crea y edita archivos con las herramientas de edición del editor, no con `Set-Content` / `Out-File` (en PowerShell 5.1 escriben UTF-16).

## Comandos (disponibles a partir de la fase 0.3)
- Levantar API y base de datos: `docker compose up -d --wait api`
- Tests: `docker compose run --rm test`
- Parar: `docker compose down`

## Stack fijado
Java 21 · Spring Boot 4.1.2 · Spring AI 2.0.2 · PostgreSQL 17 + pgvector · Apache PDFBox 3 · springdoc-openapi 3.x.
No añadas dependencias que la spec de la fase no indique. No subas Spring Boot ni Spring AI sin leer las notas de actualización y anotarlo en `design/architecture-notes.md`.

## Identidad
- Directorio de trabajo: `C:\Users\Usuario\Desktop\BSG\clavei-rag-springai`
- Artifact Maven: `cowork-rag-poc`
- Paquete Java: `es.clavei.coworkrag`
- Línea base Python: `nubetec-rag-qa` en `8b391b1`

## Idioma
Código, identificadores y mensajes de commit en inglés. Documentación (`README.md`, `design/`) y comentarios en español.
