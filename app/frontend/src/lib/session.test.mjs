import { test } from "node:test";
import assert from "node:assert/strict";
import { isSessionInvalid } from "./session.ts";

test("un token rechazado o de una cuenta que ya no existe invalida la sesión", () => {
  assert.equal(isSessionInvalid({ status: 401 }), true);
  assert.equal(isSessionInvalid({ status: 404 }), true);
});

test("un fallo del servidor, un límite de peticiones o un corte de red conserva la sesión", () => {
  for (const error of [{ status: 500 }, { status: 502 }, { status: 429 }, {}, null, new Error("Network Error")]) {
    assert.equal(isSessionInvalid(error), false);
  }
});
