# Despliegue y CI/CD: plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Publicar Coffee Vibes en Render, Vercel y Neon sin costo, con CI en GitHub Actions.

**Architecture:** Un workflow de GitHub Actions verifica backend, frontend e imagen Docker. Render despliega el backend desde `render.yaml` cuando los checks pasan y Vercel despliega el frontend desde Git. Los secretos viven en los paneles de cada servicio.

**Tech Stack:** GitHub Actions, Render (Docker), Vercel, Neon, Java 21, Spring Boot 4.2.1, Next.js 16.

**Spec:** `docs/superpowers/specs/2026-12-30-deploy-cicd-design.md`

## Global Constraints

- Costo cero. Sin Railway.
- No cambia el contrato de la API.
- Ningún secreto en el repositorio.
- Mercado Pago en modo prueba con usuarios de prueba y `APP_MP_SANDBOX=false`.
- Versiones: backend `3.0.1` (`pom.xml` y `OpenApiConfig.java`), frontend `1.1.0`. Se suben una sola vez en la rama.
- Rama `feat/deploy-cicd`. Commits en formato Conventional Commits, **sin** `Co-Authored-By`.
- No hacer push, abrir PR ni mergear sin que el usuario lo pida.
- Antes de tocar Java, invocar las skills `spring-boot-pro` y `ponytail`.
- Todos los comandos son Bash y parten de la raíz del repositorio.

## Archivos

| Archivo | Responsabilidad |
|---|---|
| `app/frontend/src/components/auth/login-form.tsx` | Deja de mostrar cuentas de prueba |
| `app/frontend/src/lib/slow-notice.ts` (nuevo) | Decide cuándo mostrar y cerrar el aviso de arranque lento |
| `app/frontend/src/lib/slow-notice.test.mjs` (nuevo) | Tests del módulo anterior |
| `app/frontend/src/lib/api-client.ts` | Conecta el aviso con axios y sonner |
| `.github/workflows/ci.yml` (nuevo) | CI |
| `render.yaml` (nuevo) | Servicio del backend en Render |
| `docs/despliegue.md` (nuevo) | Guía paso a paso para el usuario |

---

### Task 1: Quitar las cuentas de prueba publicadas

**Files:**
- Modify: `app/frontend/src/components/auth/login-form.tsx` (líneas 16 y 207-216)
- Modify: `app/frontend/README.md` (tabla de cuentas, cerca de la línea 73)
- Modify: `docs/desarrollo-local.md` (nota del recuadro, sección "Frontend")

**Interfaces:** ninguna.

- [ ] **Step 1: Quitar el recuadro del login**

Borrar este bloque completo:

```tsx
      <div className="mt-5 rounded-3xl border border-tueste/15 bg-pergamino/65 p-3 shadow-[inset_0_1px_0_rgba(255,255,255,0.7)]">
        <p className="flex items-center gap-2 font-mono text-[10px] uppercase tracking-wider text-espresso/45">
          <Sparkles className="h-3.5 w-3.5 text-miel" />
          Cuentas de prueba
        </p>
        <ul className="mt-1.5 grid gap-1 text-xs text-espresso/58">
          <li>cliente@test.com / test123</li>
          <li>admin@coffeevibes.com / admin123</li>
        </ul>
      </div>
```

Y cambiar el import:

```tsx
import { Coffee } from "lucide-react";
```

- [ ] **Step 2: Quitar las cuentas de la documentación**

En `app/frontend/README.md`, sustituir la tabla de cuentas (encabezado y filas de Cliente y Admin) por:

```markdown
No hay cuentas precargadas: registra un cliente desde la aplicación. El administrador se crea con `ADMIN_EMAIL` y `ADMIN_PASSWORD` en el backend.
```

En `docs/desarrollo-local.md`, borrar la cita que empieza por `> El recuadro de cuentas de prueba de la pantalla de login`.

- [ ] **Step 3: Verificar**

```bash
grep -rnE "admin123|test123" app/frontend/src app/frontend/README.md docs/desarrollo-local.md README.md
cd app/frontend && npm run lint && npm run build
```

Esperado: `grep` sin resultados; lint y build terminan sin errores.

- [ ] **Step 4: Commit**

```bash
git add app/frontend/src/components/auth/login-form.tsx app/frontend/README.md docs/desarrollo-local.md
git commit -m "fix(frontend): remove published test accounts"
```

---

### Task 2: Aviso de arranque en frío

