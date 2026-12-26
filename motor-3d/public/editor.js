// Editor del Motor 3D: colocar objetos, editarlos, probar el juego y exportarlo.
import * as THREE from 'three';
import { OrbitControls } from 'three/controls/OrbitControls.js';
import { TransformControls } from 'three/controls/TransformControls.js';
import { ROLES, SHAPES, buildObject, applyTransform, setupWorld, createRenderer, startGame } from './runtime.js';

const STORAGE_KEY = 'motor3d:proyecto';
const RAD = 180 / Math.PI;
const $ = (s) => document.querySelector(s);
const round = (n, d = 2) => Math.round(n * 10 ** d) / 10 ** d;
const uid = () => Math.random().toString(36).slice(2, 9);

const ROLE_ICONS = { decor: '▢', player: '🙂', coin: '🪙', enemy: '👾', goal: '🏁' };
const ROLE_HELP = {
  decor: 'Un objeto normal. Márcalo como sólido para que sea suelo, pared o plataforma.',
  player: 'Lo que controlas al jugar. Solo puede haber uno.',
  coin: 'Se recoge al tocarla. Si no hay meta, ganas al recoger todas.',
  enemy: 'Si te toca vuelves al inicio. Patrulla de un lado a otro (eje X).',
  goal: 'Al tocarla ganas la partida.',
};

// ---------- Proyecto ----------

function object(props) {
  return {
    id: uid(),
    name: 'Objeto',
    shape: 'box',
    role: 'decor',
    solid: true,
    color: '#9aa5b1',
    position: [0, 0.5, 0],
    rotation: [0, 0, 0],
    scale: [1, 1, 1],
    ...props,
  };
}

const TEMPLATES = {
  box: () => object({ name: 'Cubo', color: '#5b8def' }),
  platform: () => object({ name: 'Plataforma', color: '#8d6e63', scale: [4, 0.5, 4], position: [0, 0.25, 0] }),
  sphere: () => object({ name: 'Esfera', shape: 'sphere', color: '#ef5b8d' }),
  cylinder: () => object({ name: 'Cilindro', shape: 'cylinder', color: '#5bd1ef' }),
  cone: () => object({ name: 'Cono', shape: 'cone', color: '#efb85b' }),
  player: () => object({ name: 'Jugador', shape: 'capsule', role: 'player', solid: false, color: '#ff7a59', position: [0, 1, 0] }),
  coin: () => object({ name: 'Moneda', shape: 'cylinder', role: 'coin', solid: false, color: '#ffd700', position: [0, 1, 0], rotation: [90, 0, 0], scale: [0.6, 0.12, 0.6] }),
  enemy: () => object({ name: 'Enemigo', shape: 'sphere', role: 'enemy', solid: false, color: '#d62828', position: [0, 0.5, 0], patrol: 3, speed: 1.5 }),
  goal: () => object({ name: 'Meta', shape: 'cone', role: 'goal', solid: false, color: '#7c6cff', position: [0, 1, 0], scale: [1.2, 1.6, 1.2] }),
};

function emptyProject() {
  return {
    version: 1,
    name: 'Mi juego',
    sky: '#87ceeb',
    objects: [
      object({ name: 'Suelo', color: '#6fbf73', position: [0, -0.5, 0], scale: [30, 1, 30] }),
      TEMPLATES.player(),
    ],
  };
}

function exampleProject() {
  const p = { version: 1, name: 'Aventura en las plataformas', sky: '#8ec5ff', objects: [] };
  const add = (kind, props) => p.objects.push({ ...TEMPLATES[kind](), ...props });
  add('platform', { name: 'Suelo', color: '#6fbf73', position: [0, -0.5, 0], scale: [24, 1, 24] });
  add('player', { position: [0, 1, 8], rotation: [0, 180, 0] });
  const steps = [
    [0, 1, 2], [4, 2, -2], [8, 3.5, -5], [8, 5, -10], [3, 6.5, -13], [-3, 8, -13],
  ];
  steps.forEach(([x, y, z], i) => {
    add('platform', { name: `Plataforma ${i + 1}`, color: i % 2 ? '#a1887f' : '#8d6e63', position: [x, y - 0.25, z], scale: [3.5, 0.5, 3.5] });
    add('coin', { position: [x, y + 0.8, z] });
  });
  add('platform', { name: 'Cima', color: '#b39ddb', position: [-9, 9.25, -13], scale: [5, 0.5, 5] });
  add('goal', { position: [-9, 10.6, -13] });
  add('enemy', { name: 'Enemigo 1', position: [0, 0.5, 4], patrol: 4, speed: 1.2 });
  add('enemy', { name: 'Enemigo 2', position: [-4, 0.5, -4], patrol: 3, speed: 2 });
  add('box', { name: 'Caja', color: '#f4a261', position: [-6, 1, 5], scale: [2, 2, 2] });
  add('cylinder', { name: 'Columna', color: '#e9edf1', position: [6, 2, 6], scale: [1, 4, 1] });
  return p;
}

