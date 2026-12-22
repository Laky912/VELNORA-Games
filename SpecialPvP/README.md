# SpecialPvP — AutoSponsor 1.1.0

Plugin para Bukkit/Spigot/Paper 1.21.4 (Java 21).

## Sistema AutoSponsor
- /sponsor abre un menú GUI.
- Selecciona cualquiera de los mensajes de config.yml para anunciarlo inmediatamente.
- El botón Mensaje personalizado permite escribir un anuncio en el chat.
- Los mensajes personalizados aceptan gradientes RGB, por ejemplo:
  <gradient:#44D7FF:#6A5CFF>¡Hola comunidad!</gradient>
- Escribe "cancelar" para cancelar el envío personalizado.
- Los anuncios automáticos siguen enviándose según el intervalo configurado.

## Comandos
- /sponsor — abre el menú.
- /sponsor reload — recarga config.yml y el programador automático.
- /sponsor toggle — activa o pausa los anuncios automáticos.

## Permisos
- specialpvp.admin — abrir el menú, enviar mensajes y administrar el sistema (por defecto, OP).

## Instalación
Compilar con Java 21: mvn -f SpecialPvP/pom.xml clean package
JAR: SpecialPvP/target/SpecialPvP-1.0.0.jar