**Files:**
- Create: `app/frontend/src/lib/slow-notice.ts`
- Create: `app/frontend/src/lib/slow-notice.test.mjs`
- Modify: `app/frontend/src/lib/api-client.ts`
- Modify: `app/frontend/package.json` y `package-lock.json`

**Interfaces:**
- Produces: `createSlowNotice(show: () => void, hide: () => void, delayMs = 5000): () => () => void`. Cada llamada a la función devuelta empieza a medir una petición y devuelve `done()`.
- Produces: script `npm test`, que la Task 3 usa en CI.

- [ ] **Step 1: Escribir el test que falla**

`app/frontend/src/lib/slow-notice.test.mjs` (es `.mjs` para que `next build` no lo incluya en la comprobación de tipos):

```js
import { test, mock } from "node:test";
import assert from "node:assert/strict";
import { createSlowNotice } from "./slow-notice.ts";

function setup() {
  mock.timers.reset();
  mock.timers.enable({ apis: ["setTimeout"] });
  const calls = [];
  const track = createSlowNotice(() => calls.push("show"), () => calls.push("hide"), 5000);
  return { calls, track };
}

test("una petición rápida no muestra aviso", () => {
  const { calls, track } = setup();
  const done = track();
  mock.timers.tick(4999);
  done();
  mock.timers.tick(1);
  assert.deepEqual(calls, []);
});

test("una petición lenta muestra el aviso y lo cierra al terminar", () => {
  const { calls, track } = setup();
  const done = track();
  mock.timers.tick(5000);
  assert.deepEqual(calls, ["show"]);
  done();
  assert.deepEqual(calls, ["show", "hide"]);
});

test("varias lentas comparten un aviso, que se cierra con la última", () => {
  const { calls, track } = setup();
  const a = track();
  const b = track();
  mock.timers.tick(5000);
  a();
  a();
  assert.deepEqual(calls, ["show"]);
  b();
  assert.deepEqual(calls, ["show", "hide"]);
});
```

- [ ] **Step 2: Añadir el script y comprobar que falla**

En `app/frontend/package.json`, dentro de `scripts`:

```json
"test": "node --test src/lib/slow-notice.test.mjs"
```

```bash
cd app/frontend && npm test
```

Esperado: FALLA porque no existe `./slow-notice.ts` (`ERR_MODULE_NOT_FOUND`).

- [ ] **Step 3: Implementar**

`app/frontend/src/lib/slow-notice.ts`:

```ts
export function createSlowNotice(show: () => void, hide: () => void, delayMs = 5000) {
  let slow = 0;
  return function track() {
    let counted = false;
    const timer = setTimeout(() => {
      counted = true;
      if (slow++ === 0) show();
    }, delayMs);
    return function done() {
      clearTimeout(timer);
      if (counted && --slow === 0) hide();
      counted = false;
    };
  };
}
```

```bash
cd app/frontend && npm test
```

Esperado: 3 tests pasan.

- [ ] **Step 4: Conectar con axios**

En `app/frontend/src/lib/api-client.ts`, añadir los imports y la declaración después de los imports actuales:

```ts
import { toast } from "sonner";
import { createSlowNotice } from "./slow-notice";

declare module "axios" {
  interface InternalAxiosRequestConfig {
    slowDone?: () => void;
  }
}

const trackSlow = createSlowNotice(
  () => toast.loading("El servidor está despertando, puede tardar un minuto.", { id: "cold-start" }),
  () => toast.dismiss("cold-start")
);
```

Sustituir el interceptor de petición por:

```ts
// Adjunta el token JWT a cada request si existe (solo en cliente).
api.interceptors.request.use((config) => {
  if (typeof window !== "undefined") {
    const token = window.localStorage.getItem(TOKEN_KEY);
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    config.slowDone = trackSlow();
  }
  return config;
});
```

Y en el interceptor de respuesta, cerrar el aviso en las dos ramas:

```ts
api.interceptors.response.use(
  (response) => {
    response.config.slowDone?.();
    return response;
  },
  (error: AxiosError<ApiError>) => {
    error.config?.slowDone?.();
    const data = error.response?.data;
    const message = data?.error?.message || "Ocurrió un error inesperado.";
    const code = data?.error?.code || "UNKNOWN_ERROR";
    return Promise.reject(
      new ApiRequestError(message, code, error.response?.status, data?.error?.details)
    );
  }
);
```

