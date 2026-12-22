# SpecialPvP — AutoBroadcast 1.0.0

Módulo inicial de anuncios automáticos para Bukkit/Spigot/Paper 1.21.4 (Java 21).

## Incluye
- Tres anuncios RGB: soporte mediante /helpop, tienda mythoria.store y un consejo PvP.
- Degradados RGB mediante códigos hexadecimales compatibles con Minecraft 1.16+.
- Intervalo configurable (por defecto, 60 segundos).
- Modo RANDOM o SEQUENTIAL; RANDOM evita repetir el mensaje anterior.
- Comandos /broadcast reload, /broadcast test y /broadcast toggle.
- Permiso specialpvp.admin (por defecto, operadores).
- Sin dependencias externas en tiempo de ejecución.

## Instalación
Copia SpecialPvP-1.0.0.jar a plugins/, inicia el servidor y edita plugins/SpecialPvP/config.yml.
Ejecuta /broadcast reload para aplicar los cambios.

Compilación: mvn package (Java 21 y acceso al repositorio Maven de Spigot).