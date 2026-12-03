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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import com.esri.arcgis.mcp.catalog.mcp.api.servlet.IServletContext;
import com.esri.arcgis.mcp.catalog.mcp.api.tools.IMCPToolCallContext;
import com.esri.arcgis.mcp.catalog.mcp.api.tools.content.JsonRpcCallToolResultResourceContent;
import com.esri.arcgis.mcp.catalog.mcp.api.tools.content.JsonRpcCallToolResultTextContent;
import com.esri.arcgis.mcp.catalog.mcp.api.tools.result.MCPToolCallResult;

class ChatMapToolTest {
    private final ChatMapTool tool = new ChatMapTool();

    private JSONObject feature(String type, JSONArray coordinates, String label) {
        return new JSONObject().put("type", "Feature")
            .put("geometry", new JSONObject().put("type", type).put("coordinates", coordinates))
            .put("properties", new JSONObject().put("label", label).put("description", "Demo"));
    }

    private JSONObject input(JSONArray features) {
        return new JSONObject().put("title", "Demo map").put("features", features);
    }

    private MCPToolCallResult run(JSONObject input) {
        return (MCPToolCallResult) tool.execute(null, null, input);
    }

    private JSONObject mapData(MCPToolCallResult result) {
        String html = ((JsonRpcCallToolResultResourceContent) result.getContent().get(1))
            .getResourceContent().getText();
        String marker = "<script type=\"application/json\" id=\"map-data\">";
        int start = html.indexOf(marker) + marker.length();
        return new JSONObject(html.substring(start, html.indexOf("</script>", start)));
    }

    @Test
    void returnsInlineMapAndEscapesFeatureData() {
        String label = "</script><script>alert('x')</script>";
        var result = run(input(new JSONArray().put(feature("Point", new JSONArray().put(9.18).put(48.78), label))));
        assertFalse(result.isError());
        var content = (JsonRpcCallToolResultResourceContent) result.getContent().get(1);
        assertEquals("ui://arcgis-chat-map/map", content.getResourceContent().getUri());
        assertEquals("text/html", content.getResourceContent().getMimeType());
        String html = content.getResourceContent().getText();
        assertFalse(html.contains(label));
        String marker = "<script type=\"application/json\" id=\"map-data\">";
        String json = html.substring(html.indexOf(marker) + marker.length(), html.indexOf("</script>", html.indexOf(marker)));
        assertEquals(label, new JSONObject(json).getJSONArray("features").getJSONObject(0)
            .getJSONObject("properties").getString("label"));
        assertTrue(html.contains("\"useWorldBasemap\":false"));
        assertEquals("organization", mapData(result).getString("basemapMode"));
        assertTrue(html.contains("<arcgis-map"));
        JSONObject serialized = content.serializeToJsonObject();
        assertEquals("resource", serialized.getString("type"));
        assertEquals("ui://arcgis-chat-map/map", serialized.getJSONObject("resource").getString("uri"));
        assertEquals("text/html", serialized.getJSONObject("resource").getString("mimeType"));
        assertEquals(html, serialized.getJSONObject("resource").getString("text"));
        assertTrue(((JsonRpcCallToolResultTextContent) result.getContent().get(0)).getText()
            .contains(label + ": Demo"));
    }

    @Test
    void discoversPortalFromEachDeploymentWithoutAccessingCallerCredentials() {
        IServletContext context = mock(IServletContext.class);
        IMCPToolCallContext call = mock(IMCPToolCallContext.class);
        JSONObject args = input(new JSONArray().put(feature("Point", new JSONArray().put(9).put(48), "Demo")));
        for (String portalUrl : new String[] { "https://first.example/portal", "https://second.example/arcgis" }) {
            when(context.getPortalUrl()).thenReturn(portalUrl);
            var result = (MCPToolCallResult) tool.execute(context, call, args);
            assertFalse(result.isError());
            JSONObject data = mapData(result);
            assertEquals("organization", data.getString("basemapMode"));
            assertEquals(portalUrl, data.getString("portalUrl"));
        }
        verifyNoInteractions(call);
        args.put("useWorldBasemap", false);
        assertFalse(mapData((MCPToolCallResult) tool.execute(context, call, args)).has("portalUrl"));
        args.put("useWorldBasemap", true);
        assertFalse(mapData((MCPToolCallResult) tool.execute(context, call, args)).has("portalUrl"));
    }

    @Test
    void missingPortalAllowsBrowserBasemapFallback() {
        var result = run(input(new JSONArray().put(feature("Point", new JSONArray().put(9).put(48), "Demo"))));
        assertFalse(result.isError());
        JSONObject data = mapData(result);
        assertEquals("organization", data.getString("basemapMode"));
        assertFalse(data.has("portalUrl"));
    }

