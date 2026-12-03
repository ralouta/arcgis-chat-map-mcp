const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const html = fs.readFileSync(path.join(__dirname, "../../main/resources/map.html"), "utf8");
const start = html.indexOf("    const palette = ");
const end = html.indexOf("    const loadBasemap = ", start);
assert.ok(start >= 0 && end > start, "Map styling functions are available");
const { rendererFor } = vm.runInNewContext(
  `${html.slice(start, end)}; ({ rendererFor })`,
);
const graphics = (values) => values.map(value => ({ attributes: { value } }));

test("categorical symbols distinguish common values and group other or missing values", () => {
  const renderer = rendererFor(graphics(["a", "b", "c", "d", "e", "f", null]),
    { type: "categorical", field: "value" }, true, 0);
  assert.equal(renderer.type, "unique-value");
  assert.equal(renderer.uniqueValueInfos.length, 5);
  assert.equal(renderer.defaultLabel, "Other or missing");
  assert.notEqual(renderer.uniqueValueInfos[0].symbol.style, renderer.uniqueValueInfos[1].symbol.style);
});

test("numeric ranges classify endpoints, boundary values and missing data", () => {
  const source = graphics([-10, -6, 0, 10, null]);
  const renderer = rendererFor(source, { type: "numeric", field: "value" }, true, 0);
  assert.equal(renderer.field, "mapClass");
  assert.equal(source[0].attributes.mapClass, "0");
  assert.equal(source[1].attributes.mapClass, "0");
  assert.equal(source[3].attributes.mapClass, "4");
  assert.equal(source[4].attributes.mapClass, undefined);
  assert.equal(renderer.uniqueValueInfos[0].label, "[-10, -6]");
  assert.equal(renderer.defaultLabel, "Missing");
});

test("equal and empty numeric values remain meaningful", () => {
  const same = graphics([5, 5, null]);
  const renderer = rendererFor(same, { type: "numeric", field: "value" }, false, 1);
  assert.equal(renderer.uniqueValueInfos.length, 1);
  assert.equal(renderer.uniqueValueInfos[0].label, "5");
  assert.equal(same[0].attributes.mapClass, "0");
  assert.equal(same[2].attributes.mapClass, undefined);
  assert.equal(rendererFor(graphics([null]), { type: "numeric", field: "value" }, true, 0).label, "No value");
});