- [ ] **Step 5: Subir la versión y verificar**

```bash
cd app/frontend && npm version 1.1.0 --no-git-tag-version && npm test && npm run lint && npm run build
```

Esperado: todo en verde; `package.json` y `package-lock.json` en `1.1.0`.

- [ ] **Step 6: Verificar en el navegador**

Levantar el frontend apuntando a un servidor que tarde 8 segundos en responder:

```bash
node -e "require('http').createServer((q,r)=>{r.setHeader('Access-Control-Allow-Origin','*');r.setHeader('Access-Control-Allow-Headers','*');if(q.method==='OPTIONS')return r.end();setTimeout(()=>{r.setHeader('Content-Type','application/json');r.end('{\"success\":true,\"data\":[]}')},8000)}).listen(3999)"
NEXT_PUBLIC_API_URL=http://localhost:3999/api npm --prefix app/frontend run dev
```

(Cada comando en su propio proceso en segundo plano; el segundo con el panel Browser en `http://localhost:3001/tienda`.) Esperado: el aviso aparece a los 5 segundos y desaparece cuando llega la respuesta. Detener los dos procesos.

- [ ] **Step 7: Commit**

```bash
git add app/frontend/src/lib app/frontend/package.json app/frontend/package-lock.json
git commit -m "feat(frontend): warn when the server is waking up"
```

---

### Task 3: Workflow de CI

**Files:**
- Create: `.github/workflows/ci.yml`
- Modify: `app/backend/mvnw` (solo el permiso)

**Interfaces:**
- Consumes: script `npm test` de la Task 2.
- Produces: checks llamados `backend`, `frontend` y `docker`, que Render y la protección de `main` usan.

- [ ] **Step 1: Marcar `mvnw` como ejecutable**

```bash
git update-index --chmod=+x app/backend/mvnw
git ls-files -s app/backend/mvnw
```

Esperado: la línea empieza por `100755`.

- [ ] **Step 2: Crear `.github/workflows/ci.yml`**

```yaml
name: CI

on:
  pull_request:
  push:
    branches: [main]

permissions:
  contents: read

concurrency:
  group: ci-${{ github.ref }}
  cancel-in-progress: ${{ github.event_name == 'pull_request' }}

jobs:
  backend:
    runs-on: ubuntu-latest
    defaults:
      run:
        working-directory: app/backend
    steps:
      - uses: actions/checkout@v7
      - uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: 21
          cache: maven
      - run: ./mvnw -B verify

  frontend:
    runs-on: ubuntu-latest
    defaults:
      run:
        working-directory: app/frontend
    steps:
      - uses: actions/checkout@v7
      - uses: actions/setup-node@v7
        with:
          node-version: 22
          cache: npm
          cache-dependency-path: app/frontend/package-lock.json
      - run: npm ci
      - run: npm run lint
      - run: npm test
      - run: npm run build

  docker:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v7
      - run: docker build app/backend
```

- [ ] **Step 3: Verificar en local lo que el workflow ejecuta**

Requiere Docker Desktop encendido (pedirlo al usuario si no lo está).

```bash
cd app/backend && ./mvnw -B verify
```

```bash
docker build app/backend
```

Esperado: `BUILD SUCCESS` y la imagen construida. Si algún test falla, corregirlo con `superpowers:systematic-debugging` antes de seguir.

- [ ] **Step 4: Commit**

```bash
git add .github/workflows/ci.yml
git commit -m "ci: add github actions workflow"
```

El workflow en sí solo se puede verificar en GitHub: ocurre en la Task 6.

---

### Task 4: `render.yaml` y versión del backend

**Files:**
- Create: `render.yaml`
- Modify: `app/backend/pom.xml:14` (la línea `<version>3.0.0</version>` del proyecto, no la del parent)
- Modify: `app/backend/src/main/java/com/alfredontdev/coffeevibes/shared/config/OpenApiConfig.java:17`

**Interfaces:**
- Produces: servicio `coffee-vibes-api`; las variables con `sync: false` se documentan en la Task 5.

- [ ] **Step 1: Crear `render.yaml` en la raíz**

