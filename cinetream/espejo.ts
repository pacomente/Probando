// Copia permanente de la base en Postgres, para servidores sin disco (por ejemplo, Render gratis).
// Se activa con la variable DATABASE_URL (la «Internal Database URL» de Render, o la de Neon, Supabase, etc.).
//
// Cómo funciona: Cinetream sigue trabajando con su SQLite (rápido y sin cambiar nada del resto), y además:
//   - al arrancar, baja todo lo que hay en Postgres (cuentas, catálogo, planes, publicidad…) a la SQLite;
//   - cada cosa que se guarda se copia enseguida a Postgres (en segundo plano, en orden y con reintentos);
//   - las portadas y piezas de publicidad subidas también se copian, así no se pierden al reiniciar;
//   - al apagarse (Render reinicia en cada actualización) termina de copiar lo pendiente.
// Si Postgres está vacío y la SQLite tiene datos (por ejemplo, al pasar de disco a Postgres), los sube.
import { existsSync, mkdirSync, readdirSync, readFileSync, statSync, utimesSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import type { DatabaseSync } from 'node:sqlite';
import type { Pool } from 'pg';

export const URL_POSTGRES = (process.env.DATABASE_URL || '').trim();
const CARPETAS_ARCHIVOS = ['portadas', 'anuncios']; // dentro de la carpeta de datos (los videos van en Byse o R2)
const MAX_ARCHIVO = 25 * 1024 ** 2;

type Op =
  | { tipo: 'fila'; tabla: string; id: string; orden: number; datos: string; actualizado: number }
  | { tipo: 'borrar'; tabla: string; id: string }
  | { tipo: 'documento'; nombre: string; datos: string; actualizado: number };

let pool: Pool | null = null;
const pendientes = new Map<string, Op>();
let copiando: Promise<void> | null = null;
let reintento: NodeJS.Timeout | null = null;
const estado = { ultimoError: '', ultimaCopia: 0, copiadas: 0, archivos: 0 };

export const espejoActivo = () => pool !== null;

/** Para Ajustes del administrador. */
export function estadoEspejo() {
  if (!URL_POSTGRES) return null;
  let servidor = '';
  try { servidor = new URL(URL_POSTGRES).hostname; } catch { /* sin dirección válida */ }
  return { activo: espejoActivo(), servidor, pendientes: pendientes.size, ultimaCopia: estado.ultimaCopia, ultimoError: estado.ultimoError, archivos: estado.archivos };
}

function opcionesSsl() {
  let host = '';
  try { host = new URL(URL_POSTGRES).hostname; } catch { /* la valida pg */ }
  // Dentro de Render (dirección interna, sin puntos) o en la misma PC no hace falta cifrar; afuera sí
  if (/[?&]sslmode=/.test(URL_POSTGRES) || !host.includes('.') || host === '127.0.0.1') return undefined;
  return { rejectUnauthorized: false };
}

const espera = (ms: number) => new Promise((r) => setTimeout(r, ms));

/** Se conecta (con reintentos: la base puede estar despertando) y deja creadas las tablas. */
export async function conectar(): Promise<void> {
  const { default: pg } = await import('pg').catch(() => {
    throw new Error('Falta el módulo «pg» para hablar con Postgres. En Render, poné como Build Command: npm ci --omit=dev');
  });
  pg.types.setTypeParser(20, (v: string) => Number(v)); // BIGINT → número
  let ultimo: Error | null = null;
  for (let intento = 1; intento <= 12; intento++) {
    const nuevo = new pg.Pool({ connectionString: URL_POSTGRES, ssl: opcionesSsl(), max: 3, connectionTimeoutMillis: 15000, idleTimeoutMillis: 30000 });
    nuevo.on('error', (e) => { estado.ultimoError = e.message; });
    try {
      await nuevo.query(`
        CREATE TABLE IF NOT EXISTS cinetream_filas (tabla TEXT NOT NULL, id TEXT NOT NULL, orden INTEGER NOT NULL, datos TEXT NOT NULL, actualizado BIGINT NOT NULL, PRIMARY KEY (tabla, id));
        CREATE TABLE IF NOT EXISTS cinetream_documentos (nombre TEXT PRIMARY KEY, datos TEXT NOT NULL, actualizado BIGINT NOT NULL);
        CREATE TABLE IF NOT EXISTS cinetream_archivos (ruta TEXT PRIMARY KEY, contenido BYTEA NOT NULL, tamano BIGINT NOT NULL, modificado BIGINT NOT NULL);`);
      pool = nuevo;
      return;
    } catch (e) {
      ultimo = e as Error;
      await nuevo.end().catch(() => {});
      console.error(`   Postgres: no se pudo conectar (intento ${intento} de 12): ${ultimo.message}`);
      await espera(5000);
    }
  }
  // Mejor no arrancar que arrancar vacío y después pisar los datos buenos
  throw new Error(`No se pudo conectar con Postgres (DATABASE_URL): ${ultimo?.message}`);
}

const NOMBRE = /^[a-z_]+$/;
const tablasLocales = (db: DatabaseSync) =>
  (db.prepare("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'").all() as { name: string }[])
    .map((t) => t.name).filter((t) => t !== 'documentos' && NOMBRE.test(t));
const crearTabla = (db: DatabaseSync, t: string) =>
  db.exec(`CREATE TABLE IF NOT EXISTS ${t} (id TEXT PRIMARY KEY, orden INTEGER NOT NULL, datos TEXT NOT NULL, actualizado INTEGER NOT NULL)`);

/**
 * Al arrancar: si Postgres tiene datos, la SQLite queda igual a Postgres. Si está vacío (o se restauró un respaldo),
 * se sube lo que tenga la SQLite.
 */
export async function sincronizarAlArrancar(db: DatabaseSync, { subir = false } = {}): Promise<void> {
  if (!pool) return;
  const { rows: [{ n }] } = await pool.query('SELECT (SELECT count(*) FROM cinetream_filas) + (SELECT count(*) FROM cinetream_documentos) AS n');
  if (Number(n) > 0 && !subir) {
    const filas = (await pool.query('SELECT tabla, id, orden, datos, actualizado FROM cinetream_filas ORDER BY tabla, orden')).rows;
    const docs = (await pool.query('SELECT nombre, datos, actualizado FROM cinetream_documentos')).rows;
    db.exec('BEGIN IMMEDIATE');
    try {
      for (const t of tablasLocales(db)) db.exec(`DELETE FROM ${t}`);
      db.exec('DELETE FROM documentos');
      const creadas = new Set<string>();
      for (const f of filas) {
        if (!NOMBRE.test(f.tabla)) continue;
        if (!creadas.has(f.tabla)) { crearTabla(db, f.tabla); creadas.add(f.tabla); }
        db.prepare(`INSERT INTO ${f.tabla} (id, orden, datos, actualizado) VALUES (?, ?, ?, ?)`).run(f.id, f.orden, f.datos, f.actualizado);
      }
      const doc = db.prepare('INSERT INTO documentos (nombre, datos, actualizado) VALUES (?, ?, ?)');
      for (const d of docs) doc.run(d.nombre, d.datos, d.actualizado);
      db.exec('COMMIT');
    } catch (e) { db.exec('ROLLBACK'); throw e; }
    console.log(`   Postgres: se cargaron ${filas.length} filas y ${docs.length} ajustes`);
    return;
  }
  // Subir todo lo local (Postgres vacío, o se restauró un respaldo)
  const filas: { tabla: string; id: string; orden: number; datos: string; actualizado: number }[] = [];
  for (const t of tablasLocales(db)) {
    for (const f of db.prepare(`SELECT id, orden, datos, actualizado FROM ${t}`).all() as any[]) filas.push({ tabla: t, ...f });
  }
  const docs = db.prepare('SELECT nombre, datos, actualizado FROM documentos').all() as any[];
  const c = await pool.connect();
  try {
    await c.query('BEGIN');
    await c.query('DELETE FROM cinetream_filas; DELETE FROM cinetream_documentos;');
    for (let i = 0; i < filas.length; i += 500) {
      const lote = filas.slice(i, i + 500);
      await c.query('INSERT INTO cinetream_filas SELECT * FROM unnest($1::text[], $2::text[], $3::int[], $4::text[], $5::bigint[])',
        [lote.map((f) => f.tabla), lote.map((f) => f.id), lote.map((f) => f.orden), lote.map((f) => f.datos), lote.map((f) => f.actualizado)]);
    }
    if (docs.length) {
      await c.query('INSERT INTO cinetream_documentos SELECT * FROM unnest($1::text[], $2::text[], $3::bigint[])',
        [docs.map((d) => d.nombre), docs.map((d) => d.datos), docs.map((d) => d.actualizado)]);
    }
    await c.query('COMMIT');
  } catch (e) { await c.query('ROLLBACK').catch(() => {}); throw e; } finally { c.release(); }
  if (filas.length || docs.length) console.log(`   Postgres: se subieron ${filas.length} filas y ${docs.length} ajustes`);
}

// ---------- Copia de cada cambio ----------
function encolar(clave: string, op: Op) {
  if (!pool) return;
  pendientes.delete(clave); // queda al final: se respeta el orden de los cambios
  pendientes.set(clave, op);
  if (!copiando && !reintento) copiando = copiar();
}
export const fila = (tabla: string, id: string, orden: number, datos: string, actualizado: number) =>
  encolar(`f|${tabla}|${id}`, { tipo: 'fila', tabla, id, orden, datos, actualizado });
export const borrarFila = (tabla: string, id: string) => encolar(`f|${tabla}|${id}`, { tipo: 'borrar', tabla, id });
export const documento = (nombre: string, datos: string, actualizado: number) =>
  encolar(`d|${nombre}`, { tipo: 'documento', nombre, datos, actualizado });

async function copiar(): Promise<void> {
  await Promise.resolve(); // junta los cambios del mismo momento en una sola transacción
  try {
    while (pool && pendientes.size) {
      const lote = [...pendientes.entries()];
      pendientes.clear();
      let c: import('pg').PoolClient | null = null;
      try {
        c = await pool.connect();
        await c.query('BEGIN');
        for (const [, op] of lote) {
          if (op.tipo === 'fila') {
            await c.query(`INSERT INTO cinetream_filas (tabla, id, orden, datos, actualizado) VALUES ($1, $2, $3, $4, $5)
              ON CONFLICT (tabla, id) DO UPDATE SET orden = excluded.orden, datos = excluded.datos, actualizado = excluded.actualizado`,
            [op.tabla, op.id, op.orden, op.datos, op.actualizado]);
          } else if (op.tipo === 'borrar') {
            await c.query('DELETE FROM cinetream_filas WHERE tabla = $1 AND id = $2', [op.tabla, op.id]);
          } else {
            await c.query(`INSERT INTO cinetream_documentos (nombre, datos, actualizado) VALUES ($1, $2, $3)
              ON CONFLICT (nombre) DO UPDATE SET datos = excluded.datos, actualizado = excluded.actualizado`, [op.nombre, op.datos, op.actualizado]);
          }
        }
        await c.query('COMMIT');
        estado.ultimaCopia = Date.now();
        estado.copiadas += lote.length;
        estado.ultimoError = '';
      } catch (e) {
        await c?.query('ROLLBACK').catch(() => {});
        // Se devuelven al principio, salvo los que ya cambiaron de nuevo mientras tanto
        const despues = [...pendientes.entries()];
        pendientes.clear();
        for (const [k, op] of lote) pendientes.set(k, op);
        for (const [k, op] of despues) { pendientes.delete(k); pendientes.set(k, op); }
        throw e;
      } finally { c?.release(); }
    }
  } catch (e) {
    estado.ultimoError = (e as Error).message;
    console.error(`Postgres: no se pudo copiar (${pendientes.size} cambios pendientes, se reintenta): ${estado.ultimoError}`);
    reintento = setTimeout(() => { reintento = null; copiando = copiar(); }, 5000);
  } finally {
    copiando = null;
  }
}

/** Espera a que se copie todo lo pendiente (por ejemplo, antes de apagarse). */
export async function vaciar(maxMs = 15000): Promise<boolean> {
  const limite = Date.now() + maxMs;
  while (pendientes.size || copiando) {
    if (Date.now() > limite) return false;
    if (!copiando) {
      if (reintento) { clearTimeout(reintento); reintento = null; }
      copiando = copiar();
    }
    await copiando;
    if (pendientes.size && reintento) await espera(1000); // falló: se espera un poco antes de volver a probar
  }
  return true;
}

// ---------- Archivos (portadas y piezas de publicidad) ----------
const conocidos = new Map<string, string>(); // ruta → «tamaño|fecha»
const firma = (s: { size: number; mtimeMs: number }) => `${s.size}|${Math.floor(s.mtimeMs)}`;

function recorrer(base: string): string[] {
  const salida: string[] = [];
  for (const carpeta of CARPETAS_ARCHIVOS) {
    const dir = path.join(base, carpeta);
    if (!existsSync(dir)) continue;
    for (const nombre of readdirSync(dir)) {
      if (nombre.startsWith('.') || nombre.endsWith('.parcial')) continue;
      const ruta = `${carpeta}/${nombre}`;
      try { if (statSync(path.join(base, ruta)).isFile()) salida.push(ruta); } catch { /* se borró recién */ }
    }
  }
  return salida;
}

async function bajarArchivos(base: string) {
  if (!pool) return;
  const { rows } = await pool.query('SELECT ruta, modificado FROM cinetream_archivos');
  for (const { ruta, modificado } of rows as { ruta: string; modificado: number }[]) {
    const [carpeta, nombre, ...resto] = ruta.split('/');
    if (resto.length || !CARPETAS_ARCHIVOS.includes(carpeta) || !nombre || nombre !== path.basename(nombre) || nombre.startsWith('.')) continue;
    const destino = path.join(base, carpeta, nombre);
    try {
      const s = statSync(destino);
      if (Math.floor(s.mtimeMs) === modificado) { conocidos.set(ruta, firma(s)); continue; }
    } catch { /* no está: se baja */ }
    const { rows: [a] } = await pool.query('SELECT contenido FROM cinetream_archivos WHERE ruta = $1', [ruta]);
    if (!a) continue;
    mkdirSync(path.dirname(destino), { recursive: true });
    writeFileSync(destino, a.contenido);
    utimesSync(destino, new Date(), new Date(modificado));
    conocidos.set(ruta, firma(statSync(destino)));
  }
  estado.archivos = conocidos.size;
}

let revisando = false;
async function revisarArchivos(base: string) {
  if (!pool || revisando) return;
  revisando = true;
  try {
    const ahora = new Set(recorrer(base));
    for (const ruta of ahora) {
      const s = statSync(path.join(base, ruta));
      const f = firma(s);
      if (conocidos.get(ruta) === f) continue;
      if (s.size > MAX_ARCHIVO) { conocidos.set(ruta, f); console.warn(`Postgres: ${ruta} pesa más de 25 MB y no se copia`); continue; }
      await pool.query(`INSERT INTO cinetream_archivos (ruta, contenido, tamano, modificado) VALUES ($1, $2, $3, $4)
        ON CONFLICT (ruta) DO UPDATE SET contenido = excluded.contenido, tamano = excluded.tamano, modificado = excluded.modificado`,
      [ruta, readFileSync(path.join(base, ruta)), s.size, Math.floor(s.mtimeMs)]);
      conocidos.set(ruta, f);
    }
    for (const ruta of [...conocidos.keys()]) {
      if (ahora.has(ruta)) continue;
      await pool.query('DELETE FROM cinetream_archivos WHERE ruta = $1', [ruta]);
      conocidos.delete(ruta);
    }
    estado.archivos = conocidos.size;
  } catch (e) {
    estado.ultimoError = (e as Error).message;
  } finally {
    revisando = false;
  }
}

/** Baja los archivos guardados y después revisa cada 15 segundos si hay nuevos, cambiados o borrados. */
export async function empezarArchivos(base: string) {
  if (!pool) return;
  await bajarArchivos(base);
  await revisarArchivos(base);
  setInterval(() => void revisarArchivos(base), 15000).unref();

  // Render avisa con SIGTERM antes de apagar (en cada actualización): se termina de copiar y recién ahí se sale
  let saliendo = false;
  const apagar = async (senal: string) => {
    if (saliendo) return;
    saliendo = true;
    await revisarArchivos(base);
    const ok = await vaciar();
    if (!ok) console.error(`Postgres: quedaron ${pendientes.size} cambios sin copiar al apagar`);
    await pool?.end().catch(() => {});
    process.exit(senal === 'SIGINT' ? 130 : 0);
  };
  process.once('SIGTERM', () => void apagar('SIGTERM'));
  process.once('SIGINT', () => void apagar('SIGINT'));
}
