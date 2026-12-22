# NameGuis 1.1.0

Plugin de identidad encubierta para Paper 1.21.4 / Java 21. Requiere LuckPerms para mostrar rangos.

## Funciones
- El jugador mantiene su identidad real internamente, pero el disfraz sustituye su nombre visible.
- Nick falso sobre la cabeza, en TAB y en las entradas de scoreboard Bukkit.
- El rango visible se obtiene del prefijo de LuckPerms; ya no hay rangos falsos configurables.
- Menu /nick con una lista amplia de nombres aleatorios creibles, nick personalizado y restauracion.
- El nametag informativo de vida y tiempo fue eliminado.
- El nombre vanilla se oculta durante el disfraz y vuelve al restaurarlo.
- Los nicks duplicados entre jugadores conectados y entradas ya usadas en scoreboards se rechazan.
- El chat muestra el nick disfrazado mientras el modo esta activo.

## Comandos
- /nick — abrir el menu de identidad encubierta.
- /disguise y /identidad — alias de /nick.

## Permisos
- nameguis.use — abrir el menu.
- nameguis.disguise — activar/cambiar/restaurar disfraz.
- nameguis.admin — reservado para futuras opciones administrativas.

Ambos permisos principales son OP por defecto. Con LuckPerms, asigna los nodos a tus grupos Staff y Media.

## Instalacion
1. Asegura que LuckPerms este instalado.
2. Copia NameGuis-1.1.0.jar a plugins/.
3. Reinicia el servidor.
4. Asigna nameguis.use y nameguis.disguise a los grupos autorizados.

## Scoreboards
El plugin reemplaza la entrada exacta del nombre del jugador por el nick disfrazado en los scoreboards Bukkit, copiando sus puntuaciones y conservando la pertenencia al equipo anterior. Un plugin de scoreboard que reconstruya continuamente su sidebar desde placeholders propios puede volver a escribir la entrada original; en ese caso se necesita una integración específica con ese plugin.
