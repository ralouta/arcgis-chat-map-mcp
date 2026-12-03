package org.example.arcgis;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class ContextLayersTest {
    private static final String PORTAL = "https://portal.example/portal";
    private static final String ITEM = "0123456789abcdef0123456789abcdef";

    private JSONArray request() {
        return new JSONArray().put(new JSONObject().put("itemId", ITEM).put("layerId", 0).put("title", "Flood"));
    }

    private JSONArray points() {
        return new JSONArray().put(new JSONObject().put("geometry", new JSONObject()
            .put("type", "Point").put("coordinates", new JSONArray().put(9.18).put(48.78))));
    }

    private static class FakeLayers extends ContextLayers {
        String serviceUrl = "https://server.example/server/rest/services/Flood/FeatureServer";
        boolean incomplete;
        List<String> calls = new ArrayList<>();

        @Override
        JSONObject post(String url, Map<String, String> fields, String token) {
            assertEquals("caller-token", token);
            calls.add(url);
            if (url.endsWith("/servers")) {
                return new JSONObject().put("servers", new JSONArray()
                    .put(new JSONObject().put("url", "https://server.example/server")));
            }
            if (url.endsWith(ITEM)) {
                return new JSONObject().put("url", serviceUrl);
            }
            if (url.endsWith("/query")) {
                assertEquals("esriGeometryEnvelope", fields.get("geometryType"));
                assertEquals("4326", fields.get("outSR"));
                JSONArray ring = new JSONArray()
                    .put(new JSONArray().put(9).put(48)).put(new JSONArray().put(10).put(48))
                    .put(new JSONArray().put(10).put(49)).put(new JSONArray().put(9).put(48));
                JSONObject geometry = new JSONObject().put("rings", new JSONArray().put(ring));
                return new JSONObject().put("exceededTransferLimit", incomplete)
                    .put("features", new JSONArray().put(new JSONObject().put("geometry", geometry)));
            }
            return new JSONObject().put("geometryType", "esriGeometryPolygon");
        }
    }

    @Test
    void loadsSnapshotWithCallerPermissionsAndBoundedExtent() throws Exception {
        FakeLayers loader = new FakeLayers();
        JSONArray result = loader.load(PORTAL, "caller-token", request(), points());
        assertEquals("Flood", result.getJSONObject(0).getString("title"));
        assertEquals(1, result.getJSONObject(0).getJSONArray("geometries").length());
        assertEquals(4, loader.calls.size());
        assertFalse(result.toString().contains("caller-token"));
    }

    @Test
    void refusesUntrustedHostsBeforeSendingToken() {
        FakeLayers loader = new FakeLayers();
        loader.serviceUrl = "https://attacker.example/server/rest/services/Flood/FeatureServer";
        assertThrows(IOException.class, () -> loader.load(PORTAL, "caller-token", request(), points()));
        assertEquals(2, loader.calls.size());
    }

    @Test
    void refusesTruncatedAndUnauthenticatedResults() {
        FakeLayers loader = new FakeLayers();
        loader.incomplete = true;
        assertThrows(IOException.class, () -> loader.load(PORTAL, "caller-token", request(), points()));
        assertThrows(IOException.class, () -> loader.load(PORTAL, "", request(), points()));
    }
}
