**Changes since release 38**

- **Deck Options has a new layout.** It reads like sentences with the values inside ("New cards per day 20", "Show new cards: after reviews"), and it starts with a **Session Preview**: the first and last cards of today's queue and "Why this order?". If you prefer the old page, turn on **Classic view** at the top; it is remembered for all decks.
- **New Small and Tiny RWKV models.** Tiny is smaller (about 0.75 MB per model instead of 1.3 MB). Because the models changed, kuma3 rebuilds its RWKV state once the first time you open it after this update: wait until the deck counts appear (seconds to a minute or two, longer with a very large history).
- **New option "New cards ignore minimum reviews"** in Daily Limits, next to "Review minimum".
- **FSRS-7: "Use scheduling penalties in FSRS-7 optimization" is now on by default**, as in the desktop fork. You can turn it off in Deck Options > FSRS > Advanced Settings.
- **Deck Options looks tidier in every theme.** In Anki XP it is a Windows XP properties sheet. In the other themes: on/off settings are all switches, dropdowns and typed values are small boxes, the tables are lighter, and the "Again" and "Good" rows are readable in dark themes.
- **Fixed: the "(empty)" mark on a card tab** when the front of a card is blank (card preview while adding or editing a note). About shows "FSRS 7".
- Built on the fork's build 118 (Anki 26.11 beta 1).

<!-- es -->
**Cambios desde la versión 38**

- **Las opciones del mazo tienen un diseño nuevo.** Se leen como frases con los valores dentro ("New cards per day 20", "Show new cards: after reviews") y empiezan con una **vista previa de la sesión**: las primeras y las últimas tarjetas de la cola de hoy y "Why this order?". Si prefieres la página anterior, activa **Classic view** arriba; se recuerda para todos los mazos. (Esta página sigue en inglés.)
- **Modelos RWKV Small y Tiny nuevos.** Tiny ocupa menos (unos 0,75 MB por modelo en lugar de 1,3 MB). Como los modelos cambiaron, kuma3 reconstruye su estado de RWKV una vez, la primera vez que lo abres después de esta actualización: espera a que aparezcan los números de los mazos (de segundos a uno o dos minutos; más con un historial muy grande).
- **Opción nueva "New cards ignore minimum reviews"** en Daily Limits, junto a "Review minimum".
- **FSRS-7: "Use scheduling penalties in FSRS-7 optimization" ahora viene activada**, como en la versión de escritorio. Puedes desactivarla en las opciones del mazo > FSRS > Advanced Settings.
- **Las opciones del mazo se ven más ordenadas en todos los temas.** En Anki XP son una hoja de propiedades de Windows XP. En los demás temas: los ajustes de sí/no son todos interruptores, los desplegables y los valores que se escriben son cajas pequeñas, las tablas son más ligeras y las filas "Again" y "Good" se leen bien en los temas oscuros.
- **Corregido: la marca "(vacío)" en la pestaña de una tarjeta** cuando el anverso está en blanco (vista previa al añadir o editar una nota). Acerca de muestra "FSRS 7".
- Basado en la versión 118 del fork (Anki 26.11 beta 1).