```yaml
services:
  - type: web
    name: coffee-vibes-api
    runtime: docker
    plan: free
    region: virginia
    branch: main
    rootDir: app/backend
    dockerfilePath: ./Dockerfile
    dockerContext: .
    healthCheckPath: /api/health
    autoDeployTrigger: checksPass
    envVars:
      - key: JAVA_TOOL_OPTIONS
        value: -XX:MaxRAMPercentage=70
      - key: APP_MP_SANDBOX
        value: "false"
      - key: SERVER_FORWARD_HEADERS_STRATEGY
        value: native
      - key: JWT_SECRET
        generateValue: true
      - key: DB_URL
        sync: false
      - key: DB_USER
        sync: false
      - key: DB_PASSWORD
        sync: false
      - key: MP_ACCESS_TOKEN
        sync: false
      - key: MP_WEBHOOK_SECRET
        sync: false
      - key: GOOGLE_CLIENT_ID
        sync: false
      - key: CORS_ORIGIN
        sync: false
      - key: FRONTEND_URL
        sync: false
      - key: ADMIN_EMAIL
        sync: false
      - key: ADMIN_PASSWORD
        sync: false
      - key: ADMIN_NAME
        sync: false
```

Antes de dar el paso por hecho, contrastar los nombres de campo con https://render.com/docs/blueprint-spec.

- [ ] **Step 2: Subir la versión a `3.0.1`**

En `pom.xml`, `<version>3.0.1</version>`. En `OpenApiConfig.java`:

```java
            .info(new Info().title("Coffee Vibes API").version("3.0.1"))
```

- [ ] **Step 3: Verificar**

```bash
cd app/backend && ./mvnw -B verify
grep -rn "3\.0\.1" app/backend/pom.xml app/backend/src/main/java
```

Esperado: `BUILD SUCCESS` y dos coincidencias.

- [ ] **Step 4: Commit**

```bash
git add render.yaml app/backend/pom.xml app/backend/src/main/java/com/alfredontdev/coffeevibes/shared/config/OpenApiConfig.java
git commit -m "chore(deploy): add render blueprint and bump backend to 3.0.1"
```

---

### Task 5: Guía de despliegue y documentación

**Files:**
- Create: `docs/despliegue.md`
- Modify: `README.md`, `CLAUDE.md`, `docs/pendientes.md`

- [ ] **Step 1: Crear `docs/despliegue.md`**

```markdown
# Desplegar Coffee Vibes (Neon, Render y Vercel)

Todo en planes gratuitos. Los secretos se escriben en los paneles, nunca en el repositorio.

## 1. Neon

1. Crear un proyecto nuevo en la región AWS US East (N. Virginia), con la base vacía.
2. Copiar la cadena de **conexión directa** (host sin `-pooler`) y separarla:
   - `DB_URL=jdbc:postgresql://<host>/<base>?sslmode=require`
   - `DB_USER`, `DB_PASSWORD`

## 2. Mercado Pago (modo prueba)

