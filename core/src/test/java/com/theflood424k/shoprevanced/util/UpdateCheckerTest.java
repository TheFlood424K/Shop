package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.ShopRevanced;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UpdateCheckerTest {
    private HttpClient httpClient;
    private UpdateChecker updateChecker;

    @BeforeEach
    void setUp() {
        ShopRevanced plugin = mock(ShopRevanced.class);
        PluginDescriptionFile description = mock(PluginDescriptionFile.class);
        when(description.getVersion()).thenReturn("1.12.0");
        when(plugin.getDescription()).thenReturn(description);
        httpClient = mock(HttpClient.class);
        updateChecker = new UpdateChecker(plugin, httpClient);
    }

    @Test
    void missingReleaseReturnsNoUpdateWithoutThrowing() throws Exception {
        stubResponse(404, "{\"message\":\"Not Found\"}");

        String tagName = assertDoesNotThrow(updateChecker::fetchLatestReleaseTag);

        assertNull(tagName);
        ArgumentCaptor<HttpRequest> requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(requestCaptor.capture(), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
        assertEquals(URI.create("https://api.github.com/repos/TheFlood424K/Shop/releases/latest"),
                requestCaptor.getValue().uri());
    }

    @Test
    void readsTagFromCompleteMultilineResponse() throws Exception {
        stubResponse(200, """
                {
                  "id": 123,
                  "tag_name": "v1.13.0",
                  "name": "Shop 1.13.0"
                }
                """);

        assertEquals("v1.13.0", updateChecker.fetchLatestReleaseTag());
    }

    @SuppressWarnings("unchecked")
    private void stubResponse(int statusCode, String body) throws Exception {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(statusCode);
        when(response.body()).thenReturn(body);
        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenReturn(response);
    }
}
