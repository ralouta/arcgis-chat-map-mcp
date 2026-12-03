/*
 * Copyright 2026 Esri
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.example.arcgis;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import com.esri.arcgis.mcp.catalog.mcp.api.ISerializableToJsonObject;
import com.esri.arcgis.mcp.catalog.mcp.api.servlet.IServletContext;
import com.esri.arcgis.mcp.catalog.mcp.api.tools.IMCPTool;
import com.esri.arcgis.mcp.catalog.mcp.api.tools.IMCPToolCallContext;
import com.esri.arcgis.mcp.catalog.mcp.api.tools.content.JsonRpcCallToolResultResourceContent;
import com.esri.arcgis.mcp.catalog.mcp.api.tools.content.JsonRpcCallToolResultTextContent;
import com.esri.arcgis.mcp.catalog.mcp.api.tools.result.MCPToolCallResult;

public class ChatMapTool implements IMCPTool {
    private static final int MAX_FEATURES = 500;
    private static final int MAX_POSITIONS = 50000;
    private static final int MAX_RESULT_POSITIONS = 200000;
    @Override
    public String getName() {
        return "render_chat_map";
    }

    @Override
    public String getTitle() {
        return "Render Chat Map";
    }

    @Override
    public String getSummary() {
        return "Displays point and polygon GeoJSON features on an interactive map.";
    }

    @Override
    public String getDescription() {
        return "Display an interactive ArcGIS map of provided GeoJSON Point and Polygon features "
            + "in WGS84 longitude, latitude order. Use it after retrieving or geocoding the data; "
            + "it does not geocode or perform spatial analysis. Include a short properties.label "
            + "and properties.description for each feature. Optionally select fields for popups and "
            + "categorical or numeric classification using style and popupFields. "
            + "For relevant layers, query them first with query_data using outSR 4326 and returnGeometry true, "
            + "then supply each complete result or its current-request result reference in resultLayers. "
            + "Do not use contextLayers; the map draws returned geometries without another feature query. "
            + "Select classification and popup fields on each result layer, and request those fields in query_data. "
            + "These static snapshots are saved in the chat and are not suitable for spatial analysis. "
            + "The map discovers the deployment's portal and tries its default basemap automatically, "
            + "falling back to the public Esri basemap if it cannot load. Basemap providers receive map extent requests. "
            + "Set useWorldBasemap to false only when the user explicitly requests no basemap or no public fallback, "
            + "or to true to use the public Esri basemap directly. "
            + "Do not include secrets or tokens. The supplied data is sent to this MCP server. "
            + "Clients without compatible embedded UI receive a text summary.";
    }

    @Override
    public JSONObject getInputSchema() {
        JSONObject geometry = new JSONObject()
            .put("type", "object")
            .put("properties", new JSONObject()
                .put("type", new JSONObject().put("type", "string")
                    .put("enum", new JSONArray().put("Point").put("Polygon")))
                .put("coordinates", new JSONObject().put("type", "array")))
            .put("required", new JSONArray().put("type").put("coordinates"));
        JSONObject feature = new JSONObject()
            .put("type", "object")
            .put("properties", new JSONObject()
                .put("type", new JSONObject().put("const", "Feature"))
                .put("geometry", geometry)
                .put("properties", new JSONObject().put("type", "object")))
            .put("required", new JSONArray().put("type").put("geometry").put("properties"));
        return new JSONObject()
            .put("type", "object")
            .put("properties", new JSONObject()
                .put("title", new JSONObject().put("type", "string").put("maxLength", 200))
                .put("features", new JSONObject().put("type", "array")
                    .put("minItems", 1).put("maxItems", MAX_FEATURES).put("items", feature))
                .put("style", styleSchema())
                .put("popupFields", popupFieldsSchema())
                .put("resultLayers", new JSONObject().put("type", "array").put("maxItems", 3)
                    .put("description", "Complete query_data results or current-request result references with WGS84 point or polygon geometry; query each needed layer first.")
                    .put("items", new JSONObject().put("type", "object")
                        .put("properties", new JSONObject()
                            .put("title", new JSONObject().put("type", "string").put("maxLength", 200))
                            .put("style", styleSchema())
                            .put("popupFields", popupFieldsSchema())
                            .put("result", new JSONObject().put("type", "object")
                                .put("description", "The complete query_data result, with outSR 4326 and returnGeometry true.")))
                        .put("required", new JSONArray().put("title").put("result"))))
                .put("useWorldBasemap", new JSONObject().put("type", "boolean")
                    .put("description", "Omit to try the organization default with public Esri fallback; false explicitly disables basemaps; true uses the public Esri basemap directly.")))
            .put("required", new JSONArray().put("title").put("features"));
    }

    private static JSONObject styleSchema() {
        return new JSONObject().put("type", "object")
            .put("description", "Optional automatic classification of a supplied field.")
            .put("properties", new JSONObject()
                .put("type", new JSONObject().put("type", "string")
                    .put("enum", new JSONArray().put("categorical").put("numeric"))
                    .put("description", "Categorical values or equal-interval numeric ranges."))
                .put("field", new JSONObject().put("type", "string").put("maxLength", 128)
                    .put("description", "Exact source attribute name.")))
            .put("required", new JSONArray().put("type").put("field"));
    }

    private static JSONObject popupFieldsSchema() {
        return new JSONObject().put("type", "array").put("maxItems", 5)
            .put("description", "Source fields to display and retain in the saved map.")
            .put("items", new JSONObject().put("type", "string").put("maxLength", 128));
    }

    @Override
    public JSONObject getOutputSchema() {
        return null;
    }

    @Override
    public boolean activate(IServletContext context, IMCPToolCallContext call) {
        return true;
    }

    @Override
    public ISerializableToJsonObject execute(
        IServletContext context, IMCPToolCallContext call, JSONObject arguments
    ) {
        try {
            JSONObject data = validate(arguments);
            if (!arguments.has("useWorldBasemap")) {
                String portalUrl = context == null ? null : context.getPortalUrl();
                if (portalUrl != null && !portalUrl.isBlank()) {
                    portalUrl = portalUrl.trim();
                    java.net.URI uri;
                    try {
                        uri = java.net.URI.create(portalUrl);
                    } catch (IllegalArgumentException ex) {
                        throw new IllegalArgumentException("The deployment portal URL is invalid.");
                    }
                    if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                        || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
                        throw new IllegalArgumentException("The deployment portal URL must be an HTTPS URL without credentials or query parameters.");
                    }
                    data.put("portalUrl", portalUrl);
                }
                data.put("basemapMode", "organization");
            }
            String html = readTemplate().replace("/*MAP_DATA*/", safeJson(data));
            var resource = new JsonRpcCallToolResultResourceContent.ResourceContent(
                "ui://arcgis-chat-map/map", "text/html", html, null);
            StringBuilder summary = new StringBuilder("Interactive map: ")
                .append(data.getString("title")).append(" (")
                .append(data.getJSONArray("features").length())
                .append(" features). This tool displays supplied data and does not determine risk.");
            if (data.has("snapshotLayers")) {
                summary.append(" Context layers are static snapshots, not analysis results.");
                JSONArray snapshots = data.getJSONArray("snapshotLayers");
                for (int i = 0; i < snapshots.length(); i++) {
                    JSONObject layer = snapshots.getJSONObject(i);
                    summary.append("\n- Context layer ").append(layer.getString("title")).append(": ")
                        .append(layer.getJSONArray("geometries").length()).append(" features in snapshot.");
                }
            }
            JSONArray features = data.getJSONArray("features");
            for (int i = 0; i < features.length(); i++) {
                JSONObject properties = features.getJSONObject(i).getJSONObject("properties");
                summary.append("\n- ").append(properties.getString("label"));
                String description = properties.getString("description");
                if (!description.isEmpty()) {
                    summary.append(": ").append(description);
                }
            }
            return new MCPToolCallResult(
                List.of(
                    new JsonRpcCallToolResultTextContent(summary.toString(), null),
                    new JsonRpcCallToolResultResourceContent(resource, null) {
                        @Override
                        public JSONObject serializeToJsonObject() {
                            JSONObject content = super.serializeToJsonObject();
                            // The SDK uses resourceContent; MCP embedded resources require resource.
                            content.put("resource", content.remove("resourceContent"));
                            return content;
                        }
                    }),
                null, false, null);
        } catch (JSONException ex) {
            return new MCPToolCallResult(
                List.of(new JsonRpcCallToolResultTextContent("Unable to render map: invalid ArcGIS response.", null)),
                null, true, null);
        } catch (IllegalArgumentException ex) {
            return new MCPToolCallResult(
                List.of(new JsonRpcCallToolResultTextContent(
                    "Unable to render map: " + ex.getMessage(), null)),
                null, true, null);
        }
    }

    private static JSONObject validate(JSONObject arguments) {
        if (arguments == null || !(arguments.opt("title") instanceof String title)
            || title.isBlank() || title.length() > 200) {
            throw new IllegalArgumentException("title must be a non-empty string of at most 200 characters.");
        }
        Object basemap = arguments.opt("useWorldBasemap");
        if (basemap != null && !(basemap instanceof Boolean)) {
            throw new IllegalArgumentException("useWorldBasemap must be a boolean.");
        }
        JSONArray features = arguments.optJSONArray("features");
        if (features == null || features.length() < 1 || features.length() > MAX_FEATURES) {
            throw new IllegalArgumentException("features must contain 1 to 500 GeoJSON features.");
        }
        MapStyle style = new MapStyle(arguments);
        int positions = 0;
        JSONArray normalized = new JSONArray();
        for (int i = 0; i < features.length(); i++) {
            JSONObject feature = features.optJSONObject(i);
            if (feature == null || !"Feature".equals(feature.optString("type"))
                || feature.optJSONObject("geometry") == null || feature.optJSONObject("properties") == null) {
                throw new IllegalArgumentException("Each feature must have type Feature, geometry, and properties.");
            }
            JSONObject geometry = feature.getJSONObject("geometry");
            JSONArray coordinates = geometry.optJSONArray("coordinates");
            String type = geometry.optString("type");
            if (coordinates == null) {
                throw new IllegalArgumentException("Feature geometry must have coordinates.");
            }
            if ("Point".equals(type)) {
                validatePosition(coordinates);
                if (++positions > MAX_POSITIONS) {
                    throw new IllegalArgumentException("The map exceeds 50000 coordinate positions.");
                }
            } else if ("Polygon".equals(type)) {
                if (coordinates.isEmpty()) {
                    throw new IllegalArgumentException("Polygon must have at least one ring.");
                }
                for (int j = 0; j < coordinates.length(); j++) {
                    JSONArray ring = coordinates.optJSONArray(j);
                    if (ring == null || ring.length() < 4) {
                        throw new IllegalArgumentException("Polygon rings must have at least four positions.");
                    }
                    for (int k = 0; k < ring.length(); k++) {
                        JSONArray position = ring.optJSONArray(k);
                        validatePosition(position);
                        if (++positions > MAX_POSITIONS) {
                            throw new IllegalArgumentException("The map exceeds 50000 coordinate positions.");
                        }
                    }
                    JSONArray first = ring.getJSONArray(0);
                    JSONArray last = ring.getJSONArray(ring.length() - 1);
                    if (first.getDouble(0) != last.getDouble(0) || first.getDouble(1) != last.getDouble(1)) {
                        throw new IllegalArgumentException("Polygon rings must be closed.");
                    }
                }
            } else {
                throw new IllegalArgumentException("Only Point and Polygon geometries are supported.");
            }
            JSONObject props = feature.getJSONObject("properties");
            String label = optionalText(props, "label", "Feature " + (i + 1), 200);
            String description = optionalText(props, "description", "", 2000);
            JSONObject normalizedProperties = new JSONObject().put("label", label).put("description", description);
            JSONObject selected = style.attributes(props);
            for (String key : selected.keySet()) {
                normalizedProperties.put(key, selected.get(key));
            }
            normalized.put(new JSONObject().put("type", "Feature")
                .put("geometry", new JSONObject().put("type", type).put("coordinates", coordinates))
                .put("properties", normalizedProperties));
        }
        JSONObject data = new JSONObject().put("title", title).put("features", normalized)
            .put("useWorldBasemap", Boolean.TRUE.equals(basemap));
        style.finish(data, normalized.length());
        Object resultLayersValue = arguments.opt("resultLayers");
        if (resultLayersValue != null) {
            if (!(resultLayersValue instanceof JSONArray layers) || layers.length() > 3) {
                throw new IllegalArgumentException("resultLayers must contain at most three layers.");
            }
            data.put("snapshotLayers", normalizeResults(layers));
        }
        Object layersValue = arguments.opt("contextLayers");
        if (layersValue != null && (!(layersValue instanceof JSONArray layers) || !layers.isEmpty())) {
            throw new IllegalArgumentException("contextLayers is no longer supported. Query each needed layer with query_data using outSR 4326 and returnGeometry true, then retry with the complete results or current-request result references in resultLayers; omit contextLayers.");
        }
        return data;
    }

    private static JSONArray normalizeResults(JSONArray layers) {
        JSONArray normalized = new JSONArray();
        int positions = 0;
        for (int i = 0; i < layers.length(); i++) {
            JSONObject layer = layers.optJSONObject(i);
            if (layer == null || !(layer.opt("title") instanceof String title)
                || title.isBlank() || title.length() > 200 || layer.optJSONObject("result") == null) {
                throw new IllegalArgumentException("Each result layer needs a title and query result.");
            }
            JSONObject result = layer.getJSONObject("result");
            JSONObject spatialReference = result.optJSONObject("spatialReference");
            if (spatialReference == null || (spatialReference.optInt("wkid") != 4326
                && spatialReference.optInt("latestWkid") != 4326)) {
                throw new IllegalArgumentException("Result layers must use WGS84 (outSR 4326).");
            }
            JSONArray records = result.optJSONArray("resultRecords");
            if (records == null || records.length() > MAX_FEATURES || result.optBoolean("exceededTransferLimit")
                || result.optInt("totalMatchingRecords", records.length()) > records.length()) {
                throw new IllegalArgumentException("Result layer is incomplete or exceeds the feature limit.");
            }
            JSONArray geometries = new JSONArray();
            JSONArray attributes = new JSONArray();
            MapStyle style = new MapStyle(layer);
            String geometryType = null;
            for (int j = 0; j < records.length(); j++) {
                JSONObject record = records.optJSONObject(j);
                JSONObject geometry = record == null ? null : record.optJSONObject("geometry");
                if (geometry == null) {
                    throw new IllegalArgumentException("Result layer records must include geometry.");
                }
                String type;
                if (geometry.optJSONArray("rings") != null) {
                    type = "esriGeometryPolygon";
                    JSONArray rings = geometry.getJSONArray("rings");
                    if (rings.isEmpty()) {
                        throw new IllegalArgumentException("Result polygons must have at least one ring.");
                    }
                    for (int r = 0; r < rings.length(); r++) {
                        JSONArray ring = rings.optJSONArray(r);
                        if (ring == null || ring.length() < 4) {
                            throw new IllegalArgumentException("Result polygon rings must have at least four positions.");
                        }
                        for (int p = 0; p < ring.length(); p++) {
                            validatePosition(ring.optJSONArray(p));
                            if (++positions > MAX_RESULT_POSITIONS) {
                                throw new IllegalArgumentException("Result layers exceed 200000 coordinate positions.");
                            }
                        }
                        JSONArray first = ring.getJSONArray(0);
                        JSONArray last = ring.getJSONArray(ring.length() - 1);
                        if (first.getDouble(0) != last.getDouble(0) || first.getDouble(1) != last.getDouble(1)) {
                            throw new IllegalArgumentException("Result polygon rings must be closed.");
                        }
                    }
                    geometries.put(new JSONObject().put("rings", rings));
                } else {
                    type = "esriGeometryPoint";
                    JSONArray point = new JSONArray().put(geometry.opt("x")).put(geometry.opt("y"));
                    validatePosition(point);
                    if (++positions > MAX_RESULT_POSITIONS) {
                        throw new IllegalArgumentException("Result layers exceed 200000 coordinate positions.");
                    }
                    geometries.put(new JSONObject().put("x", point.getDouble(0)).put("y", point.getDouble(1)));
                }
                if (geometryType != null && !geometryType.equals(type)) {
                    throw new IllegalArgumentException("Each result layer must contain one geometry type.");
                }
                geometryType = type;
                attributes.put(style.attributes(record.optJSONObject("attributes")));
            }
            JSONObject snapshot = new JSONObject().put("title", title)
                .put("geometryType", geometryType == null ? "esriGeometryPolygon" : geometryType)
                .put("geometries", geometries);
            style.finish(snapshot, records.length());
            if (snapshot.has("selectedFields")) {
                snapshot.put("attributes", attributes);
            }
            normalized.put(snapshot);
        }
        return normalized;
    }

    private static String optionalText(JSONObject properties, String key, String fallback, int limit) {
        Object value = properties.opt(key);
        if (value == null || value == JSONObject.NULL) {
            return fallback;
        }
        if (!(value instanceof String text) || text.length() > limit) {
            throw new IllegalArgumentException("properties." + key + " must be a string of at most " + limit + " characters.");
        }
        return text;
    }

    private static void validatePosition(JSONArray position) {
        if (position == null || position.length() != 2
            || !(position.opt(0) instanceof Number lon) || !(position.opt(1) instanceof Number lat)
            || !Double.isFinite(lon.doubleValue()) || !Double.isFinite(lat.doubleValue())
            || lon.doubleValue() < -180 || lon.doubleValue() > 180
            || lat.doubleValue() < -90 || lat.doubleValue() > 90) {
            throw new IllegalArgumentException("Coordinates must be [longitude, latitude] in WGS84.");
        }
    }

    private static String safeJson(JSONObject value) {
        return value.toString().replace("<", "\\u003c").replace(">", "\\u003e")
            .replace("&", "\\u0026").replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    private static String readTemplate() {
        try (InputStream stream = ChatMapTool.class.getResourceAsStream("/map.html")) {
            if (stream == null) {
                throw new IllegalStateException("Map template is missing from the tool package.");
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to read the map template.", ex);
        }
    }
}
