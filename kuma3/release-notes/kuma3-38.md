**Changes since release 37**

- **When RWKV can't load, kuma3 now tells you and saves a log.** Before, if RWKV failed to load (it tries twice), kuma3 quietly used the standard order and kept waiting for up to 10 minutes. Now a window "RWKV could not load" appears with Copy and Share: send the log to whoever helps you with kuma3, so the cause can be found. It holds the reason, your RWKV settings, the free memory and kuma3's recent log lines. The same problem is shown at most once a day. The latest log is also under Settings > About > Crash log. To try RWKV again, close kuma3 completely and open it, or save Deck Options.
- **Apps that add notes through kuma3 (for example Telly) get links that work.** A new note, note type or deck is returned under kuma3's own address instead of AnkiDroid's.

<!-- es -->
**Cambios desde la versión 37**

- **Cuando RWKV no puede cargar, kuma3 ahora te avisa y guarda un registro.** Antes, si RWKV no lograba cargar (lo intenta dos veces), kuma3 usaba en silencio el orden normal y seguía esperando hasta 10 minutos. Ahora aparece una ventana "RWKV no pudo cargar" con Copiar y Compartir: envía el registro a quien te ayude con kuma3 para que se pueda encontrar la causa. Incluye el motivo, tus ajustes de RWKV, la memoria libre y las últimas líneas del registro de kuma3. El mismo problema se muestra como máximo una vez al día. El último registro también está en Ajustes > Acerca de > Registro de fallos. Para volver a intentar RWKV, cierra kuma3 por completo y ábrelo, o guarda las opciones del mazo.
- **Las apps que añaden notas a través de kuma3 (por ejemplo Telly) reciben enlaces que funcionan.** Una nota, un tipo de nota o un mazo nuevos se devuelven con la dirección propia de kuma3 en lugar de la de AnkiDroid.
