# Decisiones de funcionalidad para Pendiente 5

Fecha: 2026-11-25. El usuario indicó que para este trabajo práctico se deben tratar estas decisiones como aprobadas, sin requerir aprobación formal de la cátedra. Estas decisiones locales guían al código y prevalecen sobre las marcas `[PROPUESTA]` y `[A DEFINIR]` para esta implementación; los documentos de referencia se conservan sin alterar.

## Votación y muerte súbita

- Las sesiones normales dejan de admitir votos al vencerse o cuando Debate pasa a `VOTACION`. La transición cierra todas las sesiones normales abiertas en Voting.
- El empate de las series normales abre muerte súbita por cinco minutos. Solo reciben votos allí los debatientes empatados en cabeza; los votos de la ronda extra se suman a los anteriores.
- Si al finalizar hay empate en el primer puesto, el resultado no incluye ganador y su outcome es `DRAW`. Las posiciones se calculan por cantidad total: un empate parcial comparte posición y las posiciones siguientes siguen competencia (1, 1, 3). Solo se marca el resultado Elo como empate global cuando todos los debatientes comparten posición.

## Elegibilidad y ventanas

- Mediadores de debates rankeados pueden mediar una sala cuya etapa sea igual o inferior a la etapa MQ que tienen en esa categoría. La etapa de sala se deriva del promedio entero, truncado hacia abajo, de DQ de los debatientes aceptados al momento de asignación. Los pisos de etapa son 0, 2400, 3600, 6000 y 10800. En debates casuales no se exige MQ.
- Los debates casuales completados incrementan el contador individual de su categoría. Antes de competir rankeado se requieren cinco en esa misma categoría.
- El primer contacto autenticado al crear o inscribirse aprovisiona el perfil y su elegibilidad de categoría en User (JIT). Los claims de identidad se propagan solo desde Debate hacia el endpoint interno protegido por `service`.
- El alta de votantes termina en el primero de T+10 minutos o apertura de la primera sesión. Calificar al mediador está permitido durante diez minutos desde el recuento final; después se rechaza.
- La extensión se permite una única vez una vez cumplido el horario vigente; se rechaza si invade compromisos posteriores del mediador o de cualquier debatiente aceptado.

## Elo, empates y penalizaciones

- Tres debatientes con puestos distintos conservan RN-ELO-09: 80% del conjunto ganado para el primero, 65% de lo perdido al tercero y el saldo al segundo, con redondeo absorbido por el segundo para conservar el total.
- Cuatro debatientes con puestos distintos usan Elo por pares: cada rival aporta 1 si queda por debajo, 0,5 si comparte puesto o 0 si queda por encima; el ajuste es K por la diferencia entre el resultado promedio y el esperado según el DQ previo. La rama Pendiente 5 proponía repartir las variaciones por bandas; esa alternativa queda pendiente de acuerdo.
- Con cuatro puntajes de 100 DQ y K de 50, los cambios son `+25, +8, −8, −25` sin empate y `+25, 0, 0, −25` con empate en el segundo puesto.
- Los empates parciales usan Elo pairwise estándar: cada par con igual puesto cuenta como medio punto para ambos. No se aplica la redistribución para tres puestos distintos si existe un empate parcial. En un empate global, todos cuentan como medio punto frente a todos; no se aplica redistribución por bandas.
- En una ofensa de debatiente con 3 o 4 participantes, el infractor se evalúa como primer puesto hipotético; con tres se promedian los dos órdenes posibles de los demás. La penalización usa la ganancia Elo hipotética del infractor; el retiro tardío descuenta la mitad y la ausencia la ganancia completa. Mediadores conservan la penalización por máxima diferencia DQ.
- El +5 de K entre 190 y 200 puntos de diferencia se aplica en duelos de dos tanto al debatiente con más DQ como al de menos DQ, conforme al cálculo simétrico actual.
- Si el mediador no cierra ni extiende, el job cierra la discusión automáticamente al llegar al horario vigente y transiciona a `VOTACION`.
- La asistencia queda respaldada por check-in persistido en Debate (GPS o registro manual del mediador); no se agrega pub/sub porque no es necesario para la fuente autoritativa de asistencia.

## Cuenta y rol técnico

- Una cuenta con correo no verificado puede usar las funciones permitidas por estado de cuenta, pero debe verificarlo para votar y calificar al mediador.
- `service` se mantiene como rol técnico para endpoints `/internal/**`; las personas conservan `user` y `admin`. Es un criterio local del TP, adicional a lo enumerado en Contexto.
- Se conserva la gracia de cinco minutos para check-in y resolución de ausencias.