    @Test
    void rejectsUnsafeDeploymentUrlsWithoutReturningTheirContents() {
        IServletContext context = mock(IServletContext.class);
        JSONObject args = input(new JSONArray().put(feature("Point", new JSONArray().put(9).put(48), "Demo")));
        for (String portalUrl : new String[] {
            "http://portal.example/portal", "https://user:secret@portal.example/portal",
            "https://portal.example/portal?token=secret", "https://portal.example/portal#secret",
            "https://user:secret@invalid host/portal"
        }) {
            when(context.getPortalUrl()).thenReturn(portalUrl);
            var result = (MCPToolCallResult) tool.execute(context, null, args);
            assertTrue(result.isError());
            String message = ((JsonRpcCallToolResultTextContent) result.getContent().get(0)).getText();
            assertTrue(message.contains("deployment portal URL"));
            assertFalse(message.contains("secret"));
        }
    }

    @Test
    void acceptsClosedPolygonAndExplicitBasemap() {
        JSONArray ring = new JSONArray()
            .put(new JSONArray().put(9).put(48))
            .put(new JSONArray().put(10).put(48))
            .put(new JSONArray().put(10).put(49))
            .put(new JSONArray().put(9).put(48));
        JSONObject input = input(new JSONArray().put(feature("Polygon", new JSONArray().put(ring), "Area")))
            .put("useWorldBasemap", true);
        var result = run(input);
        assertFalse(result.isError());
        var content = (JsonRpcCallToolResultResourceContent) result.getContent().get(1);
        assertTrue(content.getResourceContent().getText().contains("\"useWorldBasemap\":true"));
        assertFalse(mapData(result).has("basemapMode"));
        assertFalse(mapData(result).has("portalUrl"));
    }

    @Test
    void explicitFalseDisablesOrganizationBasemap() {
        JSONObject args = input(new JSONArray().put(feature("Point", new JSONArray().put(9).put(48), "Demo")))
            .put("useWorldBasemap", false);
        JSONObject data = mapData(run(args));
        assertFalse(data.getBoolean("useWorldBasemap"));
        assertFalse(data.has("basemapMode"));
        assertFalse(data.has("portalUrl"));
    }

    @Test
    void rejectsMalformedGeometryAndUnexpectedBasemapValues() {
        assertTrue(run(input(new JSONArray().put(feature("Point", new JSONArray().put(181).put(48), "Bad")))).isError());
        assertTrue(run(input(new JSONArray().put(feature("Point", new JSONArray().put("9").put(48), "Bad")))).isError());
        JSONArray openRing = new JSONArray()
            .put(new JSONArray().put(9).put(48))
            .put(new JSONArray().put(10).put(48))
            .put(new JSONArray().put(10).put(49))
            .put(new JSONArray().put(9).put(49));
        assertTrue(run(input(new JSONArray().put(feature("Polygon", new JSONArray().put(openRing), "Bad")))).isError());
        assertTrue(run(input(new JSONArray().put(feature("LineString", new JSONArray(), "Bad")))).isError());
        assertTrue(run(input(new JSONArray().put(feature("Point", new JSONArray().put(9).put(48), "Bad")))
            .put("useWorldBasemap", "true")).isError());
    }

    @Test
    void rejectsLegacyContextLayersWithActionableRetry() {
        JSONObject args = input(new JSONArray().put(feature("Point", new JSONArray().put(9).put(48), "Demo")))
            .put("contextLayers", new JSONArray().put(new JSONObject()
                .put("itemId", "0123456789abcdef0123456789abcdef").put("layerId", 0).put("title", "Flood")));
        var result = run(args);
        assertTrue(result.isError());
        String message = ((JsonRpcCallToolResultTextContent) result.getContent().get(0)).getText();
        assertTrue(message.contains("query_data"));
        assertTrue(message.contains("resultLayers"));
        assertTrue(message.contains("omit contextLayers"));
        assertFalse(tool.getInputSchema().getJSONObject("properties").has("contextLayers"));
    }

    @Test
    void rendersReturnedPolygonWithoutPortalContext() {
        JSONArray ring = new JSONArray()
            .put(new JSONArray().put(9).put(48)).put(new JSONArray().put(10).put(48))
            .put(new JSONArray().put(10).put(49)).put(new JSONArray().put(9).put(48));
        JSONObject result = new JSONObject()
            .put("spatialReference", new JSONObject().put("wkid", 4326))
            .put("totalMatchingRecords", 1)
            .put("resultRecords", new JSONArray().put(new JSONObject()
                .put("attributes", new JSONObject().put("privateAttribute", "not displayed"))
                .put("geometry", new JSONObject().put("rings", new JSONArray().put(ring)))));
        JSONObject args = input(new JSONArray().put(feature("Point", new JSONArray().put(9).put(48), "Demo")))
            .put("resultLayers", new JSONArray().put(new JSONObject().put("title", "Flood").put("result", result)));
        args.put("contextLayers", new JSONArray().put(new JSONObject()
            .put("itemId", "0123456789abcdef0123456789abcdef").put("layerId", 0).put("title", "Flood")));
        assertTrue(run(args).isError());
        args.remove("contextLayers");
        var response = run(args);
        assertFalse(response.isError());
        var content = (JsonRpcCallToolResultResourceContent) response.getContent().get(1);
        String html = content.getResourceContent().getText();
        assertTrue(html.contains("\"geometryType\":\"esriGeometryPolygon\""));
        assertTrue(html.contains("\"rings\""));
        assertFalse(html.contains("privateAttribute"));
    }

