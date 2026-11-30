// Copia permanente en Postgres: un servidor nuevo, con la carpeta de datos vacía (como Render gratis al reiniciar),
// tiene que encontrar las cuentas y los archivos del anterior. Corre si está la variable CINETREAM_PRUEBA_POSTGRES
// (en GitHub se levanta un Postgres para esto).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawn, type ChildProcess } from 'node:child_process';
import { once } from 'node:events';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { carpetaTemporal } from './preparar.ts';

const URL_PG = process.env.CINETREAM_PRUEBA_POSTGRES;
const raiz = path.join(path.dirname(fileURLToPath(import.meta.url)), '..');
const PUERTO = String(4900 + Math.floor(Math.random() * 90));
const B = `http://127.0.0.1:${PUERTO}`;

async function arrancar(carpeta: string): Promise<ChildProcess> {
  const s = spawn(process.execPath, ['server.js'], { cwd: raiz, env: { ...process.env, DATABASE_URL: URL_PG, CARPETA_DATOS: carpeta, PORT: PUERTO, HOST: '127.0.0.1' } });
  let salida = '';
  s.stdout!.on('data', (d) => { salida += d; });
  s.stderr!.on('data', (d) => { salida += d; });
  for (let i = 0; i < 150; i++) {
    if (s.exitCode !== null) throw new Error(`El servidor se cerró al arrancar:\n${salida}`);
    try { if ((await fetch(`${B}/api/planes`)).ok) return s; } catch { /* todavía arrancando */ }
    await new Promise((r) => setTimeout(r, 100));
  }
  throw new Error(`El servidor no arrancó:\n${salida}`);
}

async function apagar(s: ChildProcess) {
  s.kill('SIGTERM'); // como Render al actualizar: termina de copiar y se apaga solo
  const [codigo] = await once(s, 'exit');
  assert.equal(codigo, 0, 'se apaga bien después de copiar lo pendiente');
}

test('las cuentas y las portadas sobreviven a un servidor sin disco', { skip: !URL_PG && 'sin CINETREAM_PRUEBA_POSTGRES' }, async () => {
  const email = `pg${Date.now()}@ejemplo.com`;
  const primera = carpetaTemporal();
  let s = await arrancar(primera);
  const alta = await fetch(`${B}/api/cuenta/registrar`, { method: 'POST', body: JSON.stringify({ email, clave: 'clave1234' }) });
  assert.equal(alta.status, 200);
  mkdirSync(path.join(primera, 'portadas'), { recursive: true });
  writeFileSync(path.join(primera, 'portadas', 'prueba-pg.jpg'), 'portada');
  await apagar(s); // al apagarse también copia los archivos nuevos

  const segunda = carpetaTemporal(); // vacía: como un reinicio en Render gratis
  s = await arrancar(segunda);
  try {
    const entrar = await fetch(`${B}/api/cuenta/entrar`, { method: 'POST', body: JSON.stringify({ email, clave: 'clave1234' }) });
    assert.equal(entrar.status, 200, 'la cuenta sigue existiendo');
    assert.equal(readFileSync(path.join(segunda, 'portadas', 'prueba-pg.jpg'), 'utf8'), 'portada');
  } finally {
    await apagar(s);
  }
});