function load() {
  try {
    const saved = JSON.parse(localStorage.getItem(STORAGE_KEY));
    if (saved?.objects) return saved;
  } catch {}
  return exampleProject();
}

let project = load();
let selectedId = null;

// ---------- Escena del editor ----------

const viewport = $('#viewport');
const renderer = createRenderer(THREE, viewport);
const scene = new THREE.Scene();
let world = [];
const camera = new THREE.PerspectiveCamera(55, viewport.clientWidth / viewport.clientHeight, 0.1, 500);
camera.position.set(14, 12, 18);

const orbit = new OrbitControls(camera, renderer.domElement);
orbit.enableDamping = true;
orbit.target.set(0, 2, -3);

const grid = new THREE.GridHelper(60, 60, 0x445566, 0x2a3340);
grid.material.transparent = true;
grid.material.opacity = 0.5;
scene.add(grid);

const transform = new TransformControls(camera, renderer.domElement);
transform.setSize(0.9);
scene.add(transform);

const meshes = new Map();

function rebuildWorld() {
  for (const o of world) scene.remove(o);
  world = [];
  const before = scene.children.length;
  setupWorld(THREE, scene, project);
  world = scene.children.slice(before);
  scene.fog = null;
}

function rebuildScene() {
  transform.detach();
  for (const mesh of meshes.values()) {
    scene.remove(mesh);
    mesh.geometry.dispose();
    mesh.material.dispose();
  }
  meshes.clear();
  rebuildWorld();
  for (const data of project.objects) addMesh(data);
  if (!find(selectedId)) selectedId = null;
  select(selectedId);
  refreshHierarchy();
  $('#project-name').value = project.name;
  $('#project-sky').value = project.sky;
}

function addMesh(data) {
  const mesh = buildObject(THREE, data);
  meshes.set(data.id, mesh);
  scene.add(mesh);
  return mesh;
}

function replaceMesh(data) {
  const old = meshes.get(data.id);
  if (old) {
    scene.remove(old);
    old.geometry.dispose();
    old.material.dispose();
  }
  const mesh = addMesh(data);
  if (selectedId === data.id) transform.attach(mesh);
}

const find = (id) => project.objects.find((o) => o.id === id);

// ---------- Selección ----------

function select(id) {
  selectedId = id;
  const mesh = id && meshes.get(id);
  if (mesh) transform.attach(mesh);
  else transform.detach();
  refreshProps();
  document.querySelectorAll('#hierarchy li').forEach((li) => li.classList.toggle('selected', li.dataset.id === id));
}

const raycaster = new THREE.Raycaster();
const pointer = new THREE.Vector2();
let down = null;
let gizmoUsed = false;
transform.addEventListener('mouseDown', () => (gizmoUsed = true));

renderer.domElement.addEventListener('pointerdown', (e) => (down = { x: e.clientX, y: e.clientY }));
renderer.domElement.addEventListener('pointerup', (e) => {
  const moved = down && Math.hypot(e.clientX - down.x, e.clientY - down.y) > 6;
  down = null;
  if (gizmoUsed) {
    gizmoUsed = false;
    return;
  }
  if (moved) return;
  const r = renderer.domElement.getBoundingClientRect();
  pointer.set(((e.clientX - r.left) / r.width) * 2 - 1, -((e.clientY - r.top) / r.height) * 2 + 1);
  raycaster.setFromCamera(pointer, camera);
  const [hit] = raycaster.intersectObjects([...meshes.values()], false);
  select(hit ? hit.object.userData.id : null);
});

transform.addEventListener('dragging-changed', (e) => {
  orbit.enabled = !e.value;
  if (!e.value) commit();
});
transform.addEventListener('objectChange', () => {
  const data = find(selectedId);
  const mesh = meshes.get(selectedId);
  if (!data || !mesh) return;
  data.position = mesh.position.toArray().map((n) => round(n));
  data.rotation = [mesh.rotation.x, mesh.rotation.y, mesh.rotation.z].map((n) => round(n * RAD, 1));
  data.scale = mesh.scale.toArray().map((n) => Math.max(0.05, round(n)));
  fillTransformFields(data);
});

