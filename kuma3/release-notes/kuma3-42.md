**Changes since release 41**

- **Note fields look like they do on desktop.** In the note editor, a field shows its text as the card would: furigana above the kanji, numbered lists, bold. You edit it right there. The raw HTML is behind the new `</>` button in each field's row. Tap it to see and edit the HTML under the field. Tap it again to hide it. A field you don't touch is saved exactly as it was. Pasting an image or a file opens the HTML box and pastes there. Mara asked for it.
- **RWKV-Curve follows the grade targets you set on desktop.** If your deck options on desktop give Good or Easy their own retention target, kuma3 now uses it when it schedules with RWKV-Curve. The code is a port of a pull request by JSchoreels.
- **The deck list and the deck's own page show the same count** with the RWKV-Instant order. Before, the list could show a newer count than the page, and the page showed a "+N buried" that wasn't real.
- No new models: RWKV does not rebuild its state for this update.

<!-- es -->
**Cambios desde la versión 41**

- **Los campos de las notas se ven como en el escritorio.** En el editor de notas, un campo muestra su texto como lo mostraría la tarjeta: furigana sobre los kanji, listas numeradas, negrita. Lo editas ahí mismo. El HTML está detrás del nuevo botón `</>` en la fila de cada campo. Tócalo para ver y editar el HTML debajo del campo. Tócalo otra vez para ocultarlo. Un campo que no tocas se guarda exactamente como estaba. Al pegar una imagen o un archivo se abre el cuadro HTML y se pega ahí. Lo pidió Mara.
- **RWKV-Curve sigue los objetivos por respuesta que pones en el escritorio.** Si las opciones de tu mazo en el escritorio dan a Bien o Fácil su propio objetivo de retención, kuma3 ahora lo usa cuando programa con RWKV-Curve. El código viene de un pull request de JSchoreels.
- **La lista de mazos y la página del mazo muestran el mismo número** con el orden RWKV-Instant. Antes la lista podía mostrar un número más nuevo que la página, y la página mostraba un "+N enterradas" que no era real.
- No hay modelos nuevos: RWKV no reconstruye su estado con esta actualización.
