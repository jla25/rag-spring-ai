# Revisar el diff de la fase actual

El texto que sigue al comando es el número de fase (por ejemplo `1.1`).

Revisa `git diff` y `git status` contra `design/fases/<fase>-*.md` y `.cursor/rules/`. No modifiques nada: solo informa.

Devuelve una tabla con estas comprobaciones (OK / PROBLEMA + archivo y línea):

1. Solo se han tocado los archivos que lista la spec.
2. `domain` no importa Spring, Spring AI, JDBC, `adapters`, `application`, `api` ni `config`.
3. `application` y `evaluation` no dependen de `adapters`, `config` ni `api`.
4. `api` no depende de `adapters`.
5. Solo `config` lee propiedades (`@Value`, `Environment`). No hay configuración incrustada en el código (modelos, umbrales, top-k, rutas, timeouts).
6. No hay prompts incrustados en el código.
7. No hay claves ni secretos en archivos versionados; no existe `.env` en el diff.
8. Existen los tests que pide la spec y no llaman a un proveedor real (perfil `fake` o `test`).
9. No se han añadido dependencias fuera de las que lista la spec.
10. No se ha adelantado trabajo de fases siguientes.
11. `docs/`, `prompts/` y `eval/datasets/` no cambian de contenido respecto a la copia de `8b391b1`, salvo que la spec lo diga.

Termina con una línea: `REVISION <fase>: LIMPIA` o `REVISION <fase>: <n> PROBLEMAS`.
