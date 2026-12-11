# ArcGIS chat map MCP tool

Display points and polygons as an interactive map inside an MCP conversation.
The `render_chat_map` tool supports popups, a legend, a layer list, basemaps,
field-based styling, and an **Expand map / Collapse map** button inside the chat.
It displays supplied data; it does not geocode,
query layers, or perform spatial analysis.

This is a custom tool for **ArcGIS Enterprise**, not a standalone MCP server.
It uses the API and packaging workflow from
[Esri's ArcGIS Enterprise MCP resources](https://github.com/Esri/arcgis-enterprise-mcp-resources).
Start with that repository's
[Getting started guide](https://github.com/Esri/arcgis-enterprise-mcp-resources#getting-started)
for the SDK and other samples. You do not need to generate an archetype project
to build this existing tool.

> **Client compatibility:** Interactive maps require a client that renders
> `ui://` embedded `text/html` resources and permits the ArcGIS JavaScript SDK.
> MCP connectivity alone does not guarantee inline maps. A text summary is
> also returned. Verify rendering and restored conversations in your client.

## Prerequisites

- **ArcGIS Enterprise 12.2.0**, with MCP enabled and **External AI client access**
  turned on. On Windows/Linux, install MCP Services on every hosting server
  machine; on Kubernetes, enable the MCP capability. See
  [Esri's prerequisites](https://github.com/Esri/arcgis-enterprise-mcp-resources#prerequisites).
- An ArcGIS Enterprise administrator account to register the tool.
- A compatible MCP client with browser access to the ArcGIS CDN and basemap services.

End users do not need Java, Maven, or a development environment when installing
a compiled release.

This project targets 12.2.0 only; changing a version number alone does not
establish compatibility with an older Enterprise release.

## Getting started

### 1. Download the compiled tool

Download [arcgis-chat-map-mcp-1.0.0.mcp](./arcgis-chat-map-mcp-1.0.0.mcp?raw=true)
directly from this repository. If GitHub opens the file page, select
**Download raw file**. The compiled package is also included at the repository
root when you clone it, and is available in the
[latest release](https://github.com/ralouta/arcgis-chat-map-mcp/releases/latest)
under **Assets**. Do not upload the source ZIP for installation.

The same package works across organizations: it discovers the deployment's
portal at runtime. No organization URL, API key, or custom build is required.
Developers can also [build the tool from source](#build-from-source).

### 2. Deploy to ArcGIS Enterprise

As an administrator, open the **ArcGIS Server Administrator Directory**:

1. Go to **Home > uploads > upload** and upload the generated `.mcp` file.
2. Copy the uploaded **Item ID**.
3. Go to **Home > system > mcp > register**, enter that ID, and register it.
4. Check the server logs for errors, then refresh your MCP client's tool list
   and confirm that `render_chat_map` appears.

Connect the client to your Enterprise MCP catalog, for example
`https://gis.example.com/server/mcp/default`, and sign in through the client.
Do not put credentials in this repository. Registration changes your shared
server; follow Esri's
[deployment and verification guide](https://github.com/Esri/arcgis-enterprise-mcp-resources/blob/main/docs/deploy-mcp-tools.md)
for sign-in, updating an existing tool, custom catalogs, and troubleshooting.

### 3. Try a map

Call `render_chat_map` with this input (or ask your client to make the call):

```json
{
  "title": "Example location",
  "features": [
    {
      "type": "Feature",
      "geometry": { "type": "Point", "coordinates": [9.18, 48.78] },
      "properties": { "label": "Example", "description": "Illustrative location" }
    }
  ]
}
```

Expect a text summary and, in a compatible client, an interactive point map
with a basemap. Coordinates are WGS84 **longitude, latitude**.
Select **Expand map** for a taller map inside the chat; select **Collapse map**
or press **Escape** while focused inside the map frame to return to its original
size. The map and its current view are preserved. The client must honor the
embedded resource's resize messages; expansion cannot override a host's size limit.
See the [tool reference](docs/tool-reference.md) for polygon inputs, limits,
classification, popups, and `query_data` result layers.

## Basemap behavior

New maps automatically try the deployment organization's default basemap.
If the portal or its basemap cannot be accessed from the browser, the map uses
the public Esri basemap instead and explains the fallback on screen.
If neither can load, it reports an error and shows the feature list rather than
presenting a blank map as a successful result.

**MCP sign-in is not browser sign-in.** The portal is discovered through the
server SDK, but MCP credentials are never copied into saved HTML. Private
portals and protected basemap services may therefore trigger the public fallback.
This tool does not provide authenticated browser access to those services.

Basemaps are mandatory and selected automatically; there is no basemap toggle.
If basemap network requests or public fallback are not permitted, do not render
an interactive map.
Previously saved HTML retains its original behavior; render a new map to use
the updated behavior.

## Privacy and network access

- Supplied geometry and selected attributes are embedded in the returned HTML
  and may be saved or shared with the conversation. Never include secrets.
- The map does not forward the caller's ArcGIS token to the browser.
- The browser loads **ArcGIS Maps SDK for JavaScript 5.2** from
  `https://js.arcgis.com/5.2/`.
- Organization basemaps and the public Esri fallback contact their
  providers and may disclose the viewed area. Authenticated basemaps are not
  supported. Public SDK and basemap URLs are intentional shared dependencies,
  not organization-specific configuration.

See [privacy details](docs/tool-reference.md#privacy-and-network-access).

## Build from source

Developers need **JDK 21** (`JAVA_HOME` pointing to the JDK), **Apache Maven** on
`PATH`, and optionally **Node.js 22 or later** for the JavaScript tests.

1. Clone or download
   [Esri's SDK resources](https://github.com/Esri/arcgis-enterprise-mcp-resources#getting-started)
   into a separate directory.
2. In that directory, install version `12.2.0`:
   - macOS/Linux: `chmod +x install-maven-artifacts.sh`, then `./install-maven-artifacts.sh 12.2.0`.
   - Windows PowerShell: `.\install-maven-artifacts.bat 12.2.0`.
3. Clone or download this tool's source. In the folder containing
   [pom.xml](pom.xml), run:

```bash
mvn clean package
```

This runs the Java tests and produces
`target/arcgis-chat-map-mcp-1.0.0.mcp`.
When preparing a release, replace the compiled package at the repository root
with that file and attach the same file as a GitHub Release asset for end users.
If the version changes, update the package filename, download link, and
`.gitignore` exception together. SDK artifacts are installed locally, not
bundled in this repository.

To run tests separately:

```bash
mvn test
node --test src/test/js/*.test.cjs
```

## Troubleshooting

| Problem | What to check |
| --- | --- |
| Maven cannot resolve `mcp-api:12.2.0` | Run the Esri installer for `12.2.0` using the same Maven repository as this build. |
| Java release 21 is not supported | Check `java -version`, `mvn -version`, and `JAVA_HOME`; Maven must use JDK 21. |
| Tool does not appear | Check MCP settings, registration logs, the selected catalog, and refresh the client's tool list. |
| Text appears but no map | Check client support for embedded HTML and browser access to the ArcGIS CDN. |
| Public fallback is used instead of the organization basemap | Check anonymous portal/basemap access, HTTPS certificate trust, and browser network restrictions. MCP sign-in does not authenticate the browser map. |
| Expand does not enlarge the chat frame | Check whether the MCP client honors embedded-resource resize messages or enforces a maximum height. |

Build outputs, except for the compiled release package at the repository root,
are excluded by [.gitignore](.gitignore), along with local environment files and
common key files. Do not commit SDK binaries or organization-specific builds.
Before sharing a new release package, build with `mvn clean package`.
