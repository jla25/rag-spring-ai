# Ejecutar la siguiente fase

El texto que sigue al comando es el número de fase (por ejemplo `1.1`).

1. Lee `AGENTS.md` y la spec `design/fases/<fase>-*.md` completa.
2. Comprueba la rama con `git branch --show-current`. Tiene que llamarse `fase/<id>-…`. La fase 0.1 es la excepción y ya está en `main`. Si el nombre no coincide, reporta `FALLO <fase>.0: la rama no se llama fase/<id>-…` y DETENTE.
3. Comprueba que el historial ya contiene el commit de plan de esta fase (`docs(phase-<id>): add phase plan`). Si falta, reporta `FALLO <fase>.0: falta el commit de plan` y DETENTE.
4. Comprueba que la fase anterior indicada en la cabecera está completada. Si no, reporta `FALLO <fase>.0: la fase anterior no está completada` y DETENTE.
5. Antes de escribir nada, presenta el plan: lista de archivos que vas a crear o modificar y los pasos de la spec. **Espera mi aprobación.**
6. Ejecuta los pasos EN ORDEN. Tras cada comando, compara la salida con el resultado esperado de la spec.
7. Si un resultado no coincide, aplica la rama "Si el resultado es diferente" de la spec. Ante un FALLO, DETENTE y reporta el texto exacto. No improvises arreglos.
8. Al terminar, ejecuta el test de humo y muestra su salida literal.
9. Si imprime `OK: FASE <fase> COMPLETADA`, muestra el mensaje de commit de la spec para que la persona haga el commit. **No hagas commit, push ni cambies de rama.**
