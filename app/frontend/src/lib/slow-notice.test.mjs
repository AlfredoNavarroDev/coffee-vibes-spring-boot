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
