# Tool reference

For installation and deployment, see [Getting started](../README.md#getting-started).

`render_chat_map` returns an inline HTML map for MCP clients that support `ui://`
embedded HTML resources. It is not tied to LibreChat; compatibility with other
clients depends on their UI-resource support.

The map discovers the deployment's portal and tries its default basemap, with
a public Esri fallback if it is unavailable. It includes native ArcGIS zoom, scale bar,
layer list, legend, and basemap gallery controls. The gallery uses the configured
organization's portal when its basemap loads; the public fallback and explicit
public-basemap option use the public gallery.
Locations and areas appear as separate layers with popups. A text summary and
feature list provide alternatives when the interactive map is unavailable; the
feature list is hidden while the map works.
The **Expand map** button increases the map height from 360 to 720 pixels.
**Collapse map** or **Escape** restores the original height without recreating
the map. The chat client must support resource resizing; this is not browser fullscreen.

## Input

```json
{
  "title": "Example locations",
  "features": [
    {
      "type": "Feature",
      "geometry": { "type": "Point", "coordinates": [9.18, 48.78] },
      "properties": { "label": "Example", "description": "Illustrative location" }
    }
  ]
}
```

Coordinates must be WGS84 longitude, latitude pairs. Point and Polygon geometries
are supported, with closed polygon rings, up to 500 features and 50,000
coordinate positions. By default only `label` and `description` are retained.
Optional `style` and `popupFields` can be placed at the top level to select
properties of these features:

```json
"style": { "type": "categorical", "field": "status" },
"popupFields": ["status", "name"]
```

`style.type` can be `categorical` or `numeric`; `field` is the exact name in the
input properties. Categorical maps show the five most frequent values, with
other and missing values grouped in the legend. Numeric maps use up to five
equal intervals, with a separate symbol for missing values. If all numeric
values are identical, they share one class. For either type, an entirely
missing classification field or a non-numeric value in a numeric field is an
error. An empty set of values is shown as "No value". Only selected scalar
fields are retained; the classification field also appears in the popup.
At most five popup fields can be requested. Text values are limited to 1,000
characters. Field names and values are displayed as text, not HTML.

Unclassified layers use distinct symbols based on layer order. Symbols,
classifications and legend entries are illustrative, not the source layer's
original symbology. No arbitrary Arcade expressions are executed.
For relevant context, `resultLayers` accepts complete `query_data` results that already
contain point or polygon geometry. Request `returnGeometry: true` and
`outSR: 4326`, then supply the result directly:

```json
"resultLayers": [
  {
    "title": "Areas",
    "style": { "type": "numeric", "field": "score" },
    "popupFields": ["name"],
    "result": {
      "spatialReference": { "wkid": 4326 },
      "totalMatchingRecords": 1,
      "resultRecords": [
        { "attributes": { "score": 5, "name": "Example area" },
          "geometry": { "rings": [[[9, 48], [10, 48], [10, 49], [9, 48]]] } }
      ]
    }
  }
]
```

Result layer geometry does not require another portal query or an ArcGIS token. They accept at
most three layers, 500 records per layer, and 200,000 total coordinate positions.
Truncated, incomplete, unprojected, or unsupported results are rejected. Only
geometry and the layer title are retained by default. Per-result-layer `style`
and `popupFields` select attributes from each record's `attributes` object;
request those fields in `query_data`. Selected attributes are embedded in the
saved map. Passing a large
result through the language model may truncate it. Client-specific result
references work only if the client resolves them to the complete JSON result
before calling this tool; the tool itself does not resolve references.

The map tool does not query portal feature layers. Query each needed layer with
`query_data` first and pass its complete result.
Legacy `contextLayers` requests fail with instructions to retry using
`resultLayers`; they are not silently dropped. Snapshot styling is illustrative,
not the source layer's original symbology. Snapshots do not refresh on pan or
restore and must not be used for measurements or spatial analysis. This tool
does not geocode or calculate risk.

## Privacy and network access

Data passed to the tool is sent to the ArcGIS MCP server. Selected attributes
and geometry are embedded in the returned HTML. The text summary includes
feature labels and descriptions. Snapshot data is embedded in the saved HTML and
may therefore be accessible to anyone who can access or share the conversation,
even after ArcGIS permissions change. The map tool does not send the caller's
ArcGIS token to the browser or embed it in saved HTML.
Do not include credentials. The map loads the ArcGIS
Maps SDK for JavaScript from Esri's public CDN, including when the basemap is
disabled. New maps discover the portal URL from the server SDK and request the
organization's default basemap automatically; no build-time URL is required.
The portal URL is embedded in the returned HTML, not credentials or the user's
profile. The map uses anonymous browser access, not the MCP OAuth token.
If the portal or basemap requires browser authentication, is unreachable, or
disallows browser access, it tries the public Esri basemap and displays a fallback
notice. A missing runtime portal URL also selects the public fallback. If both
fail, it reports an error and shows the feature list, not a blank successful map.
Set `useWorldBasemap` to false to explicitly disable all basemap requests when
public fallback is not permitted, or true to use the public Esri basemap and
gallery directly. Existing saved maps retain their original behavior.
Basemap providers receive requests that may reveal the viewed area. A browser
needs network access to the CDN and the relevant portal and basemap services.

The gallery and basemaps must be anonymously accessible from the browser; the
map never forwards the MCP token to them. Selecting a basemap may contact its
provider and reveal the viewed area. Do not disable TLS verification or place
credentials in the map.

