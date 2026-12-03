package org.example.arcgis;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import javax.net.ssl.SSLHandshakeException;

import org.json.JSONArray;
import org.json.JSONObject;

class ContextLayers {
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private final HttpClient client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();

    JSONObject post(String url, Map<String, String> fields, String token) throws IOException {
        Map<String, String> form = new LinkedHashMap<>(fields);
        form.put("f", "json");
        form.put("token", token);
        StringBuilder body = new StringBuilder();
        form.forEach((key, value) -> {
            if (!body.isEmpty()) {
                body.append('&');
            }
            body.append(URLEncoder.encode(key, StandardCharsets.UTF_8)).append('=')
                .append(URLEncoder.encode(value, StandardCharsets.UTF_8));
        });
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
        try {
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream stream = response.body()) {
                if (response.statusCode() != 200) {
                    throw new IOException("ArcGIS returned HTTP " + response.statusCode());
                }
                byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) {
                    throw new IOException("Layer response exceeds the map size limit.");
                }
                JSONObject result = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
                if (result.has("error")) {
                    throw new IOException("ArcGIS rejected the layer request (code "
                        + result.getJSONObject("error").optInt("code") + ").");
                }
                return result;
            }
        } catch (SSLHandshakeException ex) {
            throw new IOException("TLS certificate trust failed for " + request.uri().getHost()
                + ". Configure the ArcGIS Server Java trust store for this host.", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Layer request interrupted.", ex);
        }
    }

    JSONArray load(String portal, String token, JSONArray requested, JSONArray features) throws IOException {
        if (token == null || token.isBlank()) {
            throw new IOException("A signed-in ArcGIS user is required to load context layers.");
        }
        String portalUrl = portal.replaceAll("/+$", "");
        Set<String> origins = new HashSet<>();
        origins.add(origin(portalUrl));
        JSONObject servers = post(portalUrl + "/sharing/rest/portals/self/servers", Map.of(), token);
        JSONArray serverList = servers.optJSONArray("servers");
        if (serverList != null) {
            for (int i = 0; i < serverList.length(); i++) {
                String url = serverList.getJSONObject(i).optString("url");
                if (!url.isBlank()) {
                    origins.add(origin(url));
                }
            }
        }
        JSONObject extent = extent(features);
        JSONArray layers = new JSONArray();
        for (int i = 0; i < requested.length(); i++) {
            JSONObject spec = requested.getJSONObject(i);
            JSONObject item = post(portalUrl + "/sharing/rest/content/items/" + spec.getString("itemId"),
                Map.of(), token);
            String serviceUrl = item.optString("url", "").replaceAll("/+$", "");
            URI service;
            try {
                service = URI.create(serviceUrl);
            } catch (IllegalArgumentException ex) {
                throw new IOException("The portal item has an invalid service URL.");
            }
            if (!origins.contains(origin(serviceUrl)) || service.getRawPath() == null || service.getRawQuery() != null
                || service.getRawFragment() != null || service.getRawUserInfo() != null
                || !service.getRawPath().matches("/[A-Za-z0-9_./-]+/rest/services/[A-Za-z0-9_./-]+/(FeatureServer|MapServer)")
                || service.getRawPath().contains("..") || service.getRawPath().contains("//")) {
                throw new IOException("The portal item does not reference a trusted federated feature or map service.");
            }
            String layerUrl = serviceUrl + "/" + spec.getInt("layerId");
            JSONObject metadata = post(layerUrl, Map.of(), token);
            String geometryType = metadata.optString("geometryType");
            if (!"esriGeometryPolygon".equals(geometryType) && !"esriGeometryPoint".equals(geometryType)) {
                throw new IOException("Only point and polygon context layers are supported.");
            }
            Map<String, String> query = new LinkedHashMap<>();
            query.put("where", "1=1");
            query.put("geometry", extent.toString());
            query.put("geometryType", "esriGeometryEnvelope");
            query.put("inSR", "4326");
            query.put("outSR", "4326");
            query.put("spatialRel", "esriSpatialRelIntersects");
            query.put("returnGeometry", "true");
            query.put("outFields", "");
            query.put("resultRecordCount", "501");
            query.put("maxAllowableOffset", "0.00005");
            query.put("geometryPrecision", "6");
            JSONObject result = post(layerUrl + "/query", query, token);
            JSONArray found = result.optJSONArray("features");
            if (found == null || result.optBoolean("exceededTransferLimit") || found.length() > 500) {
                throw new IOException("The context layer result is incomplete or exceeds the feature limit.");
            }
            JSONArray snapshot = new JSONArray();
            int positions = 0;
            for (int j = 0; j < found.length(); j++) {
                JSONObject geometry = found.getJSONObject(j).optJSONObject("geometry");
                if (geometry == null) {
                    throw new IOException("A context feature has no geometry.");
                }
                if ("esriGeometryPolygon".equals(geometryType)) {
                    JSONArray rings = geometry.optJSONArray("rings");
                    if (rings == null) {
                        throw new IOException("The context layer returned invalid polygon geometry.");
                    }
                    for (int r = 0; r < rings.length(); r++) {
                        positions += rings.getJSONArray(r).length();
                    }
                } else {
                    positions++;
                }
                if (positions > 50000) {
                    throw new IOException("Context layer exceeds the coordinate limit; choose a smaller area.");
                }
                snapshot.put(geometry);
            }
            layers.put(new JSONObject().put("title", spec.getString("title"))
                .put("geometryType", geometryType).put("geometries", snapshot));
        }
        return layers;
    }

    private static String origin(String value) throws IOException {
        try {
            URI uri = URI.create(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getRawUserInfo() != null) {
                throw new IOException("ArcGIS services must use HTTPS.");
            }
            int port = uri.getPort() == -1 ? 443 : uri.getPort();
            return uri.getHost().toLowerCase(java.util.Locale.ROOT) + ":" + port;
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid ArcGIS service URL.", ex);
        }
    }

    private static JSONObject extent(JSONArray features) throws IOException {
        double xmin = 180, ymin = 90, xmax = -180, ymax = -90;
        for (int i = 0; i < features.length(); i++) {
            JSONObject geometry = features.getJSONObject(i).getJSONObject("geometry");
            JSONArray coordinates = geometry.getJSONArray("coordinates");
            JSONArray rings = "Point".equals(geometry.getString("type"))
                ? new JSONArray().put(new JSONArray().put(coordinates)) : coordinates;
            for (int r = 0; r < rings.length(); r++) {
                JSONArray ring = rings.getJSONArray(r);
                for (int p = 0; p < ring.length(); p++) {
                    JSONArray position = ring.getJSONArray(p);
                    xmin = Math.min(xmin, position.getDouble(0));
                    xmax = Math.max(xmax, position.getDouble(0));
                    ymin = Math.min(ymin, position.getDouble(1));
                    ymax = Math.max(ymax, position.getDouble(1));
                }
            }
        }
        if (xmax - xmin > 2 || ymax - ymin > 2) {
            throw new IOException("Context layers require a map extent smaller than two degrees.");
        }
        return new JSONObject().put("xmin", Math.max(-180, xmin - 0.02))
            .put("ymin", Math.max(-90, ymin - 0.02))
            .put("xmax", Math.min(180, xmax + 0.02))
            .put("ymax", Math.min(90, ymax + 0.02))
            .put("spatialReference", new JSONObject().put("wkid", 4326));
    }
}