Seguir [Desarrollo local, Mercado Pago](desarrollo-local.md#mercado-pago): vendedor y comprador de prueba. `MP_ACCESS_TOKEN` es el token del **vendedor de prueba**.

## 3. Render

1. New > Blueprint, elegir este repositorio. Render lee `render.yaml`.
2. Completar las variables que pide:

| Variable | Valor |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Los de Neon |
| `MP_ACCESS_TOKEN` | Token del vendedor de prueba |
| `MP_WEBHOOK_SECRET` | Vacío por ahora; se completa en el paso 5 |
| `GOOGLE_CLIENT_ID` | El ID de cliente de OAuth |
| `CORS_ORIGIN`, `FRONTEND_URL` | La URL de Vercel; provisional hasta el paso 4 |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `ADMIN_NAME` | El primer administrador, con una contraseña nueva |

3. Comprobar `https://<servicio>.onrender.com/api/health` y `/api/api-docs`.

## 4. Vercel

1. Add New > Project, este repositorio, **Root Directory** `app/frontend`, Node.js 22.
2. Variables:
   - `NEXT_PUBLIC_API_URL=https://<servicio>.onrender.com/api`
   - `NEXT_PUBLIC_GOOGLE_CLIENT_ID=<id de cliente>`
   - `NEXT_PUBLIC_SITE_URL=https://<proyecto>.vercel.app`
3. Desplegar, y poner esa URL (sin barra final) en `CORS_ORIGIN` y `FRONTEND_URL` de Render.

Las variables `NEXT_PUBLIC_*` quedan fijadas al construir: si cambian, hay que volver a desplegar.

## 5. Webhook y Google

1. En la aplicación del vendedor de prueba, "Webhooks", modo productivo, evento "Pagos", URL `https://<servicio>.onrender.com/api/payments/webhook`. Copiar la clave secreta a `MP_WEBHOOK_SECRET` en Render.
2. En Google Cloud Console, añadir la URL de Vercel a "Orígenes autorizados de JavaScript".

## 6. Proteger `main`

GitHub > Settings > Branches: exigir pull request y los checks `backend`, `frontend` y `docker`. Vercel no espera al CI, así que esta regla es la que impide publicar un cambio roto.

## Después del primer arranque

Entrar con el administrador y quitar `ADMIN_EMAIL` y `ADMIN_PASSWORD` en Render.

## Límites del plan gratuito

El backend se duerme tras 15 minutos sin tráfico y tarda cerca de un minuto o más en despertar. Mientras duerme no corre la tarea que vence pedidos.
```

- [ ] **Step 2: Actualizar `README.md`**

En la tabla "Documentación", añadir:

```markdown
| [Despliegue](docs/despliegue.md) | Neon, Render y Vercel, y el CI de GitHub Actions |
```

Debajo de las insignias del principio, añadir la del CI:

```markdown
[![CI](https://github.com/AlfredoNavarroDev/coffee-vibes-spring-boot/actions/workflows/ci.yml/badge.svg)](https://github.com/AlfredoNavarroDev/coffee-vibes-spring-boot/actions/workflows/ci.yml)
```

En el árbol de "Arquitectura" no hay cambios. En "Estado", sustituir el primer párrafo por:

```markdown
Migración completada. Backend `3.0.1`, frontend `1.1.0`, con CI en GitHub Actions y despliegue preparado para Render, Vercel y Neon ([guía](docs/despliegue.md)).
```

- [ ] **Step 3: Actualizar `CLAUDE.md`**

Sustituir `Fuera de alcance por ahora: despliegue a producción.` por:

```markdown
Despliegue: demo en Render (backend, `render.yaml`), Vercel (frontend) y Neon; CI en `.github/workflows/ci.yml`. Guía en `docs/despliegue.md`.
```

- [ ] **Step 4: Revisar `docs/pendientes.md`**

- Actualizar "Última revisión".
- Mover a "Resueltos" el ítem del login con cuentas de prueba, con el hash del commit de la Task 1.
- En "Decisiones", añadir: `Swagger UI queda público en la demo (2026-12-30).` y retirar ese ítem de "Abiertos".
- Dejar abiertos el límite de peticiones tras el proxy, `sslmode=require` contra Neon y la hora del servidor: se comprueban en la Task 6.
- Añadir en "Para el cut-over a producción": `El CI no verifica render.yaml y Vercel despliega sin esperar a los checks; depende de la protección de main. Tratar si se publica algo roto.`

- [ ] **Step 5: Commit**

```bash
git add docs/despliegue.md README.md CLAUDE.md docs/pendientes.md
git commit -m "docs(deploy): add deployment guide"
```

---

### Task 6: Publicar y verificar (con el usuario)

No se delega a subagentes: necesita las cuentas del usuario y su permiso para cada publicación.

- [ ] **Step 1:** Con permiso del usuario, push de `feat/deploy-cicd` y abrir el PR. Esperado: `backend`, `frontend` y `docker` en verde.
- [ ] **Step 2:** El usuario mergea el PR y sigue `docs/despliegue.md`, pasos 1 a 6.
- [ ] **Step 3:** Verificar:
  1. `GET /api/health` responde y Swagger carga.
  2. El arranque cabe en 512 MB (logs de Render sin reinicios por memoria). Anotar cuánto tarda en despertar.
  3. En una ventana privada: registro, pedido, pago con el comprador de prueba y pedido en `PAID`. Si un visitante necesita ese comprador para pagar, preguntar al usuario si se publica en el README.
  4. El webhook llega y responde 200.
  5. Límite de peticiones: tras agotar el de login desde una red, desde otra (datos móviles) no debe responder 429. Si responde 429, `native` no basta: parar y corregir antes de publicar el enlace.
  6. Login con Google desde Vercel.
  7. El administrador entra; después se quitan `ADMIN_EMAIL` y `ADMIN_PASSWORD`.
  8. La hora de los logs coincide con la real (margen de 5 minutos de los cobros).
- [ ] **Step 4:** En una rama nueva, añadir al README los enlaces de la demo y de Swagger, cómo registrarse y pagar en modo prueba, y cerrar en `docs/pendientes.md` lo comprobado. PR solo si el usuario lo pide.
