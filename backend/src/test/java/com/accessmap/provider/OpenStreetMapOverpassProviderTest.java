package com.accessmap.provider;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OpenStreetMapOverpassProviderTest {

    private OpenStreetMapOverpassProvider provider;
    private HttpClient mockHttpClient;

    private static final String SAMPLE_OSM_JSON = """
            {
              "elements": [
                {
                  "type": "node",
                  "id": 1001,
                  "lat": 25.61,
                  "lon": 85.14,
                  "tags": {
                    "name": "Patna City Hospital",
                    "amenity": "hospital"
                  }
                }
              ]
            }
            """;

    @BeforeEach
    void setUp() {
        provider = new OpenStreetMapOverpassProvider();
        mockHttpClient = mock(HttpClient.class);
        provider.setHttpClient(mockHttpClient);
        provider.setRetryAndRateLimitConfig(0, 0L, 5);
        provider.setEndpoints(
                "https://primary.overpass.test/api/interpreter",
                List.of("https://fallback1.overpass.test/api/interpreter")
        );
        provider.resetRateLimitState();
    }

    @SuppressWarnings("unchecked")
    private HttpResponse<String> mockResponse(int statusCode, String body, Map<String, List<String>> headers) {
        HttpResponse<String> resp = mock(HttpResponse.class);
        when(resp.statusCode()).thenReturn(statusCode);
        when(resp.body()).thenReturn(body);
        when(resp.headers()).thenReturn(HttpHeaders.of(headers, (k, v) -> true));
        return resp;
    }

    @Test
    @DisplayName("Workstream B: HTTP 503 on primary fails over sequentially to configured fallback endpoint")
    void testHttp503FailsOverToFallbackEndpoint() throws Exception {
        List<String> requestedHosts = new ArrayList<>();
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(inv -> {
                    HttpRequest req = inv.getArgument(0);
                    String host = req.uri().getHost();
                    requestedHosts.add(host);
                    if ("primary.overpass.test".equals(host)) {
                        return mockResponse(503, "Service Unavailable", Map.of());
                    }
                    return mockResponse(200, SAMPLE_OSM_JSON, Map.of());
                });

        List<OsmPlace> places = provider.searchByBoundingBox(25.5, 85.0, 25.7, 85.2, List.of("HOSPITAL"));

        assertThat(places).hasSize(1);
        assertThat(places.get(0).name()).isEqualTo("Patna City Hospital");
        assertThat(requestedHosts).containsExactly("primary.overpass.test", "fallback1.overpass.test");
    }

    @Test
    @DisplayName("Workstream B: Timeout on primary fails over sequentially to configured fallback endpoint")
    void testTimeoutFailsOverToFallbackEndpoint() throws Exception {
        List<String> requestedHosts = new ArrayList<>();
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(inv -> {
                    HttpRequest req = inv.getArgument(0);
                    String host = req.uri().getHost();
                    requestedHosts.add(host);
                    if ("primary.overpass.test".equals(host)) {
                        throw new HttpTimeoutException("Simulated Overpass timeout");
                    }
                    return mockResponse(200, SAMPLE_OSM_JSON, Map.of());
                });

        List<OsmPlace> places = provider.searchByBoundingBox(25.5, 85.0, 25.7, 85.2, List.of("HOSPITAL"));

        assertThat(places).hasSize(1);
        assertThat(requestedHosts).containsExactly("primary.overpass.test", "fallback1.overpass.test");
    }

    @Test
    @DisplayName("Workstream B: HTTP 429 sets Retry-After cooldown and never rotates to fallback mirror")
    void testHttp429SetsBackoffAndDoesNotRotateMirrors() throws Exception {
        List<String> requestedHosts = new ArrayList<>();
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(inv -> {
                    HttpRequest req = inv.getArgument(0);
                    requestedHosts.add(req.uri().getHost());
                    return mockResponse(429, "Too Many Requests", Map.of("Retry-After", List.of("45")));
                });

        List<OsmPlace> firstCall = provider.searchByBoundingBox(25.5, 85.0, 25.7, 85.2, List.of("HOSPITAL"));
        assertThat(firstCall).isEmpty();
        assertThat(requestedHosts).containsExactly("primary.overpass.test");
        assertThat(provider.getRetryAfterUntilTimestamp()).isGreaterThan(System.currentTimeMillis());

        // Second call during cooldown must not hit any upstream endpoint
        List<OsmPlace> secondCall = provider.searchByBoundingBox(25.6, 85.1, 25.8, 85.3, List.of("HOSPITAL"));
        assertThat(secondCall).isEmpty();
        verify(mockHttpClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        assertThat(provider.isAvailable()).isFalse();
    }
}
