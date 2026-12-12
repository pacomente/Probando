// Videos en Byse (tu cuenta): listar, ver datos, subir por link y armar el reproductor para insertar.
// Se configura con variables de entorno (en Render: Environment):
//   BYSE_CLAVE        la API key de tu cuenta de Byse
//   BYSE_REPRODUCTOR  (opcional) dirección del reproductor; si no, se le pregunta a la API (get/domain)
//   BYSE_API          (opcional) dirección de la API; por defecto https://api.byse.sx
// La clave nunca sale del servidor: el navegador solo recibe el reproductor de cada película.
import type { InfoImportada } from './tipos.ts';

const cfg = () => ({
  clave: process.env.BYSE_CLAVE || '',
  api: (process.env.BYSE_API || 'https://api.byse.sx').replace(/\/$/, ''),
  reproductor: (process.env.BYSE_REPRODUCTOR || '').replace(/\/$/, ''),
});

export const byseConfigurado = (): boolean => Boolean(cfg().clave);
export const CODIGO = /^[a-z0-9]{8,16}$/i;

export class ErrorByse extends Error {}

type Respuesta = { status?: number | string; msg?: string; result?: any; [campo: string]: any };

async function api(ruta: string, params: Record<string, string | number | undefined> = {}): Promise<Respuesta> {
  const c = cfg();
  if (!c.clave) throw new ErrorByse('Falta la API key de Byse (variable BYSE_CLAVE).');
  const q = new URLSearchParams({ key: c.clave });
  for (const [k, v] of Object.entries(params)) if (v !== undefined && v !== '') q.set(k, String(v));
  let r: Response;
  try {
    r = await fetch(`${c.api}/${ruta}?${q}`, { headers: { 'User-Agent': 'Cinetream/1.0' }, signal: AbortSignal.timeout(20000) });
  } catch (e) {
    throw new ErrorByse(e.name === 'TimeoutError' ? 'Byse tardó demasiado en responder.' : 'No se pudo conectar con Byse.');
  }
  const datos = (await r.json().catch(() => null)) as Respuesta | null;
  if (!datos) throw new ErrorByse(`Byse respondió algo inesperado (${r.status}).`);
  if (Number(datos.status) !== 200) {
    const msg = String(datos.msg || '');
    if (/key|auth|login|token/i.test(msg) || r.status === 401 || r.status === 403) throw new ErrorByse('La API key de Byse no es válida (revisá BYSE_CLAVE).');
    throw new ErrorByse(`Byse: ${msg || `error ${datos.status}`}`);
  }
  return datos;
}

// ---------- Dirección del reproductor ----------
// La API la informa (get/domain) y puede cambiar: se pregunta como mucho una vez por hora
let dominio = { valor: '', fecha: 0 };
async function dominioReproductor(): Promise<string> {
  const c = cfg();
  if (c.reproductor) return c.reproductor;
  // Si la última consulta falló, se vuelve a probar a los 5 minutos (así el catálogo no espera a Byse en cada pedido)
  if (Date.now() - dominio.fecha < (dominio.valor ? 3600000 : 300000)) return dominio.valor || REPRODUCTOR_POR_DEFECTO;
  dominio.fecha = Date.now();
  if (!c.clave) return dominio.valor || REPRODUCTOR_POR_DEFECTO;
  try {
    const d = await api('get/domain');
    const nuevo = String(d.new_domain || d.result?.new_domain || '').trim();
    if (nuevo) dominio = { valor: nuevo.includes('//') ? nuevo.replace(/\/$/, '') : `https://${nuevo}`, fecha: Date.now() };
  } catch { /* se usa el último conocido */ }
  // Sin dato de la API, se usa el reproductor de Byse conocido (la página principal byse.sx puede no dejar insertarlo)
  return dominio.valor || REPRODUCTOR_POR_DEFECTO;
}
const REPRODUCTOR_POR_DEFECTO = 'https://fpgvjbo5k8c8rd.org';

/** Dominios del reproductor de Byse que ya se conocen (para reconocer los links pegados como videos de Byse). */
export function dominiosByse(): string[] {
  return [REPRODUCTOR_POR_DEFECTO, dominio.valor, cfg().reproductor]
    .map((d) => { try { return d ? new URL(d).hostname : ''; } catch { return ''; } }).filter(Boolean);
}

/** Dominio vigente del reproductor de Byse (cambia cada tanto; se pregunta como mucho una vez por hora). */
export const dominioActual = (): Promise<string> => dominioReproductor();

/**
 * Pasa un reproductor guardado al dominio vigente: Byse cambia de dominio y los viejos (o la página principal)
 * muestran «access blocked on this domain». Mantiene los parámetros (logo, portada).
 */
export function alDominio(embed: string, codigo: string, dominioVigente: string): string {
  try {
    const u = new URL(embed);
    return `${dominioVigente}/e/${codigo}${u.search}`;
  } catch { return `${dominioVigente}/e/${codigo}`; }
}

/** Link del reproductor para insertar (el que se deja mostrar dentro de Cinetream). */
export async function reproductorDe(codigo: string): Promise<string> {
  return `${await dominioReproductor()}/e/${codigo}`;
}