    @Test
    void rejectsIncompleteOrUnprojectedQueryResults() {
        JSONObject result = new JSONObject()
            .put("spatialReference", new JSONObject().put("wkid", 4326))
            .put("totalMatchingRecords", 2)
            .put("resultRecords", new JSONArray().put(new JSONObject()
                .put("geometry", new JSONObject().put("x", 9).put("y", 48))));
        JSONObject args = input(new JSONArray().put(feature("Point", new JSONArray().put(9).put(48), "Demo")))
            .put("resultLayers", new JSONArray().put(new JSONObject().put("title", "Flood").put("result", result)));
        assertTrue(run(args).isError());
        result.put("totalMatchingRecords", 1).put("spatialReference", new JSONObject().put("wkid", 3857));
        assertTrue(run(args).isError());
    }

    @Test
    void retainsOnlySelectedFieldsForFeaturesAndResultLayers() {
        JSONObject point = feature("Point", new JSONArray().put(9).put(48), "Demo");
        point.getJSONObject("properties").put("priority", "High").put("secret", "private");
        JSONObject result = new JSONObject().put("spatialReference", new JSONObject().put("wkid", 4326))
            .put("resultRecords", new JSONArray().put(new JSONObject()
                .put("attributes", new JSONObject().put("score", 10).put("name", "Park").put("secret", "private"))
                .put("geometry", new JSONObject().put("x", 9).put("y", 48))));
        JSONObject args = input(new JSONArray().put(point))
            .put("style", new JSONObject().put("type", "categorical").put("field", "priority"))
            .put("resultLayers", new JSONArray().put(new JSONObject().put("title", "Scores").put("result", result)
                .put("style", new JSONObject().put("type", "numeric").put("field", "score"))
                .put("popupFields", new JSONArray().put("name"))));
        var response = run(args);
        assertFalse(response.isError());
        JSONObject data = mapData(response);
        assertFalse(data.toString().contains("secret"));
        assertEquals("High", data.getJSONArray("features").getJSONObject(0).getJSONObject("properties").getString("data0"));
        JSONObject layer = data.getJSONArray("snapshotLayers").getJSONObject(0);
        assertEquals("numeric", layer.getJSONObject("style").getString("type"));
        assertEquals(10, layer.getJSONArray("attributes").getJSONObject(0).getDouble("data0"));
        assertEquals("Park", layer.getJSONArray("attributes").getJSONObject(0).getString("data1"));
    }

    @Test
    void handlesMissingValuesAndRejectsInvalidClassification() {
        JSONObject first = feature("Point", new JSONArray().put(9).put(48), "One");
        first.getJSONObject("properties").put("measure", JSONObject.NULL);
        JSONObject second = feature("Point", new JSONArray().put(10).put(48), "Two");
        second.getJSONObject("properties").put("measure", 5);
        JSONObject args = input(new JSONArray().put(first).put(second))
            .put("style", new JSONObject().put("type", "numeric").put("field", "measure"));
        assertFalse(run(args).isError());
        second.getJSONObject("properties").put("measure", "not a number");
        assertTrue(run(args).isError());
        args.getJSONObject("style").put("field", "absent");
        assertTrue(run(args).isError());
        args.getJSONObject("style").put("type", "arbitrary expression");
        assertTrue(run(args).isError());
    }

    @Test
    void acceptsLargeReturnedPolygonsAndRejectsOversizedOnes() {
        JSONArray ring = new JSONArray();
        for (int i = 0; i < 200000; i++) {
            ring.put(new JSONArray().put(9).put(48));
        }
        JSONObject result = new JSONObject()
            .put("spatialReference", new JSONObject().put("wkid", 4326))
            .put("resultRecords", new JSONArray().put(new JSONObject()
                .put("geometry", new JSONObject().put("rings", new JSONArray().put(ring)))));
        JSONObject args = input(new JSONArray().put(feature("Point", new JSONArray().put(9).put(48), "Demo")))
            .put("resultLayers", new JSONArray().put(new JSONObject().put("title", "Flood").put("result", result)));
        assertFalse(run(args).isError());
        ring.put(new JSONArray().put(9).put(48));
        assertTrue(run(args).isError());
    }
}
