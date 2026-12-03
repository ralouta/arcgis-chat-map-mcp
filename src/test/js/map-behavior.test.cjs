const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const html = fs.readFileSync(path.join(__dirname, "../../main/resources/map.html"), "utf8");
const start = html.indexOf("    const loadBasemap = ");
const end = html.indexOf("    try {\n      await customElements", start);
assert.ok(start >= 0 && end > start, "Basemap selection functions are available");

const harness = (options = {}) => {
  const calls = [];
  const errors = [];
  const timers = new Set();
  const { resolveBasemap } = vm.runInNewContext(
    `${html.slice(start, end)}; ({ resolveBasemap })`,
    {
      console: { error: (...args) => errors.push(args) },
      setTimeout: (callback, delay) => {
        const timer = setTimeout(callback, options.timeoutMs ?? delay);
        timers.add(timer);
        return timer;
      },
      clearTimeout: timer => { clearTimeout(timer); timers.delete(timer); }
    }
  );
  const layer = { load: async () => {
    if (options.layerError) throw new Error("Protected layer");
  } };
  const candidate = {
    load: async () => {},
    baseLayers: options.empty ? [] : [layer],
    referenceLayers: []
  };
  const dependencies = {
    Portal: class {
      constructor(config) {
        calls.push(["portal", config]);
        this.useVectorBasemaps = options.vector;
        this.defaultBasemap = options.vector ? null : candidate;
        this.defaultVectorBasemap = options.vector ? candidate : null;
      }
      async load() {
        if (options.portalError) throw new Error("Private portal");
        if (options.hang) await new Promise(() => {});
      }
    },
    TileLayer: class {
      constructor(config) { calls.push(["public", config]); }
      async load() { if (options.publicError) throw new Error("Public basemap unavailable"); }
    },
    Basemap: class {
      constructor(config) { Object.assign(this, config); }
    }
  };
  return {
    resolve: data => resolveBasemap(data, dependencies),
    calls, errors, timers, candidate
  };
};

const organization = { basemapMode: "organization", portalUrl: "https://portal.example/portal" };

test("organization basemaps take priority without requesting a public fallback", async () => {
  for (const vector of [false, true]) {
    const h = harness({ vector });
    const result = await h.resolve(organization);
    assert.equal(result.basemap, h.candidate);
    assert.ok(result.portal);
    assert.deepEqual(h.calls.map(([kind]) => kind), ["portal"]);
    assert.equal(h.calls[0][1].url, organization.portalUrl);
    assert.equal(h.calls[0][1].authMode, "anonymous");
    assert.equal(h.errors.length, 0);
    assert.equal(h.timers.size, 0);
  }
});

test("unavailable organization basemaps fall back with a visible notice", async () => {
  for (const options of [{ portalError: true }, { layerError: true }, { empty: true },
    { hang: true, timeoutMs: 1 }]) {
    const h = harness(options);
    const result = await h.resolve(organization);
    assert.ok(result.basemap);
    assert.equal(result.portal, null);
    assert.match(result.message, /Using the public Esri basemap instead/);
    assert.deepEqual(h.calls.map(([kind]) => kind), ["portal", "public"]);
    assert.equal(h.errors.length, 1);
    assert.equal(h.timers.size, 0);
  }
  const h = harness();
  assert.ok((await h.resolve({ basemapMode: "organization" })).basemap);
  assert.deepEqual(h.calls.map(([kind]) => kind), ["public"]);
});

test("public basemap failure is surfaced rather than returning an empty basemap", async () => {
  const h = harness({ portalError: true, publicError: true });
  await assert.rejects(h.resolve(organization), /Public basemap unavailable/);
  assert.equal(h.timers.size, 0);
});

test("explicit public selection bypasses the portal; explicit opt-out makes no requests", async () => {
  const h = harness();
  assert.ok((await h.resolve({ useWorldBasemap: true })).basemap);
  assert.deepEqual(h.calls.map(([kind]) => kind), ["public"]);
  const disabled = harness();
  assert.equal((await disabled.resolve({ useWorldBasemap: false })).basemap, null);
  assert.deepEqual(disabled.calls, []);
});

test("expand, collapse and Escape update accessibility state and notify the chat host", () => {
  const attributes = new Map([["aria-expanded", "false"]]);
  const handlers = {};
  let expanded = false;
  let focused = false;
  let reports = 0;
  const map = { classList: { toggle: (_, value) => { expanded = value; } } };
  const button = {
    setAttribute: (name, value) => attributes.set(name, value),
    getAttribute: name => attributes.get(name),
    addEventListener: (name, callback) => { handlers[name] = callback; },
    focus: () => { focused = true; }
  };
  const document = {
    querySelector: () => map,
    getElementById: () => button,
    addEventListener: (name, callback) => { handlers[name] = callback; }
  };
  const start = html.indexOf('    const map = document.querySelector("arcgis-map");');
  const end = html.indexOf("    const data = ", start);
  assert.ok(start >= 0 && end > start);
  vm.runInNewContext(html.slice(start, end), { document, reportSize: () => reports++ });
  handlers.click();
  assert.equal(expanded, true);
  assert.equal(attributes.get("aria-expanded"), "true");
  assert.equal(button.textContent, "Collapse map");
  handlers.click();
  assert.equal(expanded, false);
  assert.equal(button.textContent, "Expand map");
  handlers.click();
  handlers.keydown({ key: "Escape" });
  assert.equal(expanded, false);
  assert.equal(attributes.get("aria-expanded"), "false");
  assert.equal(button.textContent, "Expand map");
  assert.equal(focused, true);
  assert.equal(reports, 4);
});
