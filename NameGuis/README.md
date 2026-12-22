# NameGuis 1.2.0

Plugin de identidad encubierta para Paper 1.21.4 / Java 21. Requiere LuckPerms para seleccionar rangos.

## Funciones
- Nick visible sobre la cabeza, en TAB y en entradas de scoreboard Bukkit.
- La etiqueta sigue la posición y altura real del jugador; se actualiza cada tick para evitar que quede retrasada al caminar o correr.
- El selector de rangos carga los grupos existentes de LuckPerms, con paginación.
- Puedes usar el prefijo de tu propio usuario o elegir otro grupo LuckPerms como rango visual.
- Elegir un rango solo cambia la presentación del disfraz: no modifica grupos, permisos ni herencias reales.
- Menú /nick con nombres aleatorios, nick personalizado, selector de rango y restauración.
- El chat muestra el rango visual seleccionado y el nick disfrazado.
- Los nicks duplicados entre jugadores conectados y entradas ya usadas en scoreboards se rechazan.

## Comandos
- /nick — abre el menú de identidad encubierta.
- /disguise y /identidad — alias de /nick.

## Permisos
- nameguis.use — abrir el menú.
- nameguis.disguise — activar/cambiar/restaurar disfraz y seleccionar un rango visual.
- nameguis.admin — reservado para futuras opciones administrativas.

## Instalación
1. Instala LuckPerms.
2. Reemplaza la versión anterior por NameGuis-1.2.0.jar.
3. Reinicia el servidor.
4. Asigna nameguis.use y nameguis.disguise a Staff/Media desde LuckPerms.

## Sincronización
- TAB se fuerza periódicamente mediante el nombre de lista de Paper.
- La integración de scoreboard reemplaza la entrada exacta del jugador por el nick y mueve las puntuaciones en los scoreboards Bukkit visibles.
- Un plugin externo que reconstruya líneas personalizadas usando placeholders propios puede volver a escribir el nombre real; en ese caso hace falta una integración específica con dicho plugin.