function setMode(mode) {
  transform.setMode(mode);
  document.querySelectorAll('[data-mode]').forEach((b) => b.classList.toggle('active', b.dataset.mode === mode));
}
document.querySelectorAll('[data-mode]').forEach((b) => b.addEventListener('click', () => setMode(b.dataset.mode)));

let snap = true;
function applySnap() {
  transform.setTranslationSnap(snap ? 0.5 : null);
  transform.setRotationSnap(snap ? THREE.MathUtils.degToRad(15) : null);
  transform.setScaleSnap(snap ? 0.25 : null);
  $('#snap').classList.toggle('active', snap);
}
$('#snap').addEventListener('click', () => {
  snap = !snap;
  applySnap();
});
applySnap();

// ---------- Paneles ----------

function refreshHierarchy() {
  const list = $('#hierarchy');
  list.innerHTML = '';
  for (const o of project.objects) {
    const li = document.createElement('li');
    li.dataset.id = o.id;
    li.textContent = `${ROLE_ICONS[o.role] || '▢'}  ${o.name}`;
    li.classList.toggle('selected', o.id === selectedId);
    li.addEventListener('click', () => {
      select(o.id);
      closePanels();
    });
    list.append(li);
  }
}

const form = $('#props');
for (const [value, label] of Object.entries(ROLES)) form.role.add(new Option(label, value));
for (const [value, label] of Object.entries(SHAPES)) form.shape.add(new Option(label, value));

function fillTransformFields(data) {
  ['x', 'y', 'z'].forEach((axis, i) => {
    form[`p${axis}`].value = data.position[i];
    form[`r${axis}`].value = data.rotation[i];
    form[`s${axis}`].value = data.scale[i];
  });
}

function refreshProps() {
  const data = find(selectedId);
  form.hidden = !data;
  $('#props-empty').hidden = !!data;
  if (!data) return;
  form.name.value = data.name;
  form.role.value = data.role;
  form.shape.value = data.shape;
  form.color.value = data.color;
  form.solid.checked = data.solid;
  form.patrol.value = data.patrol ?? 3;
  form.speed.value = data.speed ?? 1.5;
  form.querySelector('.enemy-only').hidden = data.role !== 'enemy';
  form.querySelector('.role-help').textContent = ROLE_HELP[data.role];
  fillTransformFields(data);
}

form.addEventListener('input', (e) => {
  const data = find(selectedId);
  if (!data) return;
  const f = e.target.name;
  const num = (v, fallback) => (Number.isFinite(parseFloat(v)) ? parseFloat(v) : fallback);
  if (f === 'name') {
    data.name = form.name.value;
    refreshHierarchy();
  } else if (f === 'color') {
    data.color = form.color.value;
    replaceMesh(data);
  } else if (f === 'patrol' || f === 'speed') {
    data[f] = num(form[f].value, 0);
  } else if (/^[prs][xyz]$/.test(f)) {
    const key = { p: 'position', r: 'rotation', s: 'scale' }[f[0]];
    const i = 'xyz'.indexOf(f[1]);
    data[key][i] = key === 'scale' ? Math.max(0.05, num(form[f].value, 1)) : num(form[f].value, 0);
    applyTransform(meshes.get(data.id), data);
  }
  save();
});

form.addEventListener('change', (e) => {
  const data = find(selectedId);
  if (!data) return;
  const f = e.target.name;
  if (f === 'role') {
    data.role = form.role.value;
    if (data.role === 'player') {
      for (const o of project.objects) if (o !== data && o.role === 'player') o.role = 'decor';
      data.solid = false;
    }
    if (data.role === 'enemy') {
      data.patrol ??= 3;
      data.speed ??= 1.5;
    }
    replaceMesh(data);
    refreshHierarchy();
    refreshProps();
  } else if (f === 'shape') {
    data.shape = form.shape.value;
    replaceMesh(data);
  } else if (f === 'solid') {
    data.solid = form.solid.checked;
  }
  commit();
});

$('#project-name').addEventListener('input', (e) => {
  project.name = e.target.value;
  save();
});
$('#project-name').addEventListener('change', commit);
$('#project-sky').addEventListener('input', (e) => {
  project.sky = e.target.value;
  scene.background = new THREE.Color(project.sky);
  save();
});
$('#project-sky').addEventListener('change', () => {
  rebuildWorld();
  commit();
});

// ---------- Acciones ----------

