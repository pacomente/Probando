// Motor de juego 3D: construye la escena a partir del proyecto y la hace jugable.
// No importa nada: recibe THREE como parámetro, para poder incrustarse tal cual
// dentro de los juegos exportados (un único archivo .html).

export const ROLES = {
  decor: 'Decoración',
  player: 'Jugador',
  coin: 'Moneda',
  enemy: 'Enemigo',
  goal: 'Meta',
};

export const SHAPES = {
  box: 'Cubo',
  sphere: 'Esfera',
  cylinder: 'Cilindro',
  cone: 'Cono',
  capsule: 'Cápsula',
};

const DEG = Math.PI / 180;

function geometry(THREE, shape) {
  switch (shape) {
    case 'sphere': return new THREE.SphereGeometry(0.5, 32, 16);
    case 'cylinder': return new THREE.CylinderGeometry(0.5, 0.5, 1, 32);
    case 'cone': return new THREE.ConeGeometry(0.5, 1, 32);
    case 'capsule': return new THREE.CapsuleGeometry(0.3, 0.8, 8, 16);
    default: return new THREE.BoxGeometry(1, 1, 1);
  }
}

// Crea la malla de un objeto del proyecto
export function buildObject(THREE, data) {
  const material = new THREE.MeshStandardMaterial({
    color: data.color || '#cccccc',
    roughness: 0.6,
    metalness: data.role === 'coin' ? 0.3 : 0.05,
    emissive: ['goal', 'coin'].includes(data.role) ? new THREE.Color(data.color).multiplyScalar(0.3) : 0x000000,
  });
  const mesh = new THREE.Mesh(geometry(THREE, data.shape), material);
  applyTransform(mesh, data);
  mesh.castShadow = true;
  mesh.receiveShadow = true;
  mesh.name = data.name || '';
  mesh.userData.id = data.id;
  return mesh;
}

export function applyTransform(mesh, data) {
  mesh.position.fromArray(data.position);
  mesh.rotation.set(data.rotation[0] * DEG, data.rotation[1] * DEG, data.rotation[2] * DEG);
  mesh.scale.fromArray(data.scale);
}

// Luces, cielo y niebla comunes al editor y al juego
export function setupWorld(THREE, scene, project) {
  scene.background = new THREE.Color(project.sky || '#87ceeb');
  scene.fog = new THREE.Fog(scene.background, 40, 140);
  scene.add(new THREE.HemisphereLight(0xffffff, 0x445566, 1.2));
  const sun = new THREE.DirectionalLight(0xffffff, 2.2);
  sun.position.set(15, 30, 10);
  sun.castShadow = true;
  sun.shadow.mapSize.set(2048, 2048);
  Object.assign(sun.shadow.camera, { left: -40, right: 40, top: 40, bottom: -40, near: 1, far: 100 });
  scene.add(sun, sun.target);
  return sun;
}

export function createRenderer(THREE, container) {
  const renderer = new THREE.WebGLRenderer({ antialias: true });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = THREE.PCFSoftShadowMap;
  renderer.setSize(container.clientWidth, container.clientHeight);
  container.appendChild(renderer.domElement);
  return renderer;
}

const HUD_CSS = `
.g3-hud { position: absolute; inset: 0; pointer-events: none; font: 600 16px/1.3 system-ui, sans-serif; color: #fff; user-select: none; -webkit-user-select: none; }
.g3-top { position: absolute; top: 12px; left: 12px; right: 12px; display: flex; justify-content: space-between; gap: 8px; text-shadow: 0 1px 3px #000a; }
.g3-pill { background: #0008; padding: 6px 12px; border-radius: 999px; }
.g3-msg { position: absolute; left: 50%; top: 38%; transform: translate(-50%, -50%); text-align: center; font-size: 32px; text-shadow: 0 2px 8px #000c; transition: opacity .3s; }
.g3-msg small { display: block; font-size: 16px; margin-top: 8px; }
.g3-msg button { pointer-events: auto; margin-top: 16px; font: 600 16px system-ui; padding: 10px 22px; border: 0; border-radius: 10px; background: #7c6cff; color: #fff; cursor: pointer; }
.g3-help { position: absolute; bottom: 12px; left: 50%; transform: translateX(-50%); font-size: 13px; background: #0007; padding: 6px 12px; border-radius: 8px; white-space: nowrap; }
.g3-stick { position: absolute; left: 24px; bottom: 24px; width: 130px; height: 130px; border-radius: 50%; background: #ffffff22; border: 2px solid #ffffff55; pointer-events: auto; touch-action: none; display: none; }
.g3-knob { position: absolute; left: 50%; top: 50%; width: 56px; height: 56px; margin: -28px 0 0 -28px; border-radius: 50%; background: #ffffffaa; }
.g3-jump { position: absolute; right: 28px; bottom: 40px; width: 88px; height: 88px; border-radius: 50%; background: #7c6cffcc; border: 2px solid #fff8; color: #fff; font: 700 15px system-ui; pointer-events: auto; touch-action: none; display: none; }
.g3-touch .g3-stick, .g3-touch .g3-jump { display: block; }
.g3-touch .g3-help { display: none; }
`;