/** Agrega el logo de Cinetream y la portada al reproductor de Byse (parámetros logo y poster). */
export function conMarca(embed: string, { logo, portada }: { logo?: string; portada?: string | null }): string {
  try {
    const u = new URL(embed);
    if (logo && !u.searchParams.has('logo')) u.searchParams.set('logo', logo);
    if (portada && /^https?:\/\//.test(portada) && !u.searchParams.has('poster')) u.searchParams.set('poster', portada);
    return u.href;
  } catch { return embed; }
}

// ---------- Archivos ----------
const numero = (v: unknown) => Number(v) || 0;
const segura = (u: unknown) => (u ? String(u).replace(/^http:/, 'https:') : null);

export interface ArchivoByse {
  codigo: string; titulo: string; segundos: number; miniatura: string | null; listo: boolean;
  publico: boolean; subido: string | null; vistas: number; reproductor: string;
}

async function archivo(f: Record<string, any>): Promise<ArchivoByse> {
  const codigo = String(f.file_code || f.filecode);
  return {
    codigo,
    titulo: f.title || f.name || f.file_title || codigo,
    segundos: numero(f.length || f.file_length),
    miniatura: segura(f.thumbnail || f.player_img || f.splash),
    listo: numero(f.canplay) === 1,
    publico: String(f.public ?? f.file_public ?? '1') === '1',
    subido: f.uploaded || f.created || null,
    vistas: numero(f.views),
    reproductor: await reproductorDe(codigo),
  };
}

export async function cuenta() {
  const { result: r } = await api('account/info');
  return {
    usuario: r?.login || r?.email || '', usado: numero(r?.storage_used), libre: numero(r?.storage_left),
    premium: Boolean(r?.premium || r?.premim_expire || r?.premium_expire), vence: r?.premium_expire || r?.premim_expire || null,
  };
}

export async function archivos({ pagina = 1, titulo = '', porPagina = 24 } = {}) {
  const { result } = await api('file/list', { page: pagina, per_page: porPagina, title: titulo });
  // La API devuelve la lista sola o dentro de «files», según la versión
  const lista: Record<string, any>[] = Array.isArray(result) ? result : result?.files || [];
  const validos = lista.filter((f) => Number(f.status ?? 200) === 200 && (f.file_code || f.filecode));
  const total = numero(result?.results_total) || validos.length;
  return { archivos: await Promise.all(validos.map(archivo)), total, paginas: Math.max(1, numero(result?.pages) || 1) };
}

async function imagen(tipo: 'thumb' | 'splash', codigo: string): Promise<string | null> {
  try {
    const { result } = await api(`images/${tipo}`, { file_code: codigo });
    return segura(result?.[tipo === 'thumb' ? 'thumbnail' : 'splash'] || result?.thumbnail || result?.splash || (typeof result === 'string' ? result : null));
  } catch { return null; }
}

export async function infoArchivo(codigo: string): Promise<ArchivoByse | null> {
  if (!CODIGO.test(codigo)) throw new ErrorByse('Ese código de video de Byse no es válido.');
  const { result } = await api('file/info', { file_code: codigo });
  const f = Array.isArray(result) ? result[0] : result;
  if (!f || Number(f.status) === 404) return null;
  const a = await archivo(f);
  // La imagen grande (splash) queda mejor como portada que la miniatura
  a.miniatura = (await imagen('splash', codigo)) || a.miniatura || (await imagen('thumb', codigo));
  return a;
}

// ---------- Subir por link ----------
// Byse baja el video directo a tu cuenta. Se recuerdan los pedidos para mostrar el avance.
const pedidos = new Map<string, { url: string; fecha: number }>();
export async function subirPorLink(url: string): Promise<{ codigo: string | null }> {
  const { result } = await api('remote/add', { url });
  const codigo = result?.filecode || null;
  if (codigo) pedidos.set(codigo, { url, fecha: Date.now() });
  return { codigo };
}

export async function subidasPendientes() {
  const lista: { url: string; progreso: number; estado: string; codigo: string; error: string }[] = [];
  for (const [codigo, p] of pedidos) {
    try {
      const { result: r } = await api('remote/status', { file_code: codigo });
      const estado = String(r?.status || 'PENDING');
      const progreso = numero(String(r?.progress || '0').replace('%', ''));
      if (estado === 'OK' || estado === 'COMPLETED' || progreso >= 100) { pedidos.delete(codigo); continue; }
      lista.push({ url: p.url, progreso, estado, codigo, error: r?.error_msg || '' });
    } catch {
      if (Date.now() - p.fecha > 86400000) pedidos.delete(codigo);
    }
  }
  return lista;
}

/** Datos para «Agregar con un link» a partir del código de un video. */
export async function datosParaImportar(codigo: string, linkPegado?: string): Promise<InfoImportada> {
  const f = byseConfigurado() ? await infoArchivo(codigo) : null;
  if (byseConfigurado() && !f) throw new ErrorByse('Ese video no está en tu cuenta de Byse o fue borrado.');
  if (f && !f.listo) throw new ErrorByse('Byse todavía está procesando ese video. Probá en unos minutos.');
  const pegadoEsReproductor = /\/e\/[a-z0-9]+/i.test(linkPegado || '');
  return {
    tipo: 'embed',
    sitio: 'Byse',
    byse: codigo,
    embed: pegadoEsReproductor && linkPegado ? linkPegado : await reproductorDe(codigo),
    fuente: linkPegado || (await reproductorDe(codigo)),
    titulo: f?.titulo || 'Película',
    duracionMin: f?.segundos ? Math.round(f.segundos / 60) : 0,
    portada: f?.miniatura || null,
  };
}

/** ¿Sigue disponible? (para «Revisar links») */
export async function revisarByse(codigo: string): Promise<{ ok: boolean; detalle: string }> {
  try {
    const f = await infoArchivo(codigo);
    if (!f) return { ok: false, detalle: 'El video fue borrado de Byse' };
    if (!f.listo) return { ok: false, detalle: 'Byse todavía lo está procesando' };
    return { ok: true, detalle: 'Funciona' };
  } catch (e) {
    return { ok: false, detalle: e.message };
  }
}
