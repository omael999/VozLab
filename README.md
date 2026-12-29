# VozLab

App Android (Java, sin librerías externas). La pantalla principal tiene tres pestañas (Efectos, Texto a voz y Sílabas) y una pestaña **Más** con herramientas aparte (Voces de audiolibro, Cantar con piano roll, Voz en vivo y Talkbox en la boca), cada una en su propia pantalla con instrucciones.

Funciones:

- **Efectos de voz**: graba o importa un audio y aplícale 19 efectos (ardilla, monstruo, demonio, robot, Dalek, alien, teléfono, radio, megáfono, cueva, bajo el agua, fantasma, locutor, 8 bits, reverso…). Cada efecto es una combinación de 22 controles ajustables y puedes guardar tus propias combinaciones como presets.
- **Texto a voz con tus sílabas** (estilo Loquendo): grabas sílabas, la app separa el texto en sílabas, busca cada una en tu banco, les da entonación (preguntas, exclamaciones, sílaba tónica) y las une.
- **Voces del teléfono (audiolibro)**: usa las voces naturales del motor de texto a voz instalado (Google, Samsung…), lee textos largos o archivos .txt y les aplica cualquier efecto.
- **Voces listas**: narrador, narradora, cuentacuentos, locutor, niño, anciano, gigante, villano, robot, ardilla, fantasma, alien… y puedes guardar las tuyas.
- **Cantar**: piano roll con dos modos. *Vocaloid* canta la letra con tus sílabas (vibrato, portamento, timbre). *Vocoder* convierte una voz en un sintetizador que toca tus notas o acordes.
- **Talkbox**: la envolvente de la voz (predicción lineal, LPC) moldea un sintetizador, como el tubo de los talkbox clásicos. En «Cantar» y en vivo.
- **En vivo**: micrófono → efectos → audífonos al instante, con los mismos efectos, más talkbox y vocoder con acordes; puedes grabar lo que suena.
- **En vivo con bocina (básico)**: cancelación de eco del sistema, solo efectos básicos y antipitido automático.
- **Talkbox en la boca**: la app toca un sintetizador por la bocina; lo pegas a tu boca y la forma de tu boca crea las palabras. Teclas de escala y acordes, 5 sonidos, vibrato, modo mantener.
- **Pantalla completa en «En vivo»**: los botones de Android se ocultan y aparecen al deslizar hacia arriba.
- **Barra fija**: botón para escuchar al momento en cualquier pestaña y opción «Al soltar» para oír cada cambio en cuanto sueltas un control.
- **Banco de sílabas**: graba tandas («ma me mi mo mu») y la app las corta sola en los silencios; también importa audios ya grabados o un .zip de WAV.

## Compilar el APK

### Con GitHub (sin instalar nada)
1. Sube esta carpeta a un repositorio de GitHub.
2. La pestaña **Actions** compila sola (flujo «Compilar APK»).
3. Descarga el artefacto **VozLab-apk** y descomprímelo: dentro está `VozLab.apk`.

### Con Android Studio
Abre la carpeta y pulsa *Build › Build APK(s)*. O en terminal: `./gradlew assembleRelease`.

## Cómo funciona por dentro
- **Cambio de tono sin cambiar velocidad**: TD-PSOLA (detecta cada periodo de la voz y recoloca los granos).
- **Timbre**: remuestreo antes de PSOLA, así tono y formantes se controlan por separado.
- **Efectos**: modulación en anillo, distorsión tanh, bitcrusher, filtros biquad, vibrato/coro con línea de retardo modulada, trémolo, eco con realimentación y reverberación tipo Freeverb.
- **Vocoder**: banco de 8–32 filtros pasabanda; la envolvente de cada banda de la voz controla la misma banda de un sintetizador polifónico (sierra/cuadrada/coro con polyBLEP).
- **Voz sintética**: pulso glótico de Rosenberg + resonadores de Klatt.
- **Sílabas**: reglas de silabeo del español, acento prosódico y una clave fonética (ce=se, que=ke, va=ba, ha=a…) para que una grabación sirva a todas las grafías.

## Firma fija (actualizar sin desinstalar)
La clave de firma está cifrada en `signing/vozlab.jks.enc`. Agrega en GitHub el secreto
`KEYSTORE_PASS` (Settings › Secrets and variables › Actions) y cada APK saldrá firmado con
la misma clave, así se instala encima de la versión anterior sin borrar tus sílabas.
Sin el secreto, el APK se firma con una clave temporal.

## Créditos
Tipografía Hanken Grotesk (SIL OFL) e íconos Lucide (ISC). Licencias en `licencias/`.
