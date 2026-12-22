# Sponsors — 1.2.0

Plugin para Bukkit/Spigot/Paper 1.21.4 (Java 21).

## Anuncios
- Los anuncios automáticos usan un título centrado y el texto en una segunda línea.
- Los títulos y mensajes admiten gradientes RGB y etiquetas de formato.
- El intervalo y el modo de selección se configuran en `config.yml`.
- Los anuncios pueden seleccionarse manualmente desde el menú o enviarse automáticamente.

## Menú y comandos
- `/sponsor` — abre el menú de anuncios.
- `/sponsors` — alias de `/sponsor`.
- `/sponsor reload` — recarga `config.yml` y el programador automático.
- `/sponsor toggle` — activa o pausa los anuncios automáticos.
- El menú permite publicar cualquier mensaje configurado y redactar un anuncio personalizado.

## Permisos
- `sponsors.admin` — abrir el menú, enviar mensajes y administrar el sistema (por defecto, OP).

## Instalación
Compilar con Java 21:
`mvn -f Sponsors/pom.xml clean package`

JAR generado:
`Sponsors/target/Sponsors-1.2.0.jar`
