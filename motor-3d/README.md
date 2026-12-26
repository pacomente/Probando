# ◆ Motor 3D — crea juegos 3D para PC y móvil

Editor y motor de juegos 3D que funciona en el navegador, hecho con [Three.js](https://threejs.org).
Montas el nivel con el ratón o con el dedo, lo pruebas al instante y lo exportas como **un solo
archivo `.html`** que se juega en cualquier PC o móvil, sin instalar nada y sin internet.

## Puesta en marcha

```bash
cd motor-3d
npm start
```

Abre <http://localhost:3700>. No necesita `npm install`: no tiene dependencias.

En **GitHub Codespaces** arranca solo: abre la pestaña **Ports** y el puerto **3700 (Motor 3D)**.

## Cómo se usa

1. **＋ Añadir** formas (cubo, plataforma, esfera, cilindro, cono) y piezas de juego:
   - 🙂 **Jugador**: lo que controlas (solo uno).
   - 🪙 **Moneda**: se recoge al tocarla.
   - 👾 **Enemigo**: patrulla de un lado a otro; si te toca, vuelves al inicio.
   - 🏁 **Meta**: al tocarla ganas. Si no hay meta, ganas al recoger todas las monedas.
2. **Toca un objeto** para seleccionarlo y muévelo, gíralo o cámbiale el tamaño con las flechas de colores
   (o escribe los números en **Propiedades**). Marca **Sólido** en lo que se pueda pisar.
3. Pulsa **▶ Jugar** para probarlo, y **■ Volver al editor** para seguir editando.
4. En **📁 Proyecto**: guardar y abrir el proyecto (`.json`), cargar el ejemplo o
   **⬇ Exportar juego (.html)** para compartirlo.

El proyecto se guarda solo en el navegador mientras trabajas.

### Controles del juego

| | PC | Móvil |
|---|---|---|
| Moverse | WASD o flechas | Joystick (abajo a la izquierda) |
| Saltar | Espacio | Botón **SALTAR** |
| Girar la cámara | Arrastrar con el ratón | Arrastrar con el dedo |

### Atajos del editor

`W` mover · `E` rotar · `R` escalar · `F` centrar la cámara en el objeto · `Ctrl+D` duplicar ·
`Supr` borrar · `Ctrl+Z` / `Ctrl+Y` deshacer y rehacer · `Esc` deseleccionar o salir del juego.

## Límites de esta primera versión

- Las colisiones usan cajas alineadas con los ejes: una esfera o un objeto girado chocan como su
  caja envolvente.
- Los enemigos patrullan solo en el eje X.
- Sin texturas, modelos importados ni sonido por ahora.

## Estructura

```
motor-3d/
├── server.js              # servidor estático mínimo (puerto 3700)
└── public/
    ├── index.html         # editor
    ├── editor.js          # selección, gizmos, paneles, deshacer, guardar y exportar
    ├── editor.css
    ├── runtime.js         # motor del juego: física, jugador, cámara, monedas, enemigos, controles táctiles
    └── vendor/three/      # Three.js 0.160.0 (licencia MIT) y sus controles de cámara y gizmos
```

`runtime.js` no importa nada (recibe `THREE` como parámetro), por eso el juego exportado lleva
dentro Three.js, el motor y el nivel en un único archivo.
