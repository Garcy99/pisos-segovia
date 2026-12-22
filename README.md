# Pisos Segovia

App Android personal para buscar vivienda **en compra** en la provincia de Segovia. Junta en un
solo catálogo las inmobiliarias locales y las alertas de los portales (Idealista, Fotocasa,
pisos.com, Habitaclia…), une los anuncios repetidos, guarda el historial de precios y avisa de
pisos nuevos y de bajadas de precio en favoritos.

## Cómo funciona

```
GitHub Actions (1 vez al día, gratis)              Móvil
┌──────────────────────────────────────┐          ┌───────────────────────────┐
│ scanner/  · 10 inmobiliarias locales  │          │ App "Pisos Segovia"       │
│           · alertas de portales en    │  rama    │ · descarga el catálogo al │
│             tu Gmail (solo lectura)   │ ──data──►│   abrirse y cada ~6 h     │
│ → data/catalog.json                   │          │ · filtros, mapa, favoritos│
└──────────────────────────────────────┘          │ · notificaciones          │
                                                   └───────────────────────────┘
```

- **Inmobiliarias** (escaneo directo de su web): Segohouse, Casa & Vida, Domalia, Segopuzzle,
  Compra tu Casa, Mundo House, Innova House, Inmobiliaria Sergil, Ámbito Segovia, Alrealty,
  Triángulo Inmobiliaria y Aliseda (inmuebles de bancos).
  Se añaden más en [`scanner/sources.json`](scanner/sources.json).
- **Portales**: no se raspan sus webs (lo prohíben y bloquean). Tú creas búsquedas guardadas
  con aviso por email y el escáner lee esos correos de una etiqueta de Gmail.
- **Subastas**: el portal del BOE no admite robots; crea en él una alerta por email para Segovia y
  llegará por la misma vía que los portales.
- **Alrededores**: servicios de OpenStreetMap y minutos en coche de OSRM, precalculados con
  `tools/build_around.py`.
- **Catastro y Notariado**: se consultan desde el móvil y solo se guardan en él.
- **Ubicación**: cada anuncio se sitúa en su municipio/núcleo con el nomenclátor de
  OpenStreetMap; lo que cae fuera de la provincia (Madrid, Ávila…) se descarta.

## Control de calidad

- **Pruebas** (`scanner/tests`): casos que reproducen cada formato de web y cada fallo ya corregido;
  se ejecutan en cada cambio del escáner.
- **Vigilancia diaria**: si una web falla varios días, se queda sin anuncios o pierde muchos de golpe,
  el catálogo lleva un aviso que la app muestra en Ajustes y notifica.
- **Auditoría diaria**: se reabren 30 fichas al azar y se comprueba que el precio publicado aparece
  en la web original; los dudosos se marcan en la app. `tools/auditar_precios.py` hace la
  auditoría completa a mano.
- **Ubicación por calle**: si el anuncio nombra la calle, se sitúa en ella con Nominatim
  (OpenStreetMap), con caché y respetando su límite de uso.
- **Capturas**: cada versión de la app se abre en un emulador y se fotografían sus pantallas
  (artefacto *capturas* del workflow *Compilar APK*).

## Puesta en marcha

### 1. Instalar la app

En el móvil, abre <https://github.com/Garcy99/pisos-segovia/releases/latest>, descarga el `.apk`
e instálalo (Android pedirá permitir "instalar apps de origen desconocido" para el navegador).
Las versiones nuevas se instalan encima sin perder favoritos ni notas.

### 2. Alertas de los portales → Gmail

1. **Etiqueta y filtro en Gmail**: crea la etiqueta `Pisos` y un filtro
   (*Mostrar opciones de búsqueda* → *De*:
   `idealista.com OR fotocasa.es OR pisos.com OR habitaclia.com OR yaencontre.com OR indomio.es OR milanuncios.com OR boe.es`)
   con *Aplicar la etiqueta: Pisos*. Puedes marcar también *Omitir Recibidos*.
2. **Alertas**: en cada portal haz la búsqueda *Comprar · Provincia de Segovia* (sin más filtros;
   los filtros los pones en la app) y pulsa *Guardar búsqueda / Crear alerta* con aviso
   **inmediato o diario** por email. En Idealista activa también los avisos de bajada de precio.
3. **Dar permiso de lectura al escáner** (elige una opción):
   - **La más rápida: contraseña de aplicación.** Crea una en <https://myaccount.google.com/apppasswords>
     (requiere verificación en dos pasos) y ejecuta esto, que la comprueba y la guarda cifrada:
     ```powershell
     .venv\Scripts\python tools\conectar_gmail.py
     ```
     Ojo: esa contraseña da acceso a todo el correo; el escáner solo abre la etiqueta, en modo lectura.
   - **La más restringida: API de Gmail, solo lectura**
     1. <https://console.cloud.google.com> → crea un proyecto (p. ej. "pisos-segovia").
     2. *APIs y servicios → Biblioteca* → **Gmail API** → Habilitar.
     3. *Pantalla de consentimiento OAuth* → tipo **Externo**, rellena nombre y tu correo →
        en *Público* pulsa **Publicar app** (en modo "prueba" el permiso caduca a los 7 días).
     4. *Credenciales → Crear credenciales → ID de cliente OAuth* → tipo **Aplicación de escritorio**.
     5. En tu PC, dentro de esta carpeta:
        ```powershell
        .venv\Scripts\python tools\gmail_auth.py
        ```
        Pega el ID y el secreto, acepta el permiso en el navegador y deja que guarde los secretos.
4. Comprueba que se entienden tus alertas:
   ```powershell
   .venv\Scripts\python tools\probar_alertas.py 7
   ```
   (necesita las mismas variables `GMAIL_*` en la consola).

### 3. (Opcional) Botón "Escanear ahora"

En GitHub → *Settings → Developer settings → Fine-grained tokens* crea un token con acceso solo a
`pisos-segovia` y permiso **Actions: Read and write**. Pégalo en *Ajustes* de la app.

## Desarrollo

- Escáner: `cd scanner; ..\.venv\Scripts\python -m pisos.main --data ..\data --no-email --limit 5`
- Nomenclátor: `tools/build_places.py` (regenera `scanner/pisos/geo/places.json` desde OSM).
- App: `android/` (Kotlin + Jetpack Compose). La compila el workflow *Compilar APK* en cada
  push a `android/` y publica una versión en *Releases*.
- La clave de firma del APK está en los secretos `KEYSTORE_*` (copia local en `keystore/`,
  fuera de git). **No la pierdas**: sin ella las actualizaciones no se instalan encima.

Los anuncios pertenecen a sus webs de origen. El escáner hace pocas peticiones, con pausas, una
vez al día, y la app enlaza siempre al anuncio original. Mapas © OpenStreetMap contributors © CARTO.