function addObject(kind) {
  const data = TEMPLATES[kind]();
  if (kind === 'player') {
    const existing = project.objects.find((o) => o.role === 'player');
    if (existing) {
      select(existing.id);
      toast('Ya hay un jugador: lo he seleccionado.');
      return;
    }
  }
  // Aparece delante de la cámara, sobre el suelo
  const t = orbit.target;
  data.position[0] = Math.round(t.x * 2) / 2;
  data.position[2] = Math.round(t.z * 2) / 2;
  project.objects.push(data);
  addMesh(data);
  refreshHierarchy();
  select(data.id);
  commit();
}

function duplicate() {
  const data = find(selectedId);
  if (!data) return;
  if (data.role === 'player') return toast('Solo puede haber un jugador.');
  const copy = structuredClone(data);
  copy.id = uid();
  copy.name = `${data.name} (copia)`;
  copy.position[0] += 1;
  project.objects.push(copy);
  addMesh(copy);
  refreshHierarchy();
  select(copy.id);
  commit();
}

function remove() {
  const data = find(selectedId);
  if (!data) return;
  project.objects = project.objects.filter((o) => o !== data);
  const mesh = meshes.get(data.id);
  transform.detach();
  scene.remove(mesh);
  meshes.delete(data.id);
  select(null);
  refreshHierarchy();
  commit();
}

function focusSelected() {
  const mesh = meshes.get(selectedId);
  if (!mesh) return;
  const offset = camera.position.clone().sub(orbit.target);
  orbit.target.copy(mesh.position);
  camera.position.copy(mesh.position).add(offset);
}

document.querySelectorAll('[data-add]').forEach((b) =>
  b.addEventListener('click', () => {
    closeMenus();
    addObject(b.dataset.add);
  }),
);
$('#duplicate').addEventListener('click', duplicate);
$('#delete').addEventListener('click', remove);

// Menús desplegables
function closeMenus() {
  document.querySelectorAll('.menu.open').forEach((m) => m.classList.remove('open'));
}
document.querySelectorAll('[data-menu]').forEach((b) =>
  b.addEventListener('click', (e) => {
    e.stopPropagation();
    const menu = $(`#menu-${b.dataset.menu}`);
    const open = !menu.classList.contains('open');
    closeMenus();
    menu.classList.toggle('open', open);
  }),
);
document.addEventListener('click', (e) => {
  if (!e.target.closest('.menu')) closeMenus();
});

// Paneles en el móvil
function closePanels() {
  document.querySelectorAll('.panel.open').forEach((p) => p.classList.remove('open'));
}
document.querySelectorAll('[data-panel]').forEach((b) =>
  b.addEventListener('click', () => {
    const panel = document.getElementById(b.dataset.panel);
    const open = !panel.classList.contains('open');
    closePanels();
    panel.classList.toggle('open', open);
  }),
);

// ---------- Guardar, deshacer y rehacer ----------

let history = [];
let historyIndex = -1;

function save() {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(project));
  } catch {}
}

function commit() {
  save();
  const snapshot = JSON.stringify(project);
  if (history[historyIndex] === snapshot) return;
  history = history.slice(0, historyIndex + 1);
  history.push(snapshot);
  if (history.length > 100) history.shift();
  historyIndex = history.length - 1;
  updateHistoryButtons();
}

function restore(index) {
  historyIndex = index;
  project = JSON.parse(history[index]);
  save();
  rebuildScene();
  updateHistoryButtons();
}

function updateHistoryButtons() {
  $('#undo').disabled = historyIndex <= 0;
  $('#redo').disabled = historyIndex >= history.length - 1;
}

const undo = () => historyIndex > 0 && restore(historyIndex - 1);
const redo = () => historyIndex < history.length - 1 && restore(historyIndex + 1);
$('#undo').addEventListener('click', undo);
$('#redo').addEventListener('click', redo);

function replaceProject(p, text) {
  project = p;
  selectedId = null;
  rebuildScene();
  commit();
  if (text) toast(text);
}

$('#new').addEventListener('click', () => {
  closeMenus();
  if (confirm('¿Empezar un proyecto nuevo? (Puedes deshacerlo con ↶)')) replaceProject(emptyProject(), 'Proyecto nuevo');
});
$('#example').addEventListener('click', () => {
  closeMenus();
  replaceProject(exampleProject(), 'Ejemplo cargado');
});