// Arranca el juego dentro de `container`. Devuelve { stop() } para salir.
export function startGame(THREE, container, project, options = {}) {
  if (getComputedStyle(container).position === 'static') container.style.position = 'relative';
  const renderer = createRenderer(THREE, container);
  const canvas = renderer.domElement;
  canvas.style.touchAction = 'none';
  const scene = new THREE.Scene();
  const sun = setupWorld(THREE, scene, project);
  const camera = new THREE.PerspectiveCamera(60, container.clientWidth / container.clientHeight, 0.1, 500);

  // --- Escena ---
  const solids = [];
  const coins = [];
  const enemies = [];
  const goals = [];
  let player = null;
  for (const data of project.objects) {
    const mesh = buildObject(THREE, data);
    scene.add(mesh);
    if (data.role === 'player' && !player) player = mesh;
    else if (data.role === 'coin') coins.push(mesh);
    else if (data.role === 'enemy') enemies.push({ mesh, start: mesh.position.clone(), distance: data.patrol ?? 3, speed: data.speed ?? 1.5 });
    else if (data.role === 'goal') goals.push(mesh);
    if (data.solid && data.role !== 'player' && data.role !== 'enemy') solids.push(mesh);
  }
  scene.updateMatrixWorld(true);
  const solidBoxes = solids.map((m) => new THREE.Box3().setFromObject(m));
  const lowest = solidBoxes.reduce((min, b) => Math.min(min, b.min.y), 0);

  // Si no hay jugador, se crea uno en el origen
  if (!player) {
    player = buildObject(THREE, { shape: 'capsule', color: '#ff7a59', position: [0, 3, 0], rotation: [0, 0, 0], scale: [1, 1, 1] });
    scene.add(player);
  }
  player.updateMatrixWorld(true);
  const half = new THREE.Box3().setFromObject(player).getSize(new THREE.Vector3()).multiplyScalar(0.5);
  const spawn = player.position.clone();
  const startRotation = player.rotation.y;

  // --- HUD y controles táctiles ---
  const style = document.createElement('style');
  style.textContent = HUD_CSS;
  const hud = document.createElement('div');
  hud.className = 'g3-hud';
  hud.innerHTML = `
    <div class="g3-top"><span class="g3-pill g3-coins"></span><span class="g3-pill g3-name"></span></div>
    <div class="g3-msg"></div>
    <div class="g3-help">WASD / flechas: moverse · Espacio: saltar · Arrastra el ratón: girar la cámara</div>
    <div class="g3-stick"><div class="g3-knob"></div></div>
    <button class="g3-jump" type="button">SALTAR</button>`;
  container.append(style, hud);
  const $ = (s) => hud.querySelector(s);
  $('.g3-name').textContent = project.name || 'Mi juego';
  const isTouch = matchMedia('(pointer: coarse)').matches || 'ontouchstart' in window;
  if (isTouch) hud.classList.add('g3-touch');

  let collected = 0;
  let finished = false;
  const updateCoins = () => ($('.g3-coins').textContent = coins.length ? `🪙 ${collected} / ${coins.length}` : '🎮');
  updateCoins();

  let msgTimer = 0;
  function message(html, seconds = 1.5) {
    const el = $('.g3-msg');
    el.innerHTML = html;
    el.style.opacity = 1;
    msgTimer = seconds;
  }

  // --- Entrada ---
  const keys = new Set();
  let jumpPressed = false;
  const stick = { x: 0, y: 0, id: null };
  let yaw = startRotation + Math.PI;
  let pitch = 0.35;
  let drag = null;

  const onKeyDown = (e) => {
    if (['Space', 'ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight'].includes(e.code)) e.preventDefault();
    keys.add(e.code);
    if (e.code === 'Space') jumpPressed = true;
  };
  const onKeyUp = (e) => keys.delete(e.code);
  const onPointerDown = (e) => {
    drag = { id: e.pointerId, x: e.clientX, y: e.clientY };
    try { canvas.setPointerCapture(e.pointerId); } catch {}
  };
  const onPointerMove = (e) => {
    if (!drag || drag.id !== e.pointerId) return;
    yaw -= (e.clientX - drag.x) * 0.006;
    pitch = Math.min(1.2, Math.max(-0.2, pitch + (e.clientY - drag.y) * 0.004));
    drag.x = e.clientX;
    drag.y = e.clientY;
  };
  const onPointerUp = (e) => {
    if (drag?.id === e.pointerId) drag = null;
  };
  window.addEventListener('keydown', onKeyDown);
  window.addEventListener('keyup', onKeyUp);
  canvas.addEventListener('pointerdown', onPointerDown);
  canvas.addEventListener('pointermove', onPointerMove);
  canvas.addEventListener('pointerup', onPointerUp);
  canvas.addEventListener('pointercancel', onPointerUp);

  const stickEl = $('.g3-stick');
  const knob = $('.g3-knob');
  const moveStick = (e) => {
    const r = stickEl.getBoundingClientRect();
    let x = (e.clientX - (r.left + r.width / 2)) / (r.width / 2);
    let y = (e.clientY - (r.top + r.height / 2)) / (r.height / 2);
    const len = Math.hypot(x, y);
    if (len > 1) { x /= len; y /= len; }
    stick.x = x;
    stick.y = y;
    knob.style.transform = `translate(${x * 37}px, ${y * 37}px)`;
  };
  stickEl.addEventListener('pointerdown', (e) => {
    stick.id = e.pointerId;
    try { stickEl.setPointerCapture(e.pointerId); } catch {}
    moveStick(e);
  });
  stickEl.addEventListener('pointermove', (e) => e.pointerId === stick.id && moveStick(e));
  const releaseStick = (e) => {
    if (e.pointerId !== stick.id) return;
    stick.id = null;
    stick.x = stick.y = 0;
    knob.style.transform = '';
  };
  stickEl.addEventListener('pointerup', releaseStick);
  stickEl.addEventListener('pointercancel', releaseStick);
  $('.g3-jump').addEventListener('pointerdown', (e) => {
    e.preventDefault();
    jumpPressed = true;
  });

  const onResize = () => {
    const w = container.clientWidth;
    const h = container.clientHeight;
    renderer.setSize(w, h);
    camera.aspect = w / h;
    // En vertical (móvil) se abre el ángulo para ver más alrededor del jugador
    camera.fov = camera.aspect < 1 ? 75 : 60;
    camera.updateProjectionMatrix();
  };
  const resizeObserver = new ResizeObserver(onResize);
  resizeObserver.observe(container);

  // --- Física ---
  const velocity = new THREE.Vector3();
  let grounded = false;
  const box = new THREE.Box3();
  const EPS = 0.001;
  const SPEED = 6;
  const GRAVITY = 25;
  const JUMP = 9.5;

  const playerBox = () => box.set(player.position.clone().sub(half), player.position.clone().add(half));
  const overlaps = (a, b) =>
    a.min.x < b.max.x - EPS && a.max.x > b.min.x + EPS &&
    a.min.y < b.max.y - EPS && a.max.y > b.min.y + EPS &&
    a.min.z < b.max.z - EPS && a.max.z > b.min.z + EPS;

  function moveAxis(axis, amount) {
    if (!amount) return false;
    player.position[axis] += amount;
    playerBox();
    let hit = false;
    for (const b of solidBoxes) {
      if (!overlaps(box, b)) continue;
      hit = true;
      player.position[axis] = amount > 0 ? b.min[axis] - half[axis] - EPS : b.max[axis] + half[axis] + EPS;
      playerBox();
    }
    return hit;
  }

  function respawn(text) {
    player.position.copy(spawn);
    velocity.set(0, 0, 0);
    if (text) message(text);
  }

  function win() {
    finished = true;
    const all = coins.length ? `<small>Monedas: ${collected} de ${coins.length}</small>` : '';
    message(`🏆 ¡Has ganado!${all}<button type="button" class="g3-again">Jugar otra vez</button>`, Infinity);
    $('.g3-again').addEventListener('click', restart);
  }

  function restart() {
    finished = false;
    collected = 0;
    coins.forEach((c) => (c.visible = true));
    updateCoins();
    player.rotation.y = startRotation;
    respawn();
    $('.g3-msg').style.opacity = 0;
  }

  const forward = new THREE.Vector3();
  const right = new THREE.Vector3();
  const move = new THREE.Vector3();
  const lookAt = new THREE.Vector3();
  const clock = new THREE.Clock();
  let time = 0;
  let running = true;

  function frame() {
    if (!running) return;
    const dt = Math.min(clock.getDelta(), 0.05);
    time += dt;

    // Dirección según la cámara
    forward.set(-Math.sin(yaw), 0, -Math.cos(yaw));
    right.set(-forward.z, 0, forward.x);
    let ix = stick.x;
    let iy = -stick.y;
    if (keys.has('KeyW') || keys.has('ArrowUp')) iy += 1;
    if (keys.has('KeyS') || keys.has('ArrowDown')) iy -= 1;
    if (keys.has('KeyD') || keys.has('ArrowRight')) ix += 1;
    if (keys.has('KeyA') || keys.has('ArrowLeft')) ix -= 1;
    move.set(0, 0, 0).addScaledVector(forward, iy).addScaledVector(right, ix);
    if (move.lengthSq() > 1) move.normalize();
    if (finished) move.set(0, 0, 0);

    velocity.x = move.x * SPEED;
    velocity.z = move.z * SPEED;
    if (move.lengthSq() > 0.01) {
      const target = Math.atan2(move.x, move.z);
      let diff = target - player.rotation.y;
      diff = Math.atan2(Math.sin(diff), Math.cos(diff));
      player.rotation.y += diff * Math.min(1, dt * 12);
    }

    if (jumpPressed && grounded && !finished) velocity.y = JUMP;
    jumpPressed = false;
    velocity.y -= GRAVITY * dt;

    moveAxis('x', velocity.x * dt);
    moveAxis('z', velocity.z * dt);
    grounded = false;
    if (moveAxis('y', velocity.y * dt)) {
      if (velocity.y < 0) grounded = true;
      velocity.y = 0;
    }
    playerBox();

    if (player.position.y < lowest - 15) respawn('¡Te caíste!');

    // Monedas
    for (const c of coins) {
      if (!c.visible) continue;
      c.rotation.y += dt * 3;
      c.updateMatrixWorld();
      if (box.intersectsBox(new THREE.Box3().setFromObject(c))) {
        c.visible = false;
        collected++;
        updateCoins();
        if (collected === coins.length && !goals.length) win();
      }
    }

    // Enemigos que patrullan de un lado a otro
    for (const e of enemies) {
      e.mesh.position.x = e.start.x + Math.sin(time * e.speed) * e.distance;
      e.mesh.updateMatrixWorld();
      if (!finished && box.intersectsBox(new THREE.Box3().setFromObject(e.mesh))) respawn('💥 ¡Un enemigo!');
    }

    // Meta
    if (!finished) {
      for (const g of goals) {
        g.rotation.y += dt;
        g.updateMatrixWorld();
        if (box.intersectsBox(new THREE.Box3().setFromObject(g))) win();
      }
    }

    // Cámara en tercera persona
    lookAt.copy(player.position).add({ x: 0, y: half.y * 0.6, z: 0 });
    const dist = camera.aspect < 1 ? 10 : 7;
    camera.position.set(
      lookAt.x + Math.sin(yaw) * Math.cos(pitch) * dist,
      lookAt.y + Math.sin(pitch) * dist,
      lookAt.z + Math.cos(yaw) * Math.cos(pitch) * dist,
    );
    camera.lookAt(lookAt);
    sun.position.set(player.position.x + 15, player.position.y + 30, player.position.z + 10);
    sun.target.position.copy(player.position);

    if (msgTimer !== Infinity && msgTimer > 0) {
      msgTimer -= dt;
      if (msgTimer <= 0) $('.g3-msg').style.opacity = 0;
    }

    renderer.render(scene, camera);
    requestAnimationFrame(frame);
  }
  onResize();
  requestAnimationFrame(frame);
  if (options.focus !== false) canvas.focus?.();

  return {
    // Estado de la partida (útil para pruebas y depuración)
    get state() {
      return { position: player.position.toArray(), grounded, collected, coins: coins.length, finished };
    },
    stop() {
      running = false;
      window.removeEventListener('keydown', onKeyDown);
      window.removeEventListener('keyup', onKeyUp);
      resizeObserver.disconnect();
      renderer.dispose();
      scene.traverse((o) => {
        o.geometry?.dispose();
        o.material?.dispose();
      });
      canvas.remove();
      hud.remove();
      style.remove();
    },
  };
}
