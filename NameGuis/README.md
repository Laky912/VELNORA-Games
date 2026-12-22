# NameGuis 1.0.0

Plugin para Paper 1.21.4 / Java 21.

## Funciones
- Nametag flotante con rango, nombre, tiempo jugado y vida actual/maxima.
- Tiempo acumulado guardado en plugins/NameGuis/data.yml.
- GUI /nick con perfiles aleatorios, nick personalizado y seleccion de rango visual.
- El modo encubierto actualiza nametag, tab y nombre mostrado en el chat.
- Restauracion de identidad original.
- Los rangos falsos son solo visuales: no conceden permisos.
- Comandos administrativos para definir o restablecer el rango real.
- Permisos asignables a los grupos Staff y Media.

## Comandos
- /nick — abrir menu de identidad encubierta.
- /names rank <jugador> <rango...> — establecer rango real.
- /names reset <jugador> — restablecer rango real.
- /names reload — recargar configuracion.
- /names reveal <jugador> — consultar identidad real (requiere nameguis.reveal).

## Permisos
- nameguis.use
- nameguis.disguise
- nameguis.disguise.rank
- nameguis.admin
- nameguis.reveal

## Instalacion
Compila con Java 21: mvn -f NameGuis/pom.xml clean package.
Copia NameGuis/target/NameGuis-1.0.0.jar en la carpeta plugins/.

La skin del jugador no cambia en esta version; el disfraz cambia nametag, tab y chat.