function download(name, text, type) {
  const url = URL.createObjectURL(new Blob([text], { type }));
  const a = Object.assign(document.createElement('a'), { href: url, download: name });
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

const fileName = (ext) => `${(project.name || 'mi-juego').trim().replace(/[^\p{L}\p{N}]+/gu, '-').replace(/^-|-$/g, '').toLowerCase() || 'mi-juego'}.${ext}`;

$('#save').addEventListener('click', () => {
  closeMenus();
  download(fileName('json'), JSON.stringify(project, null, 2), 'application/json');
});

$('#open').addEventListener('click', () => {
  closeMenus();
  $('#open-file').click();
});
$('#open-file').addEventListener('change', async (e) => {
  const [file] = e.target.files;
  e.target.value = '';
  if (!file) return;
  try {
    const p = JSON.parse(await file.text());
    if (!Array.isArray(p.objects)) throw new Error();
    replaceProject(p, `Abierto: ${file.name}`);
  } catch {
    toast('Ese archivo no es un proyecto válido.');
  }
});

// Exportar: un único .html con Three.js, el motor y el nivel dentro. Funciona sin internet.
async function exportGame() {
  closeMenus();
  try {
    const [threeSrc, runtimeSrc] = await Promise.all(
      ['vendor/three/three.module.min.js', 'runtime.js'].map((u) => fetch(u).then((r) => r.text())),
    );
    const js = (v) => JSON.stringify(v).replace(/</g, '\\u003c');
    const title = (project.name || 'Mi juego').replace(/[<&>"]/g, '');
    const html = `<!doctype html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>${title}</title>
<style>html,body{margin:0;height:100%;overflow:hidden;background:#000;overscroll-behavior:none}#game{position:fixed;inset:0}</style>
</head>
<body>
<div id="game"></div>
<!-- Hecho con Motor 3D. Incluye Three.js (licencia MIT, https://threejs.org) -->
<script>
window.PROYECTO = ${js(project)};
window.THREE_SRC = ${js(threeSrc)};
window.MOTOR_SRC = ${js(runtimeSrc)};
</script>
<script type="module">
const url = (src) => URL.createObjectURL(new Blob([src], { type: 'text/javascript' }));
const THREE = await import(url(THREE_SRC));
const { startGame } = await import(url(MOTOR_SRC));
startGame(THREE, document.getElementById('game'), PROYECTO);
</script>
</body>
</html>
`;
    download(fileName('html'), html, 'text/html');
    toast('Juego exportado: ábrelo en cualquier navegador, en el PC o en el móvil.');
  } catch (err) {
    toast(`No se pudo exportar: ${err.message}`);
  }
}
$('#export').addEventListener('click', exportGame);

// ---------- Jugar ----------

const gameEl = $('#game');
let game = null;

function play() {
  if (game) return;
  closeMenus();
  closePanels();
  gameEl.hidden = false;
  document.body.classList.add('playing');
  game = startGame(THREE, gameEl, structuredClone(project));
  window.partida = game;
}

function stop() {
  if (!game) return;
  game.stop();
  game = null;
  gameEl.hidden = true;
  document.body.classList.remove('playing');
}
$('#play').addEventListener('click', play);
$('#stop').addEventListener('click', stop);

// ---------- Teclado ----------

window.addEventListener('keydown', (e) => {
  if (game) {
    if (e.key === 'Escape') stop();
    return;
  }
  if (e.target.matches('input, select, textarea')) return;
  const ctrl = e.ctrlKey || e.metaKey;
  if (ctrl && e.key.toLowerCase() === 'z') {
    e.preventDefault();
    e.shiftKey ? redo() : undo();
  } else if (ctrl && e.key.toLowerCase() === 'y') {
    e.preventDefault();
    redo();
  } else if (ctrl && e.key.toLowerCase() === 'd') {
    e.preventDefault();
    duplicate();
  } else if (e.key === 'Delete' || e.key === 'Backspace') {
    remove();
  } else if (e.key === 'w' || e.key === 'W') setMode('translate');
  else if (e.key === 'e' || e.key === 'E') setMode('rotate');
  else if (e.key === 'r' || e.key === 'R') setMode('scale');
  else if (e.key === 'f' || e.key === 'F') focusSelected();
  else if (e.key === 'Escape') select(null);
});

// ---------- Avisos ----------

let toastTimer;
function toast(text) {
  const el = $('#toast');
  el.textContent = text;
  el.classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove('show'), 2800);
}

// ---------- Bucle ----------

new ResizeObserver(() => {
  const w = viewport.clientWidth;
  const h = viewport.clientHeight;
  if (!w || !h) return;
  renderer.setSize(w, h);
  camera.aspect = w / h;
  camera.updateProjectionMatrix();
}).observe(viewport);

function loop() {
  requestAnimationFrame(loop);
  if (game) return;
  orbit.update();
  renderer.render(scene, camera);
}

rebuildScene();
commit();
loop();
