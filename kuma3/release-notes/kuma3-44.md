**Changes since release 43**

- **Cards no longer come back right after Good (RWKV-Instant).** A card you answered Good could come back 30 to 60 seconds later, although its new interval was weeks. It happened most with cards you had answered Again shortly before. While kuma3 rebuilt its RWKV state in the background, the answered card kept its score from before the answer. kuma3 now drops that old score until the new one is ready. JC reported it.
- **New leaderboard.** "Open leaderboard" under the deck list opens a full board with the desktop add-on's five tabs: Global, Country, Friends, Groups and League. You can sort it, open a person's profile, add friends, hide or report people, and manage your account, groups, friends, profile picture and bio inside kuma3, with the same account as the add-on. Streak popups at 7, 31, 60 and 100 days. If you are in no group, the board shows everyone who studied since yesterday instead of staying empty.
- **Anki XP is gone.** The Anki XP theme and its game (XP, levels, quests, trophies, sounds) are removed. If you used it, kuma3 opens in the Light theme. Your old "🐻 Anki XP progress" notes stay in your collection; delete them in the browser if you no longer want them.
- **Search Stats Extended** in Statistics follows JSchoreels' latest version. Graphs that need parts kuma3 doesn't have show as not available.
- **Scheduler update from the FSRS-7 fork (build 124).** Same-day reviews no longer use up the day's review limit.
- Smaller fixes: leaderboard streaks and today's counts start at your Anki day's start; deck times, Memory Forest and the heatmap update right after you delete cards or rename or move a deck; the "N decks done for today" fold works again after turning the tablet or switching theme.
- No new models, so RWKV does not rebuild its state for this update.

<!-- es -->
**Cambios desde la versión 43**

- **Las tarjetas ya no vuelven justo después de Bien (RWKV-Instant).** Una tarjeta que respondías con Bien podía volver 30 a 60 segundos después, aunque su nuevo intervalo era de semanas. Pasaba sobre todo con tarjetas que habías respondido con Otra vez poco antes. Mientras kuma3 reconstruía su estado de RWKV en segundo plano, la tarjeta respondida conservaba su puntuación de antes de la respuesta. Ahora kuma3 descarta esa puntuación vieja hasta que la nueva está lista. Lo reportó JC.
- **Nueva tabla de clasificación.** "Abrir clasificación" debajo de la lista de mazos abre una tabla completa con las cinco pestañas del complemento de escritorio: Global, País, Amigos, Grupos y Liga. Puedes ordenarla, abrir el perfil de una persona, añadir amigos, ocultar o reportar a alguien, y gestionar tu cuenta, grupos, amigos, foto de perfil y biografía dentro de kuma3, con la misma cuenta que el complemento. Avisos de racha a los 7, 31, 60 y 100 días. Si no estás en ningún grupo, la tabla muestra a todos los que estudiaron desde ayer en vez de quedar vacía.
- **Anki XP ya no está.** Se quitaron el tema Anki XP y su juego (XP, niveles, misiones, trofeos, sonidos). Si lo usabas, kuma3 se abre con el tema Claro. Tus notas viejas "🐻 Anki XP progress" siguen en tu colección; bórralas en el explorador si ya no las quieres.
- **Search Stats Extended** en Estadísticas sigue la última versión de JSchoreels. Los gráficos que necesitan partes que kuma3 no tiene aparecen como no disponibles.
- **Actualización del planificador del fork FSRS-7 (build 124).** Los repasos del mismo día ya no gastan el límite diario de repasos.
- Arreglos menores: las rachas y los conteos de hoy de la tabla empiezan al inicio de tu día de Anki; los tiempos por mazo, Memory Forest y el mapa de calor se actualizan justo después de borrar tarjetas o renombrar o mover un mazo; el pliegue "N mazos terminados por hoy" vuelve a funcionar después de girar la tableta o cambiar de tema.
- No hay modelos nuevos, así que RWKV no reconstruye su estado con esta actualización.
