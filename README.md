> ### MihonFix — fork personal de Mihon · repo: `kayb28/mihonfix`
>
> Este fork (`kayb28/mihonfix`) extiende [mihonapp/mihon](https://github.com/mihonapp/mihon) (base v0.21.3) con: **reparador de enlaces** robusto (resolvedor secundario, motor web de respaldo vía WebView, pasada en calma anti-ráfaga), **migración asistida con tres criterios** (título, descripción y diferencia de capítulos de máximo 6 respecto al original), **gestión de fuentes** con clasificación propia y biblioteca agrupada por fuente, **selector único de visor** STOCK/HQ/EXPERIMENTAL y extensiones embebidas (MHScans, Emperor Scan). `applicationId` **`app.mihonfix`** — puede convivir instalada junto a la app oficial; sin Firebase ni telemetría. Desde el **17/11/2026** todo el trabajo del fork vive consolidado en `main` (versionCode 97 tras el bump del 2027-01-02 — versión visual tanda 1 (spinners REALES + lector, informe visual) (carriles v97-01, v97-02, v97-03, v97-04 y v97-06, #330 y reaplicaciones -r2 #335-#338; el carril v97-05 quedó local sin PR, V24.3 sin veredicto de confirmación); antes 96 tras el bump del 2027-01-02 — versión del área 29 (informe de Situs) (carriles a29-01…08, #314 y reaplicaciones -r2 #322–#328)); antes 95 tras el bump del 2027-01-02 — versión de motores y basura (informe de sefos) (carriles mb-01…mb-06 reaplicados como -r2 #307–#312); antes 94 tras el bump del 2027-01-02 — versión de la auditoría consolidada de 20 áreas (aud20) (PR #287 y carriles #277–#286 reaplicados como -r2/-r3 #296–#305); antes 93 tras el bump del 2027-01-02 — versión correctiva de los tres daños de la revalidación de arreglos A–J + WebView (PR #275); antes 92 tras el bump del 2026-12-31 — versión unificada de la ronda 2 de auditoría (bloques K–R): consolidación de Korin (PR #265) con las PR #261 (P+Q), #262 (K+R), #263 (L+O) y #264 (M+N), el parche O11/O12 y la segunda pasada de K; antes 91 tras el bump del 2026-12-29 — versión de la auditoría completa A–J + WebView: los 11 frentes fusionados y la pasada grafo + G-10 (PR #257); antes 90 tras el bump del 2026-12-27 — versión correctiva: PR #227 identidad WebView, PR #228 crash ICU del botón de fuentes que no respondieron, PR #229 P3, PR #230 P4 y PR #231 P5 del respaldo WebView; antes 89 tras el bump del 2026-12-27 — PR #219: sondeo de texto, PR #220: lectura de novelas, PR #221: Robolectric, PR #222: P1 revalidación del respaldo WebView; antes 88 tras el bump del 2026-12-26 — PR #209: rescate de 5xx pasajeros en la búsqueda global y entrega honesta del respaldo WebView, PR #210: timeouts genéricos rescatables en la pasada en calma, PR #214: registros que dicen la verdad (el 5xx del respaldo ya no se clasifica como error del fetch propio, KDoc de selección y sfr_3; reaplicación -r2 de la #211), PR #215: el HTTP 522 entra a la pasada en calma (reaplicación -r2 de la #212), y PR #216: Nivel 1 restante de la auditoría de fork-core (sondeo impreso en el reporte del probador, código pelado que nombra contenido y géneros con Locale.ROOT como endurecimiento; reaplicación -r2 de la #213), más la pasada documental de cierre del tren; antes 87 tras el bump del 2026-12-16 — PR #181: afinado de migrar uno (descripción que lidera y se fusiona, piso de anclas con nombres, «Va N caps atrás» por último capítulo, interruptor del filtro respetado en migrar uno, «Ver opciones» fuera de filas resueltas), y PR #182: probador de estatus de fuentes con «Aplicar resultados», respaldo WebView ampliado (401, desafío-con-200, detección por firma y silueta) y segunda pasada tranquila con intento extra Cloudflare; antes 86 tras el bump del 2026-12-15 — PR #169: tres criterios en migrar varios, PR #174: rescate con el título crudo, PR #175: migrar uno con comparativa doble, PR #176: reparador sin autor/géneros con preferencia de 6, y PR #177: «Ver opciones» en filas resueltas; antes 85 tras el bump del 2026-12-14 — PR #162: consulta saliente sin puntuación, PR #163: una consulta fallida no descarta la fuente, PR #164: timeout de fichas de descripción a 20 s, y PR #165: «Error» solo si fallan todas las fuentes; antes 84, PR #156: hoja de opciones persistente, PR #157: menú fusionado en «elige el destino», PR #158: pasada solo por descripción lanzable a demanda, y PR #159: búsqueda automática en paralelo; antes 83, PR #151/#153: vista previa y contador siempre visible; antes 82, PR #145: contador de fuentes instaladas (Ajustes → Biblioteca → «Fuentes instaladas»); antes 81, PR #142: correcciones de la prueba en dispositivo; antes 80, PR #139: pantalla de duplicados en la biblioteca; antes 79, PR #136: selector manual en la migración masiva; antes 78, PR #133: detector de géneros de la biblioteca (Ajustes de solo lectura); antes 77, PR #131: trazabilidad de migración masiva; antes 76, PR #128: pipeline de migración masiva, filtrar antes de calificar + preferencia de capítulos entre elegibles; antes 75 por el tren P6 «quórum+anclas+captcha» del 2026-12-12, PR #126; antes 74 por el bump del 2026-12-11, tren P6 «búsqueda» PR #123 + #124; antes 73 por el bump del 2026-12-11, PR #120; antes 72 por el bump del 2026-12-10, sync de toolchain con upstream, PR #116; antes 71, tren PR #104 + #110–#113; antes 70 por el bump del 2026-12-10, tren PR #95 + #96; antes 69 por el bump del 2026-12-09, merge PR #79: **CICLO LIVE ciclo 2** — la capa live de páginas altas leía las dims del piso guardado (que caben en una textura POR DISEÑO) y nunca se enganchaba para los gigantes; ahora lee el MARCO DEL ARCHIVO y la región de lectura llega NÍTIDA en reposo, sin mover la pantalla; el índice cronológico completo de las builds de CI está en [`docs/REGISTRO.md`](docs/REGISTRO.md).
>
> | Documento | Contenido |
> |---|---|
> | [`docs/HISTORIA.md`](docs/HISTORIA.md) | **Historia consolidada**: qué se hizo y cómo evolucionó hasta aquí |
> | [`docs/REGISTRO.md`](docs/REGISTRO.md) | Diario operativo vivo (todo cambio, con fecha/motivo/build) |
> | [`CHANGELOG.md`](CHANGELOG.md) | Cambios por build (secciones «Mihon Fix») |
> | [`docs/TRASPASO.md`](docs/TRASPASO.md) | Traspaso técnico detallado |
>
> **Builds**: artefactos de la CI «Build APK» — `MihonFix-0.21.3-build-<sha>-arm64.apk`, firma estable desde `ef0ece3` (se instalan encima sin desinstalar). La build de la punta de `main` instala encima (versionCode 97 desde el bump del 2027-01-02; antes 96).
>
> El texto a continuación es el README de upstream, conservado como referencia.

<!-- build-state: versionCode=97 versionName=0.21.3 applicationId=app.mihonfix -->

<div align="center">

<img src="./.github/assets/logo.png" alt="Mihon Fix logo" title="Mihon Fix logo" width="80"/>

# MIHON FIX

### Fork personal de Mihon — `kayb28/mihonfix`

*Aplicación lectora del fork (applicationId `app.mihonfix`), extendida sobre
[mihonapp/mihon](https://github.com/mihonapp/mihon) v0.21.3 (Apache-2.0, la licencia real de upstream).*

---

> **Atribución:** este fork deriva de Mihon (upstream, **Apache-2.0** — su licencia real:
> LICENSE incluido en la raíz y README de upstream íntegro a continuación; upstream NO usa
> AGPL-3.0) y **se publica bajo Apache-2.0** (la del LICENSE incluido) — decisión del
> usuario, orden §6.2 del PROMPT CORRECTIVO (firmada 2026-12-01 UTC; fila cerrada en
> `docs/PROBLEMAS.md`). El README original de upstream sigue íntegro a continuación
> como referencia.

# Mihon [App](#) *(README de upstream, conservado)*

### Full-featured reader
Discover and read manga, webtoons, comics, and more – easier than ever on your Android device.

[![Discord server](https://img.shields.io/discord/1195734228319617024.svg?label=&labelColor=6A7EC2&color=7389D8&logo=discord&logoColor=FFFFFF)](https://discord.gg/mihon)
[![GitHub downloads](https://img.shields.io/github/downloads/mihonapp/mihon/total?label=downloads&labelColor=27303D&color=0D1117&logo=github&logoColor=FFFFFF&style=flat)](https://mihon.app/download)

[![CI](https://img.shields.io/github/actions/workflow/status/mihonapp/mihon/build.yml?labelColor=27303D)](https://github.com/mihonapp/mihon/actions/workflows/build_push.yml)
[![License: Apache-2.0](https://img.shields.io/github/license/mihonapp/mihon?labelColor=27303D&color=0877d2)](/LICENSE)
[![Translation status](https://img.shields.io/weblate/progress/mihon?labelColor=27303D&color=946300)](https://hosted.weblate.org/engage/mihon/)

## Download

[![Mihon Stable](https://img.shields.io/github/release/mihonapp/mihon.svg?maxAge=3600&label=Stable&labelColor=06599d&color=043b69)](https://mihon.app/download)
[![Mihon Beta](https://img.shields.io/github/v/release/mihonapp/mihon-preview.svg?maxAge=3600&label=Beta&labelColor=2c2c47&color=1c1c39)](https://mihon.app/download)

*Requires Android 8.0 or higher.*

## Features

<div align="left">

* Local reading of content.
* A configurable reader with multiple viewers, reading directions and other settings.
* Tracker support: [MangaBaka](https://mangabaka.org), [MyAnimeList](https://myanimelist.net/), [AniList](https://anilist.co/), [Kitsu](https://kitsu.app/), [MangaUpdates](https://mangaupdates.com), [Shikimori](https://shikimori.one), [Bangumi](https://bgm.tv/), and [Hikka](https://hikka.io/) support.
* Categories to organize your library.
* Light and dark themes.
* Schedule updating your library for new chapters.
* Create backups locally to read offline or to your desired cloud service.
* Plus much more...

</div>

## Contributing

[Code of conduct](./CODE_OF_CONDUCT.md) · [Contributing guide](./CONTRIBUTING.md)

Pull requests are welcome. For major changes, please open an issue first to discuss what you would like to change.

Before reporting a new issue, take a look at the [FAQ](https://mihon.app/docs/faq/general), the [changelog](https://mihon.app/changelogs/) and the already opened [issues](https://github.com/mihonapp/mihon/issues); if you got any questions, join our [Discord server](https://discord.gg/mihon).


### Repositories

[![mihonapp/website - GitHub](https://github-stats-extended.vercel.app/api/pin/?username=mihonapp&repo=website&bg_color=161B22&text_color=c9d1d9&title_color=0877d2&icon_color=0877d2&border_radius=8&hide_border=true&description_lines_count=2)](https://github.com/mihonapp/website/)
[![mihonapp/bitmap.kt - GitHub](https://github-stats-extended.vercel.app/api/pin/?username=mihonapp&repo=bitmap.kt&bg_color=161B22&text_color=c9d1d9&title_color=0877d2&icon_color=0877d2&border_radius=8&hide_border=true&description_lines_count=2)](https://github.com/mihonapp/bitmap.kt/)

### Credits

Thank you to all the people who have contributed!

<a href="https://github.com/mihonapp/mihon/graphs/contributors">
    <img src="https://contrib.rocks/image?repo=mihonapp/mihon" alt="Mihon app contributors" title="Mihon app contributors" width="800"/>
</a>

### Disclaimer

The developer(s) of this application does not have any affiliation with the content providers available, and this application hosts zero content.

### License

<pre>
Copyright © 2015 Javier Tomás
Copyright © 2024 Mihon Open Source Project

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
</pre>

</div>